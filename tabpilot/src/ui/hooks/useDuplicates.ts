import { useCallback, useEffect, useRef, useState } from 'react';
import type { ScanResult } from '../../core/models';
import { send } from '../../platform/messaging';

export interface DuplicatesState {
  data: ScanResult | null;
  loading: boolean;
  error: string | null;
  rescan: () => Promise<void>;
}

/**
 * Scans live tabs for duplicates and re-scans (debounced) whenever tabs or
 * settings change while the popup is open.
 */
export function useDuplicates(): DuplicatesState {
  const [data, setData] = useState<ScanResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const timer = useRef<number | null>(null);
  const alive = useRef(true);
  // Only the newest scan may update state, so a slow earlier reply can never
  // overwrite a newer result.
  const request = useRef(0);

  const rescan = useCallback(async () => {
    const current = ++request.current;
    const result = await send<ScanResult>({ type: 'duplicates/scan' });
    if (!alive.current || current !== request.current) return;
    if (result.ok) {
      setData(result.data);
      setError(null);
    } else {
      setError(result.error.message);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    alive.current = true;
    // Initial scan. State updates happen only after the async scan resolves.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    void rescan();

    const schedule = () => {
      if (timer.current !== null) window.clearTimeout(timer.current);
      timer.current = window.setTimeout(() => {
        timer.current = null;
        void rescan();
      }, 250);
    };

    const onUpdated = (
      _tabId: number,
      changeInfo: { url?: string; status?: string },
    ) => {
      if (changeInfo.url || changeInfo.status === 'complete') schedule();
    };

    // Only local settings (pinned handling) and tabs affect duplicates.
    const onStorage = (
      _changes: Record<string, chrome.storage.StorageChange>,
      areaName: string,
    ) => {
      if (areaName === 'local') schedule();
    };

    chrome.tabs.onCreated.addListener(schedule);
    chrome.tabs.onRemoved.addListener(schedule);
    chrome.tabs.onReplaced.addListener(schedule);
    chrome.tabs.onUpdated.addListener(onUpdated);
    chrome.windows.onRemoved.addListener(schedule);
    chrome.storage.onChanged.addListener(onStorage);

    return () => {
      alive.current = false;
      if (timer.current !== null) window.clearTimeout(timer.current);
      chrome.tabs.onCreated.removeListener(schedule);
      chrome.tabs.onRemoved.removeListener(schedule);
      chrome.tabs.onReplaced.removeListener(schedule);
      chrome.tabs.onUpdated.removeListener(onUpdated);
      chrome.windows.onRemoved.removeListener(schedule);
      chrome.storage.onChanged.removeListener(onStorage);
    };
  }, [rescan]);

  return { data, loading, error, rescan };
}
