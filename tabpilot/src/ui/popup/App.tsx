import { useCallback, useState, type FormEvent, type ReactNode } from 'react';
import type { Meta, SaveResult } from '../../core/models';
import { truncate } from '../../core/workspace';
import { MAX_TABS_PER_WORKSPACE } from '../../shared/constants';
import { getMeta } from '../../platform/storage';
import { send } from '../../platform/messaging';
import { Banner, type BannerData, type BannerKind } from '../components/Banner';
import { Button } from '../components/Button';
import { Spinner } from '../components/Spinner';
import { IconPlus, IconSliders, IconX, Logo } from '../components/icons';
import { useCurrentWindow } from '../hooks/useCurrentWindow';
import { useDuplicates } from '../hooks/useDuplicates';
import { useStoredState } from '../hooks/useStoredState';
import { useWorkspaces } from '../hooks/useWorkspaces';
import { cx } from '../lib/cx';
import { plural } from '../lib/format';
import { DuplicatesView } from './DuplicatesView';
import { WorkspacesView } from './WorkspacesView';

type View = 'workspaces' | 'duplicates';

export function App() {
  const workspaces = useWorkspaces();
  const duplicates = useDuplicates();
  const win = useCurrentWindow();
  const meta = useStoredState<Meta>(() => getMeta(), []);

  const [view, setView] = useState<View>('workspaces');
  const [banner, setBanner] = useState<BannerData | null>(null);
  const [saveOpen, setSaveOpen] = useState(false);
  const [name, setName] = useState('');
  const [saving, setSaving] = useState(false);

  const lazyRestore = meta.data?.settings.lazyRestore ?? true;
  const removable = duplicates.data?.removableCount ?? 0;

  const showStatus = useCallback((kind: BannerKind, text: string) => {
    setBanner({ kind, text });
  }, []);

  const openSaveForm = () => {
    const active = win.activeTitle.trim();
    setName(active ? truncate(active, 48) : '');
    setBanner(null);
    setSaveOpen(true);
  };

  const handleSave = async (event: FormEvent) => {
    event.preventDefault();
    if (saving) return;

    if (win.windowId == null) {
      showStatus('err', 'Could not determine the current window. Close and reopen the popup.');
      return;
    }
    if (!name.trim()) {
      showStatus('err', 'Give the workspace a name first.');
      return;
    }

    setSaving(true);
    const result = await send<SaveResult>({
      type: 'workspace/save',
      name,
      windowId: win.windowId,
    });
    setSaving(false);

    if (!result.ok) {
      showStatus('err', result.error.message);
      return;
    }

    const { summary, skipped } = result.data;
    setSaveOpen(false);
    setBanner({
      kind: skipped > 0 ? 'info' : 'ok',
      text:
        skipped > 0
          ? `Saved “${summary.name}” with ${plural(summary.tabCount, 'tab')}. ${skipped} tab${skipped === 1 ? '' : 's'} could not be saved (restricted pages, or beyond the ${MAX_TABS_PER_WORKSPACE}-tab limit).`
          : `Saved “${summary.name}” with ${plural(summary.tabCount, 'tab')}.`,
    });
    await workspaces.reload();
  };

  return (
    <div className="flex h-[560px] w-[400px] flex-col overflow-hidden bg-slate-50 text-slate-900">
      <header className="flex items-center gap-2.5 border-b border-slate-200 bg-white px-3 py-2.5">
        <Logo className="size-7 shrink-0" />
        <div className="min-w-0 flex-1">
          <h1 className="text-[13.5px] font-semibold leading-tight tracking-tight">TabPilot</h1>
          <p className="truncate text-[11px] leading-tight text-slate-500">
            {win.windowId == null
              ? 'Connecting to this window…'
              : `${plural(win.tabCount, 'tab')} in this window`}
          </p>
        </div>
        {!saveOpen && (
          <Button
            size="sm"
            variant="primary"
            onClick={openSaveForm}
            disabled={win.windowId == null}
            title="Save every tab in this window as a workspace"
          >
            <IconPlus className="size-3.5" /> Save window
          </Button>
        )}
      </header>

      {saveOpen && (
        <form onSubmit={handleSave} className="border-b border-slate-200 bg-white px-3 pb-3 pt-2">
          <label htmlFor="workspace-name" className="text-[11px] font-medium text-slate-500">
            Workspace name
          </label>
          <div className="mt-1 flex items-center gap-1.5">
            <input
              id="workspace-name"
              autoFocus
              value={name}
              onChange={(event) => setName(event.target.value)}
              maxLength={60}
              placeholder="e.g. Research — Q4 planning"
              disabled={saving}
              className="h-8 min-w-0 flex-1 rounded-lg border border-slate-300 px-2.5 text-[13px] outline-none placeholder:text-slate-400 focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100 disabled:bg-slate-50"
            />
            <Button type="submit" size="sm" variant="primary" disabled={saving || !name.trim()}>
              {saving && <Spinner className="size-3" />}
              Save
            </Button>
            <button
              type="button"
              onClick={() => setSaveOpen(false)}
              disabled={saving}
              aria-label="Cancel saving"
              className="inline-flex size-7 items-center justify-center rounded-lg text-slate-400 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-40"
            >
              <IconX className="size-4" />
            </button>
          </div>
          <p className="mt-1 text-[11px] text-slate-400">
            {win.windowId == null
              ? 'Waiting for the current window…'
              : `Saves ${plural(win.tabCount, 'tab')}. chrome:// pages and other restricted tabs are skipped.`}
          </p>
        </form>
      )}

      <nav
        role="tablist"
        aria-label="TabPilot views"
        className="flex items-center gap-1 border-b border-slate-200 bg-white px-2.5 py-1.5"
      >
        <ViewTab active={view === 'workspaces'} onClick={() => setView('workspaces')}>
          Workspaces
          <CountPill muted={workspaces.summaries.length === 0}>
            {workspaces.summaries.length}
          </CountPill>
        </ViewTab>
        <ViewTab active={view === 'duplicates'} onClick={() => setView('duplicates')}>
          Duplicates
          {removable > 0 && <CountPill tone="amber">{removable}</CountPill>}
        </ViewTab>
      </nav>

      <main className="flex-1 overflow-y-auto">
        {banner && <Banner banner={banner} onDismiss={() => setBanner(null)} />}
        <div className="px-3 pb-3 pt-3">
          {view === 'workspaces' ? (
            <WorkspacesView
              summaries={workspaces.summaries}
              loading={workspaces.loading}
              error={workspaces.error}
              reload={workspaces.reload}
              lazyRestore={lazyRestore}
              windowId={win.windowId}
              onStatus={showStatus}
              onRequestSave={openSaveForm}
            />
          ) : (
            <DuplicatesView state={duplicates} onStatus={showStatus} />
          )}
        </div>
      </main>

      <footer className="flex items-center justify-between border-t border-slate-200 bg-white px-3 py-1.5">
        <span className="text-[11px] text-slate-400">Stored on this device only · no network</span>
        <button
          type="button"
          onClick={() => void chrome.runtime.openOptionsPage()}
          className="inline-flex items-center gap-1 rounded-md px-1.5 py-1 text-[11px] font-medium text-slate-500 transition-colors hover:bg-slate-100 hover:text-slate-800"
        >
          <IconSliders className="size-3.5" /> Settings
        </button>
      </footer>
    </div>
  );
}

function ViewTab({
  active,
  onClick,
  children,
}: {
  active: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      role="tab"
      aria-selected={active}
      onClick={onClick}
      className={cx(
        'inline-flex h-7 items-center gap-1.5 rounded-lg px-2.5 text-[12.5px] font-medium transition-colors',
        active
          ? 'bg-indigo-50 text-indigo-700'
          : 'text-slate-500 hover:bg-slate-100 hover:text-slate-800',
      )}
    >
      {children}
    </button>
  );
}

function CountPill({
  children,
  tone = 'slate',
  muted,
}: {
  children: ReactNode;
  tone?: 'slate' | 'amber';
  muted?: boolean;
}) {
  return (
    <span
      className={cx(
        'inline-flex h-4 min-w-4 items-center justify-center rounded-full px-1 text-[10px] font-semibold tabular-nums',
        muted
          ? 'bg-slate-100 text-slate-400'
          : tone === 'amber'
            ? 'bg-amber-100 text-amber-700'
            : 'bg-slate-200/80 text-slate-600',
      )}
    >
      {children}
    </span>
  );
}
