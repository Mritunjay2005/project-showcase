import { useEffect, useState } from 'react';
import type { Workspace, WorkspaceSummary } from '../../core/models';
import { getAllWorkspaces, listSummaries } from '../../platform/storage';
import { useStoredState } from './useStoredState';

export function useWorkspaces() {
  const state = useStoredState<WorkspaceSummary[]>(() => listSummaries(), []);
  return {
    summaries: state.data ?? [],
    loading: state.loading,
    error: state.error,
    reload: state.reload,
  };
}

export interface AllWorkspacesState {
  workspaces: Workspace[] | null;
  error: string | null;
}

/**
 * Loads full workspace bodies (titles + urls) only when a search needs them,
 * so opening the popup never reads every saved tab.
 */
export function useAllWorkspaces(enabled: boolean): AllWorkspacesState {
  const [all, setAll] = useState<Workspace[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;
    let request = 0;

    const load = () => {
      const current = ++request;
      void getAllWorkspaces()
        .then((list) => {
          if (cancelled || current !== request) return;
          setAll(list);
          setError(null);
        })
        .catch((err: unknown) => {
          if (cancelled || current !== request) return;
          setError(err instanceof Error ? err.message : 'Could not read saved tabs.');
        });
    };

    load();
    const onChanged = (
      _changes: Record<string, chrome.storage.StorageChange>,
      areaName: string,
    ) => {
      if (areaName === 'local') load();
    };
    chrome.storage.onChanged.addListener(onChanged);
    return () => {
      cancelled = true;
      chrome.storage.onChanged.removeListener(onChanged);
    };
  }, [enabled]);

  return enabled ? { workspaces: all, error } : { workspaces: null, error: null };
}
