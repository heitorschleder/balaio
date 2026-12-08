import AsyncStorage from '@react-native-async-storage/async-storage';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react-native';
import { useLocalSearchParams } from 'expo-router';

import { ApiError, NetworkError } from '../api/client';
import { fakeClient, shipment, withSession } from '../test/fakes';
import { router } from '../test/router';
import { ShipmentScreen } from './ShipmentScreen';

jest.mock('expo-router', () => require('../test/router').mockExpoRouter());

const ID = shipment().id;

beforeEach(async () => {
  jest.clearAllMocks();
  (useLocalSearchParams as jest.Mock).mockReturnValue({ id: ID });
  await AsyncStorage.clear();
});

describe('ShipmentScreen', () => {
  it('shows the tracking code, the address and the items', async () => {
    const client = fakeClient({ get: jest.fn(async () => shipment()) });
    await render(withSession(<ShipmentScreen />, { client }));

    expect(await screen.findByText('BLX7K2M9P4QR')).toBeTruthy();
    expect(screen.getByText('Ana Lima')).toBeTruthy();
    expect(screen.getByText('Rua das Flores, 120 – Apto 31')).toBeTruthy();
    expect(screen.getByText('Centro · Curitiba, PR · 80010-000')).toBeTruthy();
    expect(screen.getByText('2 × Café torrado 500 g')).toBeTruthy();
    expect(screen.getByText('1 × Filtro de papel 103')).toBeTruthy();
    expect(client.get).toHaveBeenCalledWith(ID);
  });

  it('tells the courier not to pick up a package whose order was refunded', async () => {
    const client = fakeClient({ get: jest.fn(async () => shipment({ status: 'CANCELLED' })) });
    await render(withSession(<ShipmentScreen />, { client }));

    expect(await screen.findByText('Order refunded. Do not pick this package up.')).toBeTruthy();
    expect(screen.getByText('Cancelled')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Confirm pickup' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Give back' })).toBeNull();
    expect(screen.getByRole('button', { name: 'Back to deliveries' })).toBeTruthy();
  });

  it('tells the courier to bring back a package whose order was refunded on the way', async () => {
    const client = fakeClient({ get: jest.fn(async () => shipment({ status: 'PICKED_UP', returnToSeller: true })) });
    await render(withSession(<ShipmentScreen />, { client }));

    expect(await screen.findByText('Order refunded. Bring this package back to Casa Aroma (sample).')).toBeTruthy();
  });

  it('confirms pickup', async () => {
    const client = fakeClient({
      get: jest.fn(async () => shipment()),
      pickUp: jest.fn(async () => shipment({ status: 'PICKED_UP' })),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Confirm pickup' }));

    expect(client.pickUp).toHaveBeenCalledWith(ID);
    expect(await screen.findByText('On the way')).toBeTruthy();
    expect(screen.getByText('Sandbox GPS · simulated route')).toBeTruthy();
  });

  it('gives a package back and leaves', async () => {
    const client = fakeClient({
      get: jest.fn(async () => shipment()),
      release: jest.fn(async () => shipment({ status: 'READY_FOR_PICKUP' })),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Give back' }));

    expect(client.release).toHaveBeenCalledWith(ID);
    expect(router.back).toHaveBeenCalled();
  });

  it('sends queued points before marking delivered', async () => {
    const order: string[] = [];
    const client = fakeClient({
      get: jest.fn(async () => shipment({ status: 'PICKED_UP' })),
      sendPositions: jest.fn(async () => {
        order.push('positions');
        return { accepted: 1, duplicates: 0 };
      }),
      deliver: jest.fn(async () => {
        order.push('deliver');
        return shipment({ status: 'DELIVERED', updatedAt: '2026-11-29T22:40:00Z' });
      }),
    });
    await AsyncStorage.setItem(
      `courier.positions.${ID}`,
      JSON.stringify([{ lat: -25.4, lng: -49.2, recordedAt: new Date().toISOString(), accuracyM: 8 }]),
    );
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Mark delivered' }));

    expect(await screen.findByText(/^Delivered at \d{2}:\d{2}\.$/)).toBeTruthy();
    expect(order).toEqual(['positions', 'deliver']);
    expect(screen.queryByRole('button', { name: 'Mark delivered' })).toBeNull();
  });

  it('reports a failed delivery with a reason', async () => {
    const client = fakeClient({
      get: jest.fn(async () => shipment({ status: 'PICKED_UP' })),
      fail: jest.fn(async () => shipment({ status: 'DELIVERY_FAILED', failureReason: 'RECIPIENT_ABSENT' })),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Report failed delivery' }));
    for (const reason of ['Recipient absent', 'Address not found', 'Refused by recipient', 'Package damaged']) {
      expect(screen.getByRole('button', { name: reason })).toBeTruthy();
    }
    await fireEvent.press(screen.getByRole('button', { name: 'Recipient absent' }));

    expect(client.fail).toHaveBeenCalledWith(ID, 'RECIPIENT_ABSENT');
    expect(await screen.findByText('Delivery failed: recipient absent.')).toBeTruthy();
  });

  it('can mark delivered again after a lost response', async () => {
    const client = fakeClient({
      get: jest.fn(async () => shipment({ status: 'PICKED_UP' })),
      deliver: jest
        .fn()
        .mockRejectedValueOnce(new NetworkError(new TypeError('x')))
        .mockResolvedValue(shipment({ status: 'DELIVERED' })),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Mark delivered' }));
    expect(await screen.findByText(/Can't reach the shipping service/)).toBeTruthy();
    await fireEvent.press(screen.getByRole('button', { name: 'Mark delivered' }));

    expect(client.deliver).toHaveBeenCalledTimes(2);
    expect(await screen.findByText(/^Delivered at/)).toBeTruthy();
  });

  it('shows the current state when the step was already done elsewhere', async () => {
    const client = fakeClient({
      get: jest
        .fn()
        .mockResolvedValueOnce(shipment())
        .mockResolvedValue(shipment({ status: 'READY_FOR_PICKUP' })),
      pickUp: jest.fn().mockRejectedValue(new ApiError(409, 'invalid-transition', 'shipment is READY_FOR_PICKUP')),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Confirm pickup' }));

    await waitFor(() => expect(client.get).toHaveBeenCalledTimes(2));
    expect(await screen.findByText('This package is no longer assigned to you.')).toBeTruthy();
  });

  it('says so when the shipment is not assigned to this courier', async () => {
    const client = fakeClient({ get: jest.fn().mockRejectedValue(new ApiError(404, 'not-found', 'x')) });
    await render(withSession(<ShipmentScreen />, { client }));

    expect(await screen.findByText('This package is no longer assigned to you.')).toBeTruthy();
  });

  it('leaves the old view when a reload finds the package is no longer mine', async () => {
    const client = fakeClient({
      get: jest.fn().mockResolvedValueOnce(shipment()).mockRejectedValue(new ApiError(404, 'not-found', 'x')),
      pickUp: jest.fn().mockRejectedValue(new ApiError(404, 'not-found', 'x')),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Confirm pickup' }));

    expect(await screen.findByRole('button', { name: 'Back to deliveries' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Confirm pickup' })).toBeNull();
    expect(screen.queryByText('BLX7K2M9P4QR')).toBeNull();
  });

  it('treats a retried give-back that finds the package gone as done', async () => {
    const client = fakeClient({
      get: jest.fn().mockResolvedValue(shipment()),
      release: jest
        .fn()
        .mockRejectedValueOnce(new NetworkError(new TypeError('x')))
        .mockRejectedValue(new ApiError(404, 'not-found', 'x')),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Give back' }));
    await fireEvent.press(await screen.findByRole('button', { name: 'Give back' }));

    expect(router.back).toHaveBeenCalledTimes(1);
  });

  it('shows the real state when the shipment is closed while on the way', async () => {
    jest.useFakeTimers();
    try {
      const client = fakeClient({
        get: jest
          .fn()
          .mockResolvedValueOnce(shipment({ status: 'PICKED_UP', updatedAt: new Date().toISOString() }))
          .mockResolvedValue(shipment({ status: 'DELIVERED' })),
        sendPositions: jest.fn().mockRejectedValue(new ApiError(409, 'invalid-transition', 'x')),
      });
      await render(withSession(<ShipmentScreen />, { client }));
      await screen.findByText('Sandbox GPS · simulated route');

      await act(async () => jest.advanceTimersByTimeAsync(5000));

      expect(await screen.findByText(/^Delivered at/)).toBeTruthy();
    } finally {
      jest.useRealTimers();
    }
  });

  it('shows where the package is in the delivery', async () => {
    const client = fakeClient({ get: jest.fn(async () => shipment({ status: 'PICKED_UP' })) });
    await render(withSession(<ShipmentScreen />, { client }));

    // List items, so the web build renders <li> and screen readers honour the name; the time is spoken too.
    expect(await screen.findByRole('listitem', { name: 'Claimed, done' })).toBeTruthy();
    expect(screen.getByRole('listitem', { name: /^Picked up, current step, \d\d:\d\d$/ })).toBeTruthy();
    expect(screen.getByRole('listitem', { name: 'Delivered, next' })).toBeTruthy();
  });

  it('ends the timeline with the failure and its reason', async () => {
    const client = fakeClient({
      get: jest.fn(async () => shipment({ status: 'DELIVERY_FAILED', failureReason: 'RECIPIENT_ABSENT' })),
    });
    await render(withSession(<ShipmentScreen />, { client }));

    expect(await screen.findByRole('listitem', { name: /^Delivery failed: recipient absent, \d\d:\d\d$/ })).toBeTruthy();
  });

  it('has no timeline for a package that was given back', async () => {
    const client = fakeClient({ get: jest.fn(async () => shipment({ status: 'READY_FOR_PICKUP' })) });
    await render(withSession(<ShipmentScreen />, { client }));

    await screen.findByText('This package is no longer assigned to you.');
    expect(screen.queryByLabelText(/^Claimed/)).toBeNull();
  });

  // The native renderer never folds an icon into a button's name; the web e2e (role + name) is the real guard.
  it('keeps the action names the same with their icons', async () => {
    const client = fakeClient({ get: jest.fn(async () => shipment({ status: 'PICKED_UP' })) });
    await render(withSession(<ShipmentScreen />, { client }));

    expect(await screen.findByRole('button', { name: 'Mark delivered' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Report failed delivery' })).toBeTruthy();
  });
});
