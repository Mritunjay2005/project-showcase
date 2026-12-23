import { useState, type FormEvent } from 'react';
import type { RestoreMode, WorkspaceSummary, WorkspaceTab } from '../../core/models';
import { cx } from '../lib/cx';
import { plural, relativeTime } from '../lib/format';
import { Button, IconButton } from '../components/Button';
import { Spinner } from '../components/Spinner';
import {
  IconAddWindow,
  IconChevronDown,
  IconChevronRight,
  IconPencil,
  IconRestore,
  IconTrash,
} from '../components/icons';

interface WorkspaceCardProps {
  summary: WorkspaceSummary;
  expanded: boolean;
  tabs: WorkspaceTab[] | null;
  busy: boolean;
  onToggle: () => void;
  onRestore: (mode: RestoreMode) => void;
  onRename: (name: string) => Promise<boolean>;
  onDelete: () => void;
}

export function WorkspaceCard({
  summary,
  expanded,
  tabs,
  busy,
  onToggle,
  onRestore,
  onRename,
  onDelete,
}: WorkspaceCardProps) {
  const [renaming, setRenaming] = useState(false);
  const [draft, setDraft] = useState(summary.name);

  const startRename = () => {
    setDraft(summary.name);
    setRenaming(true);
  };

  const submitRename = async (event: FormEvent) => {
    event.preventDefault();
    const next = draft.trim();
    if (!next || busy) return;
    const ok = await onRename(next);
    if (ok) setRenaming(false);
  };

  return (
    <article className="rounded-xl border border-slate-200 bg-white shadow-sm transition-shadow hover:shadow">
      <div className="flex items-start gap-2 p-2.5">
        <button
          type="button"
          onClick={onToggle}
          aria-expanded={expanded}
          aria-label={expanded ? `Hide tabs in ${summary.name}` : `Show tabs in ${summary.name}`}
          className="mt-0.5 inline-flex size-7 shrink-0 items-center justify-center rounded-lg text-slate-400 transition-colors hover:bg-slate-100 hover:text-slate-700"
        >
          {expanded ? <IconChevronDown className="size-4" /> : <IconChevronRight className="size-4" />}
        </button>

        <div className="min-w-0 flex-1 pt-0.5">
          {renaming ? (
            <form onSubmit={submitRename} className="flex items-center gap-1.5">
              <input
                autoFocus
                value={draft}
                onChange={(event) => setDraft(event.target.value)}
                maxLength={60}
                aria-label="Workspace name"
                className="h-7 min-w-0 flex-1 rounded-lg border border-indigo-300 px-2 text-[13px] outline-none ring-2 ring-indigo-100"
              />
              <Button type="submit" size="sm" variant="primary" disabled={busy || !draft.trim()}>
                Save
              </Button>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => setRenaming(false)}
                disabled={busy}
              >
                Cancel
              </Button>
            </form>
          ) : (
            <>
              <h3 className="truncate text-[13.5px] font-semibold text-slate-900" title={summary.name}>
                {summary.name}
              </h3>
              <p className="mt-0.5 text-[11.5px] text-slate-500">
                {plural(summary.tabCount, 'tab')} · saved {relativeTime(summary.updatedAt)}
              </p>
            </>
          )}
        </div>

        {!renaming && (
          <div className="flex shrink-0 items-center gap-0.5">
            <Button
              size="sm"
              variant="primary"
              disabled={busy}
              onClick={() => onRestore('new-window')}
              title="Open in a new window"
            >
              {busy ? <Spinner className="size-3" /> : <IconRestore className="size-3.5" />}
              Restore
            </Button>
            <IconButton
              label="Add tabs to current window"
              disabled={busy}
              onClick={() => onRestore('current-window')}
            >
              <IconAddWindow className="size-4" />
            </IconButton>
            <IconButton label="Rename workspace" disabled={busy} onClick={startRename}>
              <IconPencil className="size-4" />
            </IconButton>
            <IconButton label="Delete workspace" danger disabled={busy} onClick={onDelete}>
              <IconTrash className="size-4" />
            </IconButton>
          </div>
        )}
      </div>

      {expanded && (
        <div className="border-t border-slate-100 bg-slate-50/60 px-3 py-2">
          {tabs === null ? (
            <p className="flex items-center gap-2 text-[11.5px] text-slate-400">
              <Spinner className="size-3" /> Loading tabs…
            </p>
          ) : tabs.length === 0 ? (
            <p className="text-[11.5px] text-slate-400">This workspace has no tabs.</p>
          ) : (
            <ul className="space-y-1">
              {tabs.slice(0, 40).map((tab, index) => (
                <li key={`${tab.url}-${index}`} className="flex items-center gap-1.5">
                  <span
                    className={cx(
                      'size-1.5 shrink-0 rounded-full',
                      tab.pinned ? 'bg-amber-400' : 'bg-slate-300',
                    )}
                  />
                  <span className="truncate text-[12px] text-slate-600" title={tab.url}>
                    {tab.title || tab.url}
                  </span>
                </li>
              ))}
              {tabs.length > 40 && (
                <li className="pl-3 text-[11px] text-slate-400">and {tabs.length - 40} more</li>
              )}
            </ul>
          )}
        </div>
      )}
    </article>
  );
}
