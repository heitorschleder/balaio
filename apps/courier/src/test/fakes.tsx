import type { ReactNode } from 'react';

import type { Client } from '../api/client';
import type { CourierShipment } from '../api/types';
import { memoryKeyStore, type KeyStore } from '../session/keyStore';
import { SessionProvider } from '../session/SessionContext';

export const KEY = 'ck_test_' + 'A'.repeat(32);

export type FakeClient = { [K in keyof Client]: jest.Mock };

/** A client whose every call is a jest mock; tests set the answers they need. */
export function fakeClient(overrides: Partial<FakeClient> = {}): FakeClient {
  return {
    mine: jest.fn(async () => []),
    available: jest.fn(async () => []),
    get: jest.fn(),
    claim: jest.fn(),
    release: jest.fn(),
    pickUp: jest.fn(),
    deliver: jest.fn(),
    fail: jest.fn(),
    sendPositions: jest.fn(async () => ({ accepted: 1, duplicates: 0 })),
    ...overrides,
  };
}

export function withSession(
  ui: ReactNode,
  { client = fakeClient(), keyStore = memoryKeyStore(KEY) }: { client?: FakeClient; keyStore?: KeyStore } = {},
) {
  return (
    <SessionProvider keyStore={keyStore} makeClient={() => client as unknown as Client}>
      {ui}
    </SessionProvider>
  );
}

export function shipment(overrides: Partial<CourierShipment> = {}): CourierShipment {
  return {
    id: '7f1c2a9e-3b4d-4e5f-8a6b-1c2d3e4f5a6b',
    trackingCode: 'BLX7K2M9P4QR',
    status: 'ASSIGNED',
    sellerName: 'Casa Aroma (sample)',
    address: {
      recipient: 'Ana Lima',
      street: 'Rua das Flores',
      number: '120',
      complement: 'Apto 31',
      district: 'Centro',
      city: 'Curitiba',
      state: 'PR',
      postalCode: '80010000',
    },
    items: [
      { sku: 'CAF-500', title: 'Café torrado 500 g', quantity: 2 },
      { sku: 'FIL-103', title: 'Filtro de papel 103', quantity: 1 },
    ],
    updatedAt: '2026-11-29T22:00:00Z',
    ...overrides,
  };
}
