import { useCallback, useMemo, useState } from 'react';
import type { CloseResult, DuplicateGroup } from '../../core/models';
import { hostOf, pathOf } from '../../core/url';
import { send } from '../../platform/messaging';
import type { BannerKind } from '../components/Banner';
import { Button } from '../components/Button';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { EmptyState } from '../components/EmptyState';
import { Spinner } from '../components/Spinner';
import { IconCopy, IconRefresh } from '../components/icons';
import type { DuplicatesState } from '../hooks/useDuplicates';
import { plural } from '../lib/format';

interface DuplicatesViewProps {
  state: DuplicatesState;
  onStatus: (kind: BannerKind, text: string) => void;
}

interface PendingClose {
  tabIds: number[];
  title: string;
  body: string;
}

export function DuplicatesView({ state, onStatus }: DuplicatesViewProps) {
  const { data, loading, error, rescan } = state;
  // Tabs re-scan automatically whenever any tab changes. Choices are stored as
  // explicit overrides per tab id, so a background rescan never wipes out what
  // the user just checked or unchecked.
  const [overrides, setOverrides] = useState<Map<number, boolean>>(() => new Map());
  const [busy, setBusy] = useState(false);
  const [pending, setPending] = useState<PendingClose | null>(null);

  const removableIds = useMemo(
    () => new Set(data?.groups.flatMap((group) => group.removableTabIds) ?? []),
    [data],
  );

  // Default = exactly what the engine thinks is safe to remove (never the
  // survivor, never pinned tabs unless the setting allows it).
  const isChecked = useCallback(
    (tabId: number) => overrides.get(tabId) ?? removableIds.has(tabId),
    [overrides, removableIds],
  );

  const toggle = (tabId: number) => {
    setOverrides((previous) => {
      const next = new Map(previous);
      next.set(tabId, !(previous.get(tabId) ?? removableIds.has(tabId)));
      return next;
    });
  };

  const selectedIds = useMemo(() => {
    if (!data) return [];
    const ids: number[] = [];
    for (const group of data.groups) {
      for (const tab of group.tabs) {
        if (tab.tabId === group.survivorTabId) continue;
        if (overrides.get(tab.tabId) ?? removableIds.has(tab.tabId)) ids.push(tab.tabId);
      }
    }
    return ids.sort((a, b) => a - b);
  }, [data, overrides, removableIds]);

  const closeTabs = async (tabIds: number[]) => {
    setPending(null);
    if (tabIds.length === 0) return;
    setBusy(true);
    const result = await send<CloseResult>({ type: 'duplicates/close', tabIds });
    setBusy(false);
    if (!result.ok) {
      onStatus('err', result.error.message);
      await rescan();
      return;
    }
    const { closed, failed } = result.data;
    if (failed.length > 0) {
      onStatus(
        'info',
        `Closed ${plural(closed, 'tab')}. ${failed.length} skipped: ${failed[0]!.reason}.`,
      );
    } else {
      onStatus('ok', `Closed ${plural(closed, 'duplicate tab')}.`);
    }
    await rescan();
  };

  if (!data) {
    if (error) {
      return (
        <EmptyState
          icon={<IconCopy className="size-5" />}
          title="Could not scan tabs"
          description={error}
          action={
            <Button size="sm" onClick={() => void rescan()}>
              Try again
            </Button>
          }
        />
      );
    }
    return (
      <div className="flex items-center justify-center gap-2 py-12 text-[12px] text-slate-400">
        <Spinner className="size-4" /> Scanning open tabs…
      </div>
    );
  }

  if (data.groups.length === 0) {
    return (
      <EmptyState
        icon={<IconCopy className="size-5" />}
        title="No duplicate tabs"
        description={`Scanned ${plural(data.tabCount, 'tab')} across all windows. Sites with tracking parameters are matched by their clean URL.`}
        action={
          <Button size="sm" onClick={() => void rescan()} disabled={loading}>
            {loading ? <Spinner className="size-3" /> : <IconRefresh className="size-3.5" />}
            Scan again
          </Button>
        }
      />
    );
  }

  return (
    <div className="space-y-2.5">
      <div className="flex items-center justify-between gap-2 px-0.5">
        <p className="text-[12px] text-slate-500">
          <span className="font-semibold text-slate-700">
            {plural(data.removableCount, 'redundant tab')}
          </span>{' '}
          in {plural(data.groups.length, 'group')} · {plural(data.tabCount, 'tab')} scanned
        </p>
        <Button size="sm" variant="ghost" onClick={() => void rescan()} disabled={loading || busy}>
          {loading ? <Spinner className="size-3" /> : <IconRefresh className="size-3.5" />}
          Rescan
        </Button>
      </div>

      {data.groups.map((group) => (
        <GroupCard
          key={group.key}
          group={group}
          isChecked={isChecked}
          busy={busy}
          onToggle={toggle}
          onClose={() =>
            setPending({
              tabIds: group.removableTabIds,
              title: `Close ${plural(group.removableTabIds.length, 'duplicate tab')}?`,
              body: `These tabs open the same page as the tab marked “Keep” in ${hostOf(group.displayUrl)}. Closing them cannot be undone, but it won’t affect the kept tab.`,
            })
          }
        />
      ))}

      <div className="sticky bottom-0 -mx-3 mt-1 flex items-center justify-between gap-2 border-t border-slate-200 bg-slate-50/95 px-3 py-2 backdrop-blur">
        <p className="text-[12px] text-slate-600">
          {selectedIds.length === 0
            ? 'Nothing selected'
            : `${selectedIds.length} of ${data.removableCount} selected`}
        </p>
        <Button
          size="sm"
          variant="danger"
          disabled={busy || selectedIds.length === 0}
          onClick={() =>
            setPending({
              tabIds: selectedIds,
              title: `Close ${plural(selectedIds.length, 'selected tab')}?`,
              body: 'The checked tabs will be removed from their windows. The unchecked tabs — including the one marked “Keep” in each group — stay open. This cannot be undone.',
            })
          }
        >
          {busy && <Spinner className="size-3" />}
          Close selected ({selectedIds.length})
        </Button>
      </div>

      {pending && (
        <ConfirmDialog
          title={pending.title}
          body={pending.body}
          confirmLabel={`Close ${plural(pending.tabIds.length, 'tab')}`}
          busy={busy}
          onConfirm={() => void closeTabs(pending.tabIds)}
          onCancel={() => setPending(null)}
        />
      )}
    </div>
  );
}

interface GroupCardProps {
  group: DuplicateGroup;
  isChecked: (tabId: number) => boolean;
  busy: boolean;
  onToggle: (tabId: number) => void;
  onClose: () => void;
}

function GroupCard({ group, isChecked, busy, onToggle, onClose }: GroupCardProps) {
  const path = pathOf(group.displayUrl);
  return (
    <article className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
      <div className="flex items-center gap-2 border-b border-slate-100 px-3 py-2">
        <div className="min-w-0 flex-1">
          <p className="truncate text-[12.5px] font-semibold text-slate-800" title={group.displayUrl}>
            {hostOf(group.displayUrl)}
          </p>
          {path && <p className="truncate text-[11px] text-slate-400">{path}</p>}
        </div>
        <Button size="sm" variant="secondary" disabled={busy} onClick={onClose}>
          Close {group.removableTabIds.length}
        </Button>
      </div>

      <ul className="divide-y divide-slate-50">
        {group.tabs.map((tab) => {
          const survivor = tab.tabId === group.survivorTabId;
          const checked = survivor || isChecked(tab.tabId);
          return (
            <li key={tab.tabId} className="flex items-start gap-2 px-3 py-1.5">
              <input
                type="checkbox"
                className="mt-0.5 size-3.5 shrink-0 accent-indigo-600 disabled:opacity-50"
                checked={checked}
                disabled={survivor || busy}
                onChange={() => onToggle(tab.tabId)}
                aria-label={
                  survivor ? `Keep ${tab.title || tab.url}` : `Close duplicate ${tab.title || tab.url}`
                }
              />
              <div className="min-w-0 flex-1">
                <p className="truncate text-[12.5px] text-slate-700" title={tab.url}>
                  {tab.title || tab.url}
                </p>
                <p className="truncate text-[11px] text-slate-400">
                  {hostOf(tab.url)}
                  {pathOf(tab.url)}
                </p>
              </div>
              {survivor && (
                <span className="mt-0.5 shrink-0 rounded-full bg-emerald-50 px-1.5 py-0.5 text-[10px] font-semibold tracking-wide text-emerald-700">
                  Keep
                </span>
              )}
              {tab.pinned && !survivor && (
                <span className="mt-0.5 shrink-0 rounded-full bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-700">
                  Pinned
                </span>
              )}
            </li>
          );
        })}
      </ul>
    </article>
  );
}
