import { router } from 'expo-router';
import { useCallback } from 'react';
import { FlatList, Pressable, RefreshControl, StyleSheet, Text, View } from 'react-native';

import type { CourierShipment } from '../api/types';
import { useClient } from '../session/SessionContext';
import { useRemote } from '../session/useRemote';
import { colors, space, text, weight } from '../theme';
import { itemCount, plural } from '../ui/format';
import { Empty, Loading, LoadError } from '../ui/ListStates';
import { StatusChip } from '../ui/StatusChip';
import { statusView } from '../ui/status';

/** Packages assigned to this courier or on their way, with the full address. */
export function DeliveriesScreen() {
  const client = useClient();
  const load = useCallback(() => client.mine(), [client]);
  const { data, error, loading, refreshing, reload } = useRemote(load);

  if (loading && !data) return <Loading label="Loading your deliveries" />;
  if (error && !data) return <LoadError message={error} onRetry={() => void reload()} />;

  return (
    <FlatList
      data={data ?? []}
      keyExtractor={(s) => s.id}
      renderItem={({ item }) => <DeliveryRow shipment={item} />}
      ListEmptyComponent={<Empty>No deliveries assigned to you. Claim a package in Available.</Empty>}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => void reload()} tintColor={colors.accent} />}
      contentContainerStyle={styles.list}
    />
  );
}

function DeliveryRow({ shipment }: { shipment: CourierShipment }) {
  const { address } = shipment;
  const items = plural(itemCount(shipment.items), 'item', 'items');
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${shipment.sellerName}, ${statusView(shipment.status).text}, ${address.district}`}
      onPress={() => router.push({ pathname: '/shipment/[id]', params: { id: shipment.id } })}
      style={({ pressed }) => [styles.row, pressed && styles.pressed]}
    >
      <View style={styles.rowTop}>
        <Text style={styles.seller} numberOfLines={1}>
          {shipment.sellerName}
        </Text>
        <StatusChip status={shipment.status} />
      </View>
      <Text style={styles.line} numberOfLines={1}>
        {`${address.street}, ${address.number} · ${address.district}`}
      </Text>
      <Text style={styles.muted}>{`${address.city}, ${address.state} · ${items}`}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  // A phone app first: on a wide window the list keeps a readable width instead of stretching.
  list: { flexGrow: 1, width: '100%', maxWidth: 640, alignSelf: 'center', backgroundColor: colors.surface },
  row: {
    paddingHorizontal: space(4),
    paddingVertical: space(3),
    borderBottomWidth: 1,
    borderBottomColor: colors.border,
    backgroundColor: colors.surface,
    gap: space(1),
  },
  pressed: { backgroundColor: colors.surfaceMuted },
  rowTop: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: space(2) },
  seller: { flexShrink: 1, fontSize: text.lg, fontWeight: weight.semibold, color: colors.text },
  line: { fontSize: text.md, color: colors.text },
  muted: { fontSize: text.sm, color: colors.textMuted },
});
