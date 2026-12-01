import { StyleSheet, Text, View } from 'react-native';

import type { ShipmentStatus } from '../api/types';
import { radius, space, text, weight } from '../theme';
import { Icon } from './Icon';
import { statusView } from './status';

/** Status as icon + words; the colour repeats what the words say, never replaces them. */
export function StatusChip({ status }: { status: ShipmentStatus }) {
  const view = statusView(status);
  return (
    <View style={[styles.chip, { backgroundColor: view.bg }]}>
      <Icon icon={view.icon} size="sm" color={view.fg} />
      <Text style={[styles.text, { color: view.fg }]}>{view.text}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  chip: {
    alignSelf: 'flex-start',
    flexDirection: 'row',
    alignItems: 'center',
    gap: space(1),
    paddingHorizontal: space(2),
    paddingVertical: 2,
    borderRadius: radius,
  },
  text: { fontSize: text.xs, fontWeight: weight.medium },
});
