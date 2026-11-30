import { router } from 'expo-router';
import { useCallback, useState } from 'react';
import { FlatList, RefreshControl, StyleSheet, Text, View } from 'react-native';

import { ApiError } from '../api/client';
import type { AvailableShipment } from '../api/types';
import { useClient, useSession } from '../session/SessionContext';
import { useRemote } from '../session/useRemote';
import { colors, space, text, weight } from '../theme';
import { Button } from '../ui/Button';
import { plural, timeOfDay } from '../ui/format';
import { Empty, Loading, LoadError } from '../ui/ListStates';
import { Notice } from '../ui/Notice';

/**
 * Packages waiting for a courier, oldest first. Only the seller and the destination district show here;
 * the street and the tracking code come with the claim (ADR 0008).
 */
export function AvailableScreen() {
  const client = useClient();
  const { handleError } = useSession();
  const load = useCallback(() => client.available(), [client]);
  const { data, error, loading, refreshing, reload, setData } = useRemote(load);
  const [claiming, setClaiming] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function claim(id: string) {
    if (claiming) return;
    setClaiming(id);
    setNotice(null);
    try {
      await client.claim(id);
      setData((rows) => rows?.filter((r) => r.id !== id) ?? null);
      router.push({ pathname: '/shipment/[id]', params: { id } });
    } catch (e) {
      if (e instanceof ApiError && (e.slug === 'shipment-taken' || e.status === 404)) {
        setNotice('Another courier claimed this package.');
        setData((rows) => rows?.filter((r) => r.id !== id) ?? null);
      } else {
        setNotice(handleError(e));
      }
    } finally {
      setClaiming(null);
    }
  }

  if (loading && !data) return <Loading label="Loading packages waiting for a courier" />;
  if (error && !data) return <LoadError message={error} onRetry={() => void reload()} />;

  return (
    <FlatList
      data={data ?? []}
      keyExtractor={(s) => s.id}
      renderItem={({ item }) => (
        <AvailableRow
          shipment={item}
          claiming={claiming === item.id}
          disabled={claiming !== null}
          onClaim={() => void claim(item.id)}
        />
      )}
      ListHeaderComponent={
        notice ? (
          <View style={styles.notice}>
            <Notice tone="warning">{notice}</Notice>
          </View>
        ) : undefined
      }
      ListEmptyComponent={<Empty>No packages are waiting for a courier right now.</Empty>}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => void reload()} tintColor={colors.accent} />}
      contentContainerStyle={styles.list}
    />
  );
}

type RowProps = { shipment: AvailableShipment; claiming: boolean; disabled: boolean; onClaim: () => void };

function AvailableRow({ shipment, claiming, disabled, onClaim }: RowProps) {
  return (
    <View testID={`available-${shipment.id}`} style={styles.row}>
      <View style={styles.info}>
        <Text style={styles.seller} numberOfLines={1}>
          {shipment.sellerName}
        </Text>
        <Text style={styles.line}>{`${shipment.district} · ${shipment.city}, ${shipment.state}`}</Text>
        <View style={styles.meta}>
          <Text style={styles.muted}>{plural(shipment.itemCount, 'item', 'items')}</Text>
          <Text style={styles.muted}>{`Waiting since ${timeOfDay(shipment.readySince)}`}</Text>
        </View>
      </View>
      <Button
        label={claiming ? 'Claiming…' : 'Claim'}
        accessibilityLabel={claiming ? undefined : `Claim package from ${shipment.sellerName}`}
        onPress={onClaim}
        disabled={disabled}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  // A phone app first: on a wide window the list keeps a readable width instead of stretching.
  list: { flexGrow: 1, width: '100%', maxWidth: 640, alignSelf: 'center', backgroundColor: colors.surface },
  notice: { padding: space(3) },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space(3),
    paddingHorizontal: space(4),
    paddingVertical: space(3),
    borderBottomWidth: 1,
    borderBottomColor: colors.border,
  },
  info: { flex: 1, gap: space(1) },
  seller: { fontSize: text.lg, fontWeight: weight.semibold, color: colors.text },
  line: { fontSize: text.md, color: colors.text },
  meta: { flexDirection: 'row', flexWrap: 'wrap', columnGap: space(3) },
  muted: { fontSize: text.sm, color: colors.textMuted },
});
