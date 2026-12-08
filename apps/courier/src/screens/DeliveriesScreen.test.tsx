import { fireEvent, render, screen } from '@testing-library/react-native';

import { ApiError, NetworkError } from '../api/client';
import { memoryKeyStore } from '../session/keyStore';
import { fakeClient, KEY, shipment, withSession } from '../test/fakes';
import { router } from '../test/router';
import { DeliveriesScreen } from './DeliveriesScreen';

jest.mock('expo-router', () => require('../test/router').mockExpoRouter());

beforeEach(() => jest.clearAllMocks());

describe('DeliveriesScreen', () => {
  it('lists my shipments with their status', async () => {
    const client = fakeClient({
      mine: jest.fn(async () => [
        shipment({ status: 'PICKED_UP' }),
        shipment({ id: 'other', sellerName: 'Ateliê Fio (sample)', status: 'ASSIGNED', address: { ...shipment().address, district: 'Batel' } }),
      ]),
    });
    await render(withSession(<DeliveriesScreen />, { client }));

    expect(await screen.findByText('Casa Aroma (sample)')).toBeTruthy();
    expect(screen.getByText('On the way')).toBeTruthy();
    expect(screen.getByText('Assigned to you')).toBeTruthy();
    expect(screen.getByText('Rua das Flores, 120 · Batel')).toBeTruthy();
    expect(screen.getAllByText('Curitiba, PR · 3 items')).toHaveLength(2);
  });

  it('keeps a package cancelled by a refund in the list, marked as cancelled', async () => {
    const client = fakeClient({ mine: jest.fn(async () => [shipment({ status: 'CANCELLED' })]) });
    await render(withSession(<DeliveriesScreen />, { client }));

    expect(await screen.findByText('Cancelled')).toBeTruthy();
  });

  it('opens a shipment', async () => {
    const client = fakeClient({ mine: jest.fn(async () => [shipment()]) });
    await render(withSession(<DeliveriesScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: /Casa Aroma \(sample\)/ }));

    expect(router.push).toHaveBeenCalledWith({ pathname: '/shipment/[id]', params: { id: shipment().id } });
  });

  it('explains how to get work when nothing is assigned', async () => {
    await render(withSession(<DeliveriesScreen />));

    expect(await screen.findByText('No deliveries assigned to you')).toBeTruthy();
    expect(screen.getByText('Claim a package waiting for a courier to start a delivery.')).toBeTruthy();

    await fireEvent.press(screen.getByRole('button', { name: 'See available packages' }));
    expect(router.navigate).toHaveBeenCalledWith('/available');
  });

  it('offers a retry when the service cannot be reached', async () => {
    const client = fakeClient({
      mine: jest.fn().mockRejectedValueOnce(new NetworkError(new TypeError('x'))).mockResolvedValue([shipment()]),
    });
    await render(withSession(<DeliveriesScreen />, { client }));

    expect(await screen.findByText(/Can't reach the shipping service/)).toBeTruthy();
    await fireEvent.press(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByText('Casa Aroma (sample)')).toBeTruthy();
  });

  it('signs out when the key stops working', async () => {
    const keyStore = memoryKeyStore(KEY);
    const client = fakeClient({ mine: jest.fn().mockRejectedValue(new ApiError(401, 'unauthenticated', 'x')) });
    await render(withSession(<DeliveriesScreen />, { client, keyStore }));

    expect(await screen.findByText('signed out')).toBeTruthy();
    expect(await keyStore.load()).toBeNull();
  });
});
