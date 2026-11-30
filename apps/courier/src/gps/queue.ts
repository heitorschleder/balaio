import { ApiError, NetworkError } from '../api/client';
import type { PositionPoint, PositionsResult } from '../api/types';

/** The part of AsyncStorage the queue uses. */
export type QueueStorage = {
  getItem(key: string): Promise<string | null>;
  setItem(key: string, value: string): Promise<void>;
  removeItem(key: string): Promise<void>;
};

/**
 * - `sent`: everything queued was accepted (or dropped as invalid);
 * - `empty`: nothing to send;
 * - `offline`: no answer or a server error, points kept for the next try;
 * - `closed`: the shipment is no longer on its way for this courier, its points were dropped;
 * - `rejected`: the server refused at least one batch as invalid (422, e.g. a phone clock far ahead);
 *   those points were dropped, the rest was sent.
 */
export type FlushResult = 'sent' | 'empty' | 'offline' | 'closed' | 'rejected';

export type PositionQueueOptions = {
  storage: QueueStorage;
  send: (shipmentId: string, points: PositionPoint[]) => Promise<PositionsResult>;
  now?: () => number;
};

export type PositionQueue = ReturnType<typeof createPositionQueue>;

/** The server takes at most 100 points per request (PositionService.MAX_BATCH). */
export const MAX_BATCH = 100;
/** The server refuses points older than 24 h; keep a margin for the request's own travel time. */
const MAX_AGE_MS = 24 * 3600 * 1000 - 5 * 60 * 1000;

const keyOf = (shipmentId: string) => `courier.positions.${shipmentId}`;

/**
 * GPS points waiting to reach the shipping service, persisted per shipment so they survive a lost
 * connection and an app restart. Points are sent oldest first, and a batch leaves storage only after
 * the server accepted it. The server keys points by `recordedAt`, so resending a batch whose answer
 * was lost adds nothing.
 */
export function createPositionQueue({ storage, send, now = Date.now }: PositionQueueOptions) {
  let lock: Promise<unknown> = Promise.resolve();
  const flushing = new Map<string, Promise<FlushResult>>();

  /** Runs a read-modify-write of storage alone; sends happen outside it, so enqueuing never waits on the network. */
  function exclusive<T>(work: () => Promise<T>): Promise<T> {
    const run = lock.then(work, work);
    lock = run.catch(() => undefined);
    return run;
  }

  async function read(shipmentId: string): Promise<PositionPoint[]> {
    const raw = await storage.getItem(keyOf(shipmentId));
    return raw ? (JSON.parse(raw) as PositionPoint[]) : [];
  }

  async function write(shipmentId: string, points: PositionPoint[]): Promise<void> {
    if (points.length === 0) {
      await storage.removeItem(keyOf(shipmentId));
    } else {
      await storage.setItem(keyOf(shipmentId), JSON.stringify(points));
    }
  }

  const remove = (shipmentId: string, sent: PositionPoint[]) =>
    exclusive(async () => {
      const gone = new Set(sent.map((p) => p.recordedAt));
      await write(shipmentId, (await read(shipmentId)).filter((p) => !gone.has(p.recordedAt)));
    });

  /** Drops points the server would refuse for age, and returns the next batch, oldest first. */
  const nextBatch = (shipmentId: string) =>
    exclusive(async () => {
      const all = await read(shipmentId);
      const oldest = now() - MAX_AGE_MS;
      const fresh = all.filter((p) => Date.parse(p.recordedAt) >= oldest);
      if (fresh.length !== all.length) {
        await write(shipmentId, fresh);
      }
      return [...fresh].sort((a, b) => a.recordedAt.localeCompare(b.recordedAt)).slice(0, MAX_BATCH);
    });

  async function drain(shipmentId: string): Promise<FlushResult> {
    let sentAny = false;
    let rejected = false;
    for (;;) {
      const batch = await nextBatch(shipmentId);
      if (batch.length === 0) {
        return rejected ? 'rejected' : sentAny ? 'sent' : 'empty';
      }
      try {
        await send(shipmentId, batch);
      } catch (e) {
        if (e instanceof NetworkError || (e instanceof ApiError && (e.status >= 500 || e.status === 429))) {
          return 'offline';
        }
        if (e instanceof ApiError && (e.status === 404 || e.status === 409)) {
          await clear(shipmentId);
          return 'closed';
        }
        if (!(e instanceof ApiError && e.status === 422)) {
          throw e; // 401 and anything unexpected belong to the caller
        }
        // 422: the server will refuse this batch every time; drop it instead of blocking the rest.
        rejected = true;
      }
      await remove(shipmentId, batch);
      sentAny = sentAny || !rejected;
    }
  }

  const clear = (shipmentId: string) => exclusive(() => storage.removeItem(keyOf(shipmentId)));

  return {
    enqueue: (shipmentId: string, point: PositionPoint) =>
      exclusive(async () => write(shipmentId, [...(await read(shipmentId)), point])),

    pending: async (shipmentId: string) => (await read(shipmentId)).length,

    /** One flush per shipment at a time; a second call while one runs gets the same result. */
    flush(shipmentId: string): Promise<FlushResult> {
      const running = flushing.get(shipmentId);
      if (running) {
        return running;
      }
      const run = drain(shipmentId).finally(() => flushing.delete(shipmentId));
      flushing.set(shipmentId, run);
      return run;
    },

    clear,
  };
}
