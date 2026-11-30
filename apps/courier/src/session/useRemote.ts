import { useFocusEffect } from 'expo-router';
import { useCallback, useRef, useState } from 'react';

import { useSession } from './SessionContext';

export type Remote<T> = {
  data: T | null;
  error: string | null;
  /** What the last failed load threw, for screens that react to a specific status. */
  failure: unknown;
  loading: boolean;
  refreshing: boolean;
  /** Loads again; `refreshing` is true while it runs if there is data on screen already. */
  reload: () => Promise<void>;
  setData: (update: (current: T | null) => T | null) => void;
};

/** Loads `load()` whenever the screen gains focus, with the session's error handling (401 signs out). */
export function useRemote<T>(load: () => Promise<T>): Remote<T> {
  const { handleError } = useSession();
  const [data, setDataState] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const hasData = useRef(false);

  const reload = useCallback(async () => {
    if (hasData.current) setRefreshing(true);
    else setLoading(true);
    try {
      const next = await load();
      hasData.current = true;
      setDataState(next);
      setError(null);
      setFailure(null);
    } catch (e) {
      setFailure(e);
      setError(handleError(e));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, [load, handleError]);

  useFocusEffect(
    useCallback(() => {
      void reload();
    }, [reload]),
  );

  const setData = useCallback((update: (current: T | null) => T | null) => setDataState(update), []);

  return { data, error, failure, loading, refreshing, reload, setData };
}
