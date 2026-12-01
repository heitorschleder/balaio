import { CircleCheck, CircleX, type LucideIcon, PackageCheck, UserCheck } from 'lucide-react-native';

import type { ShipmentStatus } from '../api/types';

export type StepState = 'done' | 'current' | 'next' | 'failed';

export type TimelineStep = {
  key: 'claimed' | 'pickedUp' | 'end';
  label: string;
  icon: LucideIcon;
  state: StepState;
  /** Only the latest step reached has a time: the courier API keeps one timestamp (updatedAt), not one per step. */
  at?: string;
  detail?: string;
  spoken: string;
};

/** How far along each status is: index of the latest step reached. */
const REACHED: Partial<Record<ShipmentStatus, number>> = { ASSIGNED: 0, PICKED_UP: 1, DELIVERED: 2, DELIVERY_FAILED: 2 };

const SPOKEN_STATE: Record<Exclude<StepState, 'failed'>, string> = { done: 'done', current: 'current step', next: 'next' };

/**
 * Claimed → picked up → delivered (or delivery failed). Empty when the package is not the courier's
 * (READY_FOR_PICKUP after a give-back) or the status is one this app does not know.
 */
export function timelineSteps(status: ShipmentStatus | string, updatedAt: string, failureLabel?: string): TimelineStep[] {
  const reached = REACHED[status as ShipmentStatus];
  if (reached === undefined) return [];
  const failed = status === 'DELIVERY_FAILED';
  const finished = status === 'DELIVERED' || failed;

  const base: Pick<TimelineStep, 'key' | 'label' | 'icon'>[] = [
    { key: 'claimed', label: 'Claimed', icon: UserCheck },
    { key: 'pickedUp', label: 'Picked up', icon: PackageCheck },
    failed ? { key: 'end', label: 'Delivery failed', icon: CircleX } : { key: 'end', label: 'Delivered', icon: CircleCheck },
  ];

  return base.map((step, i) => {
    let state: StepState;
    if (i < reached) state = 'done';
    else if (i > reached) state = 'next';
    else state = failed ? 'failed' : finished ? 'done' : 'current';

    const detail = state === 'failed' ? failureLabel : undefined;
    const spoken =
      state === 'failed'
        ? `${step.label}${detail ? `: ${detail.charAt(0).toLowerCase()}${detail.slice(1)}` : ''}`
        : `${step.label}, ${SPOKEN_STATE[state]}`;
    return { ...step, state, spoken, ...(i === reached && { at: updatedAt }), ...(detail && { detail }) };
  });
}
