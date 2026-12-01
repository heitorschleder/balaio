import { router } from 'expo-router';
import { ChevronRight, MapPin, PackageSearch, Store, Truck } from 'lucide-react-native';
import { useCallback } from 'react';
import { FlatList, Pressable, RefreshControl, StyleSheet, Text, View } from 'react-native';

import type { CourierShipment } from '../api/types';
import { useClient } from '../session/SessionContext';
import { useRemote } from '../session/useRemote';
import { colors, radius, shadow, space, text, weight } from '../theme';
import { itemCount, plural } from '../ui/format';
import { Icon } from '../ui/Icon';
import { EmptyState, Loading, LoadError } from '../ui/ListStates';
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
      ListEmptyComponent={
        <EmptyState
          icon={Truck}
          title="No deliveries assigned to you"
          action={{ label: 'See available packages', icon: PackageSearch, onPress: () => router.navigate('/available') }}
        >
          Claim a package waiting for a courier to start a delivery.
        </EmptyState>
      }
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
      style={({ pressed }) => [styles.card, pressed && styles.pressed]}
    >
      <View style={styles.cardBody}>
        <View style={styles.rowTop}>
          <View style={styles.seller}>
            <Icon icon={Store} size="sm" color={colors.textMuted} />
            <Text style={styles.sellerName} numberOfLines={1}>
              {shipment.sellerName}
            </Text>
          </View>
          <StatusChip status={shipment.status} />
        </View>
        <View style={styles.address}>
          <Icon icon={MapPin} color={colors.accent} />
          <View style={styles.addressText}>
            <Text style={styles.line} numberOfLines={1}>
              {`${address.street}, ${address.number} · ${address.district}`}
            </Text>
            <Text style={styles.muted}>{`${address.city}, ${address.state} · ${items}`}</Text>
          </View>
        </View>
      </View>
      <Icon icon={ChevronRight} color={colors.textMuted} />
    </Pressable>
  );
}

const styles = StyleSheet.create({
  // A phone app first: on a wide window the list keeps a readable width instead of stretching.
  list: { flexGrow: 1, width: '100%', maxWidth: 640, alignSelf: 'center', padding: space(3), gap: space(3) },
  card: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space(2),
    padding: space(4),
    backgroundColor: colors.surface,
    borderRadius: radius,
    borderWidth: 1,
    borderColor: colors.border,
    ...shadow.card,
  },
  pressed: { backgroundColor: colors.surfaceMuted },
  cardBody: { flex: 1, gap: space(3) },
  rowTop: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: space(2) },
  seller: { flexDirection: 'row', alignItems: 'center', gap: space(1), flexShrink: 1 },
  sellerName: { flexShrink: 1, fontSize: text.md, fontWeight: weight.medium, color: colors.textMuted },
  address: { flexDirection: 'row', alignItems: 'flex-start', gap: space(2) },
  addressText: { flex: 1, gap: 2 },
  line: { fontSize: text.lg, fontWeight: weight.semibold, color: colors.text },
  muted: { fontSize: text.sm, color: colors.textMuted },
});
