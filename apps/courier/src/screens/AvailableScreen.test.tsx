import { fireEvent, render, screen, waitFor, within } from '@testing-library/react-native';

import { ApiError, NetworkError } from '../api/client';
import type { AvailableShipment } from '../api/types';
import { fakeClient, shipment, withSession } from '../test/fakes';
import { router } from '../test/router';
import { AvailableScreen } from './AvailableScreen';

jest.mock('expo-router', () => require('../test/router').mockExpoRouter());

beforeEach(() => jest.clearAllMocks());

const waiting = (overrides: Partial<AvailableShipment> = {}): AvailableShipment => ({
  id: 'a1',
  sellerName: 'Casa Aroma (sample)',
  district: 'Centro',
  city: 'Curitiba',
  state: 'PR',
  itemCount: 3,
  readySince: '2026-11-29T21:05:00Z',
  ...overrides,
});

describe('AvailableScreen', () => {
  it('lists packages waiting for a courier', async () => {
    const client = fakeClient({ available: jest.fn(async () => [waiting(), waiting({ id: 'a2', itemCount: 1, sellerName: 'Ateliê Fio (sample)' })]) });
    await render(withSession(<AvailableScreen />, { client }));

    expect(await screen.findByText('Casa Aroma (sample)')).toBeTruthy();
    expect(screen.getAllByText('Centro · Curitiba, PR')).toHaveLength(2);
    expect(screen.getByText('3 items')).toBeTruthy();
    expect(screen.getByText('1 item')).toBeTruthy();
    expect(screen.getAllByText(/^Waiting since \d{2}:\d{2}$/)).toHaveLength(2);
  });

  it('claims a package and opens it', async () => {
    const client = fakeClient({ available: jest.fn(async () => [waiting()]), claim: jest.fn(async () => shipment({ id: 'a1' })) });
    await render(withSession(<AvailableScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Claim package from Casa Aroma (sample)' }));

    expect(client.claim).toHaveBeenCalledWith('a1');
    expect(router.push).toHaveBeenCalledWith({ pathname: '/shipment/[id]', params: { id: 'a1' } });
  });

  it('tells the courier when someone else claimed it first and drops the row', async () => {
    const client = fakeClient({
      available: jest.fn(async () => [waiting(), waiting({ id: 'a2', sellerName: 'Ateliê Fio (sample)' })]),
      claim: jest.fn().mockRejectedValue(new ApiError(409, 'shipment-taken', 'shipment already taken')),
    });
    await render(withSession(<AvailableScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Claim package from Casa Aroma (sample)' }));

    expect(await screen.findByText('Another courier claimed this package.')).toBeTruthy();
    expect(screen.queryByText('Casa Aroma (sample)')).toBeNull();
    expect(screen.getByText('Ateliê Fio (sample)')).toBeTruthy();
    expect(router.push).not.toHaveBeenCalled();
  });

  it('can claim again after a lost response', async () => {
    const client = fakeClient({
      available: jest.fn(async () => [waiting()]),
      claim: jest.fn().mockRejectedValueOnce(new NetworkError(new TypeError('x'))).mockResolvedValue(shipment({ id: 'a1' })),
    });
    await render(withSession(<AvailableScreen />, { client }));
    const claim = await screen.findByRole('button', { name: 'Claim package from Casa Aroma (sample)' });

    await fireEvent.press(claim);
    expect(await screen.findByText(/Can't reach the shipping service/)).toBeTruthy();
    await fireEvent.press(screen.getByRole('button', { name: 'Claim package from Casa Aroma (sample)' }));

    expect(client.claim).toHaveBeenCalledTimes(2);
    expect(router.push).toHaveBeenCalledWith({ pathname: '/shipment/[id]', params: { id: 'a1' } });
  });

  it('disables claiming while a claim is running', async () => {
    const client = fakeClient({ available: jest.fn(async () => [waiting()]), claim: jest.fn(() => new Promise(() => {})) });
    await render(withSession(<AvailableScreen />, { client }));

    await fireEvent.press(await screen.findByRole('button', { name: 'Claim package from Casa Aroma (sample)' }));
    const row = screen.getByTestId('available-a1');

    expect(within(row).getByRole('button', { name: 'Claiming…' })).toBeDisabled();
  });

  it('says when nothing is waiting, and checks again on request', async () => {
    const client = fakeClient();
    await render(withSession(<AvailableScreen />, { client }));

    expect(await screen.findByText('No packages waiting')).toBeTruthy();
    expect(screen.getByText('Packages show up here when a seller has an order ready for pickup.')).toBeTruthy();
    expect(client.available).toHaveBeenCalledTimes(1);

    await fireEvent.press(screen.getByRole('button', { name: 'Check again' }));
    await waitFor(() => expect(client.available).toHaveBeenCalledTimes(2));
  });
});
