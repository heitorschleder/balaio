import { useCallback, useEffect, useRef, useState } from 'react';

import type { CourierShipment } from '../api/types';
import { useSession } from '../session/SessionContext';
import type { FlushResult } from './queue';
import { sandboxRoute } from './route';
import { usePositionQueue } from './usePositionQueue';

export type SandboxGps = {
  /** Points recorded but not yet accepted by the shipping service. */
  pending: number;
  /** Device time of the newest point the service accepted in this session. */
  lastSentAt: Date | null;
  /**
   * `offline` after a flush that could not reach the service, until one gets through; `rejected` when
   * the service refused points as invalid (the phone's clock is the usual cause).
   */
  state: 'idle' | 'offline' | 'rejected';
  /** Sends whatever is queued now (before delivering, for instance). */
  flush: () => Promise<FlushResult | 'error'>;
};

const SANDBOX_ACCURACY_M = 8;

/**
 * While the package is on its way, records one sandbox GPS point per interval and sends the queue.
 * The position on the route comes from the time since pickup (`updatedAt` of a PICKED_UP shipment),
 * so reopening the app continues the route instead of starting it over.
 */
export function useSandboxGps(
  shipment: CourierShipment | null,
  {
    intervalMs = 5000,
    onClosed,
  }: {
    intervalMs?: number;
    /** The service says the package is no longer on its way for this courier: recording has stopped. */
    onClosed?: () => void;
  } = {},
): SandboxGps {
  const queue = usePositionQueue();
  const { handleError } = useSession();
  const [pending, setPending] = useState(0);
  const [lastSentAt, setLastSentAt] = useState<Date | null>(null);
  const [state, setState] = useState<SandboxGps['state']>('idle');
  const newestQueued = useRef<string | null>(null);
  const closed = useRef(false);
  const onClosedRef = useRef(onClosed);
  useEffect(() => {
    onClosedRef.current = onClosed;
  }, [onClosed]);

  const id = shipment?.id ?? null;
  const onTheWay = shipment?.status === 'PICKED_UP';
  const pickedUpAt = onTheWay ? Date.parse(shipment.updatedAt) : null;
  const destinationState = shipment?.address.state ?? 'SP';

  const flush = useCallback(async (): Promise<FlushResult | 'error'> => {
    if (!id) return 'empty';
    try {
      const result = await queue.flush(id);
      if (result === 'sent' && newestQueued.current) {
        setLastSentAt(new Date(newestQueued.current));
      }
      setState(result === 'offline' || result === 'rejected' ? result : 'idle');
      if (result === 'closed' && !closed.current) {
        closed.current = true; // stops the timer below; the screen reloads to show the real state
        onClosedRef.current?.();
      }
      return result;
    } catch (e) {
      handleError(e);
      setState('idle');
      return 'error';
    } finally {
      setPending(await queue.pending(id));
    }
  }, [id, queue, handleError]);

  // Points left from an earlier session (offline, app closed) go out as soon as the shipment opens.
  useEffect(() => {
    if (id) void flush();
  }, [id, flush]);

  useEffect(() => {
    if (!id || pickedUpAt === null || Number.isNaN(pickedUpAt)) return;
    const route = sandboxRoute(id, destinationState);
    closed.current = false;
    const timer = setInterval(() => {
      if (closed.current) {
        clearInterval(timer);
        return;
      }
      const now = Date.now();
      const at = route(Math.floor((now - pickedUpAt) / intervalMs));
      const recordedAt = new Date(now).toISOString();
      newestQueued.current = recordedAt;
      void queue.enqueue(id, { ...at, recordedAt, accuracyM: SANDBOX_ACCURACY_M }).then(flush);
    }, intervalMs);
    return () => clearInterval(timer);
  }, [id, pickedUpAt, destinationState, intervalMs, queue, flush]);

  return { pending, lastSentAt, state, flush };
}
