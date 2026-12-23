import { useMemo, useRef, useState } from 'react';
import type {
  RestoreMode,
  RestoreReport,
  WorkspaceSummary,
  WorkspaceTab,
} from '../../core/models';
import { toSummary } from '../../core/workspace';
import { send } from '../../platform/messaging';
import { getWorkspace } from '../../platform/storage';
import type { BannerKind } from '../components/Banner';
import { Button } from '../components/Button';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { EmptyState } from '../components/EmptyState';
import { Spinner } from '../components/Spinner';
import { IconLayers, IconPlus, IconSearch, IconX } from '../components/icons';
import { useAllWorkspaces } from '../hooks/useWorkspaces';
import { plural } from '../lib/format';
import { WorkspaceCard } from './WorkspaceCard';

interface WorkspacesViewProps {
  summaries: WorkspaceSummary[];
  loading: boolean;
  error: string | null;
  reload: () => Promise<void>;
  lazyRestore: boolean;
  windowId: number | null;
  onStatus: (kind: BannerKind, text: string) => void;
  onRequestSave: () => void;
}

interface Row {
  summary: WorkspaceSummary;
  match: string | null;
}

export function WorkspacesView({
  summaries,
  loading,
  error,
  reload,
  lazyRestore,
  windowId,
  onStatus,
  onRequestSave,
}: WorkspacesViewProps) {
  const [query, setQuery] = useState('');
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [expandedTabs, setExpandedTabs] = useState<WorkspaceTab[] | null>(null);
  const expandedRef = useRef<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [pendingDelete, setPendingDelete] = useState<WorkspaceSummary | null>(null);
  const [deleting, setDeleting] = useState(false);

  const needle = query.trim().toLowerCase();
  const needBodies = needle.length >= 2;
  const { workspaces: all, error: bodiesError } = useAllWorkspaces(needBodies);

  const rows = useMemo<Row[] | null>(() => {
    if (!needle) return summaries.map((summary) => ({ summary, match: null }));
    if (needle.length < 2) {
      return summaries
        .filter((summary) => summary.name.toLowerCase().includes(needle))
        .map((summary) => ({ summary, match: null }));
    }
    if (!all) return null;

    const result: Row[] = [];
    for (const workspace of all) {
      if (workspace.name.toLowerCase().includes(needle)) {
        result.push({ summary: toSummary(workspace), match: null });
        continue;
      }
      const hit = workspace.tabs.find(
        (tab) =>
          tab.title.toLowerCase().includes(needle) || tab.url.toLowerCase().includes(needle),
      );
      if (hit) result.push({ summary: toSummary(workspace), match: hit.title || hit.url });
    }
    return result;
  }, [needle, summaries, all]);

  const toggleExpanded = async (id: string) => {
    if (expandedRef.current === id) {
      expandedRef.current = null;
      setExpandedId(null);
      setExpandedTabs(null);
      return;
    }
    expandedRef.current = id;
    setExpandedId(id);
    setExpandedTabs(null);
    try {
      const workspace = await getWorkspace(id);
      if (expandedRef.current === id) {
        setExpandedTabs(workspace?.tabs ?? []);
        if (!workspace) onStatus('err', 'That workspace could not be loaded. It may have been deleted.');
      }
    } catch {
      if (expandedRef.current === id) {
        setExpandedTabs([]);
        onStatus('err', 'Could not load the tabs in that workspace.');
      }
    }
  };

  const handleRestore = async (summary: WorkspaceSummary, mode: RestoreMode) => {
    if (windowId == null) {
      onStatus('err', 'Could not work out which window this popup belongs to. Close and reopen it.');
      return;
    }
    setBusyId(summary.id);
    const result = await send<RestoreReport>({
      type: 'workspace/restore',
      id: summary.id,
      mode,
      lazy: lazyRestore,
      windowId,
    });
    setBusyId(null);

    if (!result.ok) {
      onStatus('err', result.error.message);
      return;
    }

    const { created, skipped } = result.data;
    if (skipped.length > 0) {
      onStatus(
        'info',
        `Opened ${plural(created, 'tab')} from “${summary.name}”. ${skipped.length} could not be reopened.`,
      );
    } else if (mode === 'new-window') {
      // The user is looking at the new window now.
      window.close();
    } else {
      onStatus('ok', `Added ${plural(created, 'tab')} from “${summary.name}” to this window.`);
    }
  };

  const handleRename = async (summary: WorkspaceSummary, name: string): Promise<boolean> => {
    setBusyId(summary.id);
    const result = await send<WorkspaceSummary>({
      type: 'workspace/rename',
      id: summary.id,
      name,
    });
    setBusyId(null);
    if (!result.ok) {
      onStatus('err', result.error.message);
      return false;
    }
    await reload();
    onStatus('ok', `Renamed to “${result.data.name}”.`);
    return true;
  };

  const confirmDelete = async () => {
    if (!pendingDelete) return;
    setDeleting(true);
    const result = await send<{ id: string }>({ type: 'workspace/delete', id: pendingDelete.id });
    setDeleting(false);
    const name = pendingDelete.name;
    setPendingDelete(null);
    if (!result.ok) {
      onStatus('err', result.error.message);
      return;
    }
    if (expandedRef.current === pendingDelete.id) {
      expandedRef.current = null;
      setExpandedId(null);
      setExpandedTabs(null);
    }
    await reload();
    onStatus('ok', `Deleted “${name}”.`);
  };

  if (loading && summaries.length === 0) {
    return (
      <div className="flex items-center justify-center py-12 text-slate-400">
        <Spinner className="size-4" />
      </div>
    );
  }

  if (error) {
    return (
      <EmptyState
        icon={<IconLayers className="size-5" />}
        title="Could not load workspaces"
        description={error}
        action={
          <Button size="sm" onClick={() => void reload()}>
            Try again
          </Button>
        }
      />
    );
  }

  if (summaries.length === 0) {
    return (
      <EmptyState
        icon={<IconLayers className="size-5" />}
        title="No saved workspaces yet"
        description="Open the tabs you want to keep, then save the whole window here to restore it any time."
        action={
          <Button size="sm" variant="primary" onClick={onRequestSave}>
            <IconPlus className="size-3.5" /> Save this window
          </Button>
        }
      />
    );
  }

  return (
    <div className="space-y-2.5">
      <div className="relative">
        <IconSearch className="pointer-events-none absolute left-2.5 top-1/2 size-3.5 -translate-y-1/2 text-slate-400" />
        <input
          type="search"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="Search name, tab title or URL"
          aria-label="Search workspaces"
          className="h-8 w-full rounded-lg border border-slate-200 bg-white pl-8 pr-8 text-[12.5px] text-slate-800 placeholder:text-slate-400 outline-none focus:border-indigo-400 focus:ring-2 focus:ring-indigo-100"
        />
        {query && (
          <button
            type="button"
            onClick={() => setQuery('')}
            aria-label="Clear search"
            className="absolute right-2 top-1/2 -translate-y-1/2 rounded p-0.5 text-slate-400 hover:bg-slate-100 hover:text-slate-600"
          >
            <IconX className="size-3.5" />
          </button>
        )}
      </div>

      {needBodies && (
        <p className="px-0.5 text-[11px] text-slate-400">
          Searching workspace names and saved tab titles &amp; URLs.
        </p>
      )}

      {needBodies && bodiesError && all === null ? (
        <p role="alert" className="px-1 py-6 text-center text-[12px] text-rose-600">
          Could not search saved tabs: {bodiesError}
        </p>
      ) : rows === null ? (
        <p className="flex items-center justify-center gap-2 py-8 text-[12px] text-slate-400">
          <Spinner className="size-3.5" /> Searching saved tabs…
        </p>
      ) : rows.length === 0 ? (
        <EmptyState
          icon={<IconSearch className="size-5" />}
          title="No matching workspaces"
          description={`Nothing matches “${query.trim()}”. Try a different name, tab title or domain.`}
          action={
            <Button size="sm" onClick={() => setQuery('')}>
              Clear search
            </Button>
          }
        />
      ) : (
        <ul className="space-y-2">
          {rows.map(({ summary, match }) => (
            <li key={summary.id}>
              <WorkspaceCard
                summary={summary}
                expanded={expandedId === summary.id}
                tabs={expandedId === summary.id ? expandedTabs : null}
                busy={busyId === summary.id}
                onToggle={() => void toggleExpanded(summary.id)}
                onRestore={(mode) => void handleRestore(summary, mode)}
                onRename={(name) => handleRename(summary, name)}
                onDelete={() => setPendingDelete(summary)}
              />
              {match && (
                <p className="mt-1 truncate px-2 text-[11px] text-slate-400" title={match}>
                  Match: <span className="text-slate-500">{match}</span>
                </p>
              )}
            </li>
          ))}
        </ul>
      )}

      {pendingDelete && (
        <ConfirmDialog
          title={`Delete “${pendingDelete.name}”?`}
          body={`This removes the saved workspace and its ${plural(pendingDelete.tabCount, 'tab')} from this device. Open tabs are not affected.`}
          confirmLabel="Delete"
          busy={deleting}
          onConfirm={() => void confirmDelete()}
          onCancel={() => setPendingDelete(null)}
        />
      )}
    </div>
  );
}
