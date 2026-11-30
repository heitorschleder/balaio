import { StyleSheet, Text } from 'react-native';

import type { ShipmentStatus } from '../api/types';
import { colors, radius, space, text, weight } from '../theme';

export const STATUS_TEXT: Record<ShipmentStatus, string> = {
  READY_FOR_PICKUP: 'Waiting for courier',
  ASSIGNED: 'Assigned to you',
  PICKED_UP: 'On the way',
  DELIVERED: 'Delivered',
  DELIVERY_FAILED: 'Delivery failed',
};

const TONE: Record<ShipmentStatus, { bg: string; fg: string }> = {
  READY_FOR_PICKUP: { bg: colors.neutralBg, fg: colors.neutralFg },
  ASSIGNED: { bg: colors.warningBg, fg: colors.warningFg },
  PICKED_UP: { bg: colors.infoBg, fg: colors.infoFg },
  DELIVERED: { bg: colors.successBg, fg: colors.successFg },
  DELIVERY_FAILED: { bg: colors.dangerBg, fg: colors.dangerFg },
};

export function StatusLabel({ status }: { status: ShipmentStatus }) {
  const tone = TONE[status];
  return <Text style={[styles.label, { backgroundColor: tone.bg, color: tone.fg }]}>{STATUS_TEXT[status]}</Text>;
}

const styles = StyleSheet.create({
  label: {
    alignSelf: 'flex-start',
    fontSize: text.xs,
    fontWeight: weight.medium,
    paddingHorizontal: space(2),
    paddingVertical: 2,
    borderRadius: radius,
    overflow: 'hidden',
  },
});
