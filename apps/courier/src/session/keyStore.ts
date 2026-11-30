import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';

export type KeyStore = {
  load(): Promise<string | null>;
  save(key: string): Promise<void>;
  remove(): Promise<void>;
};

const NAME = 'balaio.courierKey';

/** The device keychain / keystore. */
const secureKeyStore: KeyStore = {
  load: () => SecureStore.getItemAsync(NAME),
  save: (key) => SecureStore.setItemAsync(NAME, key),
  remove: () => SecureStore.deleteItemAsync(NAME),
};

/** Browsers have no keychain; the web build keeps the key in memory only, so a reload signs out. */
export function memoryKeyStore(initial: string | null = null): KeyStore {
  let key = initial;
  return {
    load: async () => key,
    save: async (value) => {
      key = value;
    },
    remove: async () => {
      key = null;
    },
  };
}

export const defaultKeyStore: KeyStore = Platform.OS === 'web' ? memoryKeyStore() : secureKeyStore;
