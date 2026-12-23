import { useCallback, useEffect, useRef, useState } from 'react';

export interface StoredState<T> {
  data: T | null;
  loading: boolean;
  error: string | null;
  reload: () => Promise<void>;
}

/**
 * Loads data from chrome.storage and stays in sync with it.
 * Reads go straight to storage (fast, no service-worker round trip);
 * writes always go through the worker.
 */
export function useStoredState<T>(loader: () => Promise<T>, deps: unknown[] = []): StoredState<T> {
  const [data, setData] = useState<T | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loaderRef = useRef(loader);

  const aliveRef = useRef(true);
  // Only the newest load may update state; an older, slower read finishing
  // last must not overwrite fresher data with a stale snapshot.
  const requestRef = useRef(0);

  const reload = useCallback(async () => {
    const request = ++requestRef.current;
    try {
      const next = await loaderRef.current();
      if (!aliveRef.current || request !== requestRef.current) return;
      setData(next);
      setError(null);
    } catch (err) {
      if (!aliveRef.current || request !== requestRef.current) return;
      setError(err instanceof Error ? err.message : 'Could not load your data.');
    } finally {
      if (aliveRef.current && request === requestRef.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    loaderRef.current = loader;
  });

  useEffect(() => {
    aliveRef.current = true;
    return () => {
      aliveRef.current = false;
    };
  }, []);

  useEffect(() => {
    void reload();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);

  useEffect(() => {
    const onChange = (_changes: Record<string, chrome.storage.StorageChange>, areaName: string) => {
      if (areaName === 'local') void reload();
    };
    chrome.storage.onChanged.addListener(onChange);
    return () => chrome.storage.onChanged.removeListener(onChange);
  }, [reload]);

  return { data, loading, error, reload };
}
