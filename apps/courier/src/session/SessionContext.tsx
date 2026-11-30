import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';

import { ApiError, createClient, type Client } from '../api/client';
import { SHIPPING_URL } from '../config';
import { defaultKeyStore, type KeyStore } from './keyStore';
import { messageFor } from './messages';

export const KEY_FORMAT = /^ck_test_[A-Za-z0-9]{32}$/;

export type Session = {
  status: 'loading' | 'signedOut' | 'signedIn';
  client: Client | null;
  /** Checks the key against the service, then keeps it. Throws what the service answered. */
  signIn(key: string): Promise<void>;
  signOut(): Promise<void>;
  /** The message for a failed request; a 401 also signs out, since the key no longer works. */
  handleError(error: unknown): string;
};

const SessionContext = createContext<Session | null>(null);

type Props = {
  children: ReactNode;
  keyStore?: KeyStore;
  makeClient?: (key: string) => Client;
};

const defaultMakeClient = (key: string) => createClient({ baseUrl: SHIPPING_URL, key });

export function SessionProvider({ children, keyStore = defaultKeyStore, makeClient = defaultMakeClient }: Props) {
  const [status, setStatus] = useState<Session['status']>('loading');
  const [client, setClient] = useState<Client | null>(null);

  useEffect(() => {
    let active = true;
    keyStore
      .load()
      .catch(() => null)
      .then((key) => {
        if (!active) return;
        if (key && KEY_FORMAT.test(key)) {
          setClient(makeClient(key));
          setStatus('signedIn');
        } else {
          setStatus('signedOut');
        }
      });
    return () => {
      active = false;
    };
  }, [keyStore, makeClient]);

  const signIn = useCallback(
    async (key: string) => {
      const candidate = makeClient(key);
      await candidate.mine();
      await keyStore.save(key);
      setClient(candidate);
      setStatus('signedIn');
    },
    [keyStore, makeClient],
  );

  const signOut = useCallback(async () => {
    setClient(null);
    setStatus('signedOut');
    await keyStore.remove().catch(() => undefined);
  }, [keyStore]);

  const handleError = useCallback(
    (error: unknown) => {
      if (error instanceof ApiError && error.status === 401) {
        void signOut();
      }
      return messageFor(error);
    },
    [signOut],
  );

  const value = useMemo(
    () => ({ status, client, signIn, signOut, handleError }),
    [status, client, signIn, signOut, handleError],
  );
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): Session {
  const session = useContext(SessionContext);
  if (!session) {
    throw new Error('useSession must be used inside SessionProvider');
  }
  return session;
}

/** The client of a signed-in screen; screens under the signed-in layout always have one. */
export function useClient(): Client {
  const { client } = useSession();
  if (!client) {
    throw new Error('useClient needs a signed-in session');
  }
  return client;
}
