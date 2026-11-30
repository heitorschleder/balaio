import { router, useLocalSearchParams } from 'expo-router';
import { useCallback, useState } from 'react';
import { ScrollView, StyleSheet, Text, View } from 'react-native';

import { ApiError } from '../api/client';
import type { CourierShipment, FailureReason } from '../api/types';
import { useSandboxGps, type SandboxGps } from '../gps/useSandboxGps';
import { useClient, useSession } from '../session/SessionContext';
import { useRemote } from '../session/useRemote';
import { colors, mono, radius, space, text, weight } from '../theme';
import { Button } from '../ui/Button';
import { plural, streetLine, timeOfDay } from '../ui/format';
import { Loading, LoadError } from '../ui/ListStates';
import { Notice } from '../ui/Notice';
import { StatusLabel } from '../ui/StatusLabel';

export const FAILURE_REASONS: { reason: FailureReason; label: string }[] = [
  { reason: 'RECIPIENT_ABSENT', label: 'Recipient absent' },
  { reason: 'ADDRESS_NOT_FOUND', label: 'Address not found' },
  { reason: 'REFUSED', label: 'Refused by recipient' },
  { reason: 'DAMAGED', label: 'Package damaged' },
];

const NOT_YOURS = 'This package is no longer assigned to you.';

const postalCode = (cep: string) => (/^\d{8}$/.test(cep) ? `${cep.slice(0, 5)}-${cep.slice(5)}` : cep);

/** One of my packages: where it goes, what is in it, and the next step. */
export function ShipmentScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const client = useClient();
  const { handleError } = useSession();
  const load = useCallback(() => client.get(id), [client, id]);
  const { data: shipment, error, failure, loading, reload, setData } = useRemote(load);
  const gps = useSandboxGps(shipment, { onClosed: () => void reload() });
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [choosingReason, setChoosingReason] = useState(false);

  /** Runs one step. Steps are idempotent on the server, so after a lost answer the courier just presses again. */
  async function step(
    action: () => Promise<CourierShipment>,
    after?: (s: CourierShipment) => void,
    { goneIsDone = false }: { goneIsDone?: boolean } = {},
  ) {
    if (busy) return;
    setBusy(true);
    setNotice(null);
    try {
      const next = await action();
      setData(() => next);
      setChoosingReason(false);
      after?.(next);
    } catch (e) {
      if (goneIsDone && e instanceof ApiError && e.status === 404) {
        router.back(); // e.g. a give-back whose first answer was lost: the package is already released
      } else if (e instanceof ApiError && (e.status === 409 || e.status === 404)) {
        setNotice(e.status === 404 ? NOT_YOURS : e.message);
        await reload();
      } else {
        setNotice(handleError(e));
      }
    } finally {
      setBusy(false);
    }
  }

  if (loading && !shipment) return <Loading label="Loading shipment" />;
  // Checked before the data: after a 404 the last loaded view is stale and its buttons would only fail.
  if (failure instanceof ApiError && failure.status === 404) {
    return (
      <View style={styles.page}>
        <Notice tone="warning">{NOT_YOURS}</Notice>
        <Button label="Back to deliveries" variant="secondary" onPress={() => router.replace('/')} />
      </View>
    );
  }
  if (!shipment) {
    return <LoadError message={error ?? 'The shipment could not be loaded.'} onRetry={() => void reload()} />;
  }
  const mineStill = shipment.status !== 'READY_FOR_PICKUP';
  const { address } = shipment;

  return (
    <ScrollView contentContainerStyle={styles.page}>
      <View style={styles.section}>
        <View style={styles.titleRow}>
          <Text style={[styles.code, mono]} selectable accessibilityLabel={`Tracking code ${shipment.trackingCode}`}>
            {shipment.trackingCode}
          </Text>
          <StatusLabel status={shipment.status} />
        </View>
        <Text style={styles.muted}>From {shipment.sellerName}</Text>
      </View>

      {notice && <Notice tone="warning">{mineStill ? notice : NOT_YOURS}</Notice>}
      {!notice && !mineStill && <Notice tone="warning">{NOT_YOURS}</Notice>}

      <View style={styles.section}>
        <Text style={styles.heading}>Deliver to</Text>
        <Text style={styles.strong}>{address.recipient}</Text>
        <Text style={styles.body}>{streetLine(address)}</Text>
        <Text style={styles.body}>{`${address.district} · ${address.city}, ${address.state} · ${postalCode(address.postalCode)}`}</Text>
      </View>

      <View style={styles.section}>
        <Text style={styles.heading}>{plural(shipment.items.reduce((n, i) => n + i.quantity, 0), 'item', 'items')}</Text>
        {shipment.items.map((item) => (
          <Text key={item.sku} style={styles.body}>{`${item.quantity} × ${item.title}`}</Text>
        ))}
      </View>

      {shipment.status === 'ASSIGNED' && (
        <View style={styles.actions}>
          <Button label="Confirm pickup" disabled={busy} onPress={() => void step(() => client.pickUp(shipment.id))} />
          <Button
            label="Give back"
            variant="secondary"
            disabled={busy}
            onPress={() => void step(() => client.release(shipment.id), () => router.back(), { goneIsDone: true })}
          />
          <Text style={styles.muted}>Give the package back if you cannot collect it; another courier can then claim it.</Text>
        </View>
      )}

      {shipment.status === 'PICKED_UP' && (
        <>
          <GpsPanel gps={gps} />
          <View style={styles.actions}>
            <Button
              label="Mark delivered"
              disabled={busy}
              onPress={() =>
                void step(async () => {
                  await gps.flush(); // the trail is complete before the shipment closes
                  return client.deliver(shipment.id);
                })
              }
            />
            {!choosingReason ? (
              <Button
                label="Report failed delivery"
                variant="danger"
                disabled={busy}
                onPress={() => setChoosingReason(true)}
              />
            ) : (
              <View style={styles.reasons} accessibilityLabel="Why did the delivery fail?">
                <Text style={styles.heading}>Why did the delivery fail?</Text>
                {FAILURE_REASONS.map(({ reason, label }) => (
                  <Button
                    key={reason}
                    label={label}
                    variant="secondary"
                    disabled={busy}
                    onPress={() =>
                      void step(async () => {
                        await gps.flush();
                        return client.fail(shipment.id, reason);
                      })
                    }
                  />
                ))}
                <Button label="Cancel" variant="secondary" disabled={busy} onPress={() => setChoosingReason(false)} />
              </View>
            )}
          </View>
        </>
      )}

      {shipment.status === 'DELIVERED' && <Notice tone="success">{`Delivered at ${timeOfDay(shipment.updatedAt)}.`}</Notice>}
      {shipment.status === 'DELIVERY_FAILED' && (
        <Notice tone="error">{`Delivery failed: ${failureText(shipment.failureReason)}.`}</Notice>
      )}
      {(shipment.status === 'DELIVERED' || shipment.status === 'DELIVERY_FAILED' || !mineStill) && (
        <Button label="Back to deliveries" variant="secondary" onPress={() => router.replace('/')} />
      )}
    </ScrollView>
  );
}

function failureText(reason: FailureReason | undefined): string {
  const label = FAILURE_REASONS.find((r) => r.reason === reason)?.label ?? 'no reason given';
  return label.charAt(0).toLowerCase() + label.slice(1);
}

function GpsPanel({ gps }: { gps: SandboxGps }) {
  let status: string;
  if (gps.state === 'rejected') {
    status = "The shipping service refused the last points. Check the phone's date and time.";
  } else if (gps.pending > 0 && gps.state === 'offline') {
    status = `${plural(gps.pending, 'point', 'points')} waiting for connection`;
  } else if (gps.lastSentAt) {
    status = `Last point sent ${timeOfDay(gps.lastSentAt, true)}`;
  } else {
    status = 'Recording a point every 5 seconds';
  }
  return (
    <View style={styles.gps} accessibilityLiveRegion="polite">
      <Text style={styles.gpsTitle}>Sandbox GPS · simulated route</Text>
      <Text style={styles.muted}>{status}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  page: { padding: space(4), gap: space(4), maxWidth: 640, width: '100%', alignSelf: 'center' },
  section: { gap: space(1) },
  titleRow: { flexDirection: 'row', alignItems: 'center', flexWrap: 'wrap', gap: space(2) },
  code: { fontSize: text.xl, fontWeight: weight.semibold, color: colors.text, letterSpacing: 0.5 },
  heading: { fontSize: text.sm, fontWeight: weight.semibold, color: colors.textMuted, textTransform: 'uppercase', letterSpacing: 0.4 },
  strong: { fontSize: text.lg, fontWeight: weight.semibold, color: colors.text },
  body: { fontSize: text.md, color: colors.text, lineHeight: 20 },
  muted: { fontSize: text.sm, color: colors.textMuted },
  actions: { gap: space(2) },
  reasons: {
    gap: space(2),
    padding: space(3),
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: radius,
    backgroundColor: colors.surface,
  },
  gps: {
    gap: space(1),
    padding: space(3),
    borderLeftWidth: 3,
    borderLeftColor: colors.warningFg,
    backgroundColor: colors.warningBg,
    borderRadius: radius,
  },
  gpsTitle: { fontSize: text.md, fontWeight: weight.semibold, color: colors.warningFg },
});
