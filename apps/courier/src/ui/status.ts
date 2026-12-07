import { Ban, CircleCheck, CircleHelp, CircleX, Clock, type LucideIcon, Truck, UserCheck } from 'lucide-react-native';

import type { ShipmentStatus } from '../api/types';
import { colors } from '../theme';

export type StatusView = { text: string; icon: LucideIcon; bg: string; fg: string };

const VIEWS: Record<ShipmentStatus, StatusView> = {
  READY_FOR_PICKUP: { text: 'Waiting for courier', icon: Clock, bg: colors.neutralBg, fg: colors.neutralFg },
  ASSIGNED: { text: 'Assigned to you', icon: UserCheck, bg: colors.warningBg, fg: colors.warningFg },
  PICKED_UP: { text: 'On the way', icon: Truck, bg: colors.infoBg, fg: colors.infoFg },
  DELIVERED: { text: 'Delivered', icon: CircleCheck, bg: colors.successBg, fg: colors.successFg },
  DELIVERY_FAILED: { text: 'Delivery failed', icon: CircleX, bg: colors.dangerBg, fg: colors.dangerFg },
  CANCELLED: { text: 'Cancelled', icon: Ban, bg: colors.neutralBg, fg: colors.neutralFg },
};

/** Label, icon and tone of a shipment status. A status added on the server later shows as sent, never crashes. */
export function statusView(status: ShipmentStatus | string): StatusView {
  return (
    VIEWS[status as ShipmentStatus] ?? { text: status, icon: CircleHelp, bg: colors.neutralBg, fg: colors.neutralFg }
  );
}
