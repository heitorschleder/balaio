/** Shipping service address, fixed at build time. Android emulators reach the host at 10.0.2.2. */
export const SHIPPING_URL = process.env.EXPO_PUBLIC_SHIPPING_URL ?? 'http://localhost:8422';

/** The sandbox sample courier seeded by compose (README). */
export const SAMPLE_COURIER_KEY = 'ck_test_SampleCourierJoaoSandbox00000001';
