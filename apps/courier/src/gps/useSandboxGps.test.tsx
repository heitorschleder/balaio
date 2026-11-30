import AsyncStorage from '@react-native-async-storage/async-storage';
import { act, render, screen } from '@testing-library/react-native';
import { Text } from 'react-native';

import { NetworkError } from '../api/client';
import type { CourierShipment } from '../api/types';
import { fakeClient, shipment, withSession } from '../test/fakes';
import { useSandboxGps } from './useSandboxGps';

const PICKED_UP_AT = Date.parse('2026-11-29T22:00:00.000Z');

function Probe({ value }: { value: CourierShipment }) {
  const gps = useSandboxGps(value, { intervalMs: 5000 });
  return (
    <Text>
      {`${gps.state} pending=${gps.pending} last=${gps.lastSentAt ? gps.lastSentAt.toISOString() : 'none'}`}
    </Text>
  );
}

beforeEach(async () => {
  jest.useFakeTimers({ now: PICKED_UP_AT + 1000 });
  await AsyncStorage.clear();
});

afterEach(() => jest.useRealTimers());

const tick = () => act(async () => jest.advanceTimersByTimeAsync(5000));

describe('useSandboxGps', () => {
  it('records and sends a point every interval while on the way', async () => {
    const client = fakeClient();
    const onTheWay = shipment({ status: 'PICKED_UP', updatedAt: new Date(PICKED_UP_AT).toISOString() });
    await render(withSession(<Probe value={onTheWay} />, { client }));

    await tick();
    await tick();

    expect(client.sendPositions).toHaveBeenCalledTimes(2);
    const [id, points] = client.sendPositions.mock.calls[1];
    expect(id).toBe(onTheWay.id);
    expect(points).toHaveLength(1);
    expect(points[0]).toMatchObject({ recordedAt: '2026-11-29T22:00:11.000Z', accuracyM: 8 });
    expect(points[0].lat).toBeLessThan(-25);
    expect(screen.getByText('idle pending=0 last=2026-11-29T22:00:11.000Z')).toBeTruthy();
  });

  it('does nothing before pickup', async () => {
    const client = fakeClient();
    await render(withSession(<Probe value={shipment({ status: 'ASSIGNED' })} />, { client }));

    await tick();

    expect(client.sendPositions).not.toHaveBeenCalled();
  });

  it('keeps points while offline and counts them', async () => {
    const client = fakeClient({ sendPositions: jest.fn().mockRejectedValue(new NetworkError(new TypeError('x'))) });
    const onTheWay = shipment({ status: 'PICKED_UP', updatedAt: new Date(PICKED_UP_AT).toISOString() });
    await render(withSession(<Probe value={onTheWay} />, { client }));

    await tick();
    await tick();
    await tick();

    expect(screen.getByText('offline pending=3 last=none')).toBeTruthy();
  });

  it('continues the route after a restart instead of starting over', async () => {
    const client = fakeClient();
    const onTheWay = shipment({ status: 'PICKED_UP', updatedAt: new Date(PICKED_UP_AT - 10 * 60_000).toISOString() });
    const fresh = shipment({ status: 'PICKED_UP', updatedAt: new Date(PICKED_UP_AT).toISOString() });
    const first = await render(withSession(<Probe value={onTheWay} />, { client }));
    await tick();
    await first.unmount();
    const late = client.sendPositions.mock.calls[0][1][0];
    client.sendPositions.mockClear();

    await render(withSession(<Probe value={fresh} />, { client }));
    await tick();
    const early = client.sendPositions.mock.calls[0][1][0];

    expect(late.lat === early.lat && late.lng === early.lng).toBe(false);
  });
});
