import type { RestoreMode, RestoreReport, TabSnapshot, WorkspaceTab } from '../core/models';
import { isRestorableUrl } from '../core/url';
import { LAZY_RESTORE_THRESHOLD } from '../shared/constants';
import { AppError } from '../shared/errors';

/** Every chrome.tabs / chrome.windows call lives here. */

function toSnapshot(tab: chrome.tabs.Tab): TabSnapshot | null {
  if (tab.id == null) return null;
  return {
    tabId: tab.id,
    windowId: tab.windowId,
    index: tab.index,
    url: tab.url ?? tab.pendingUrl ?? '',
    title: tab.title ?? '',
    pinned: tab.pinned === true,
    active: tab.active === true,
  };
}

export async function snapshotWindow(windowId: number): Promise<TabSnapshot[]> {
  const tabs = await chrome.tabs.query({ windowId });
  return tabs
    .map(toSnapshot)
    .filter((tab): tab is TabSnapshot => tab !== null)
    .sort((a, b) => a.index - b.index);
}

export async function snapshotAllWindows(): Promise<TabSnapshot[]> {
  const tabs = await chrome.tabs.query({});
  return tabs.map(toSnapshot).filter((tab): tab is TabSnapshot => tab !== null);
}

/**
 * Reopens saved tabs in order. The first tab of a new window is opened via
 * windows.create; the rest are created sequentially in the same window so
 * their positions are deterministic.
 */
export async function restoreWorkspaceTabs(
  tabs: WorkspaceTab[],
  mode: RestoreMode,
  targetWindowId: number,
  lazy: boolean,
): Promise<RestoreReport> {
  const report: RestoreReport = { created: 0, skipped: [] };
  const usable: WorkspaceTab[] = [];

  for (const tab of tabs) {
    if (isRestorableUrl(tab.url)) usable.push(tab);
    else report.skipped.push({ url: tab.url, reason: 'unsupported-scheme' });
  }
  if (usable.length === 0) {
    throw new AppError('UNSUPPORTED_URL', 'None of the tabs in this workspace can be reopened.');
  }

  const shouldDiscard = lazy && usable.length > LAZY_RESTORE_THRESHOLD;
  const discardIds: number[] = [];
  // The one restored tab that always stays loaded. In a new window that is
  // the active seed tab (opened via windows.create, never in discardIds); when
  // appending to the current window it is the first tab restored there.
  let seedCreatedTabId: number | null = null;

  if (mode === 'new-window') {
    let windowId: number | undefined;
    let startIndex = 0;

    // Walk forward until one URL is accepted as the seed tab.
    while (startIndex < usable.length && windowId == null) {
      const candidate = usable[startIndex]!;
      try {
        const win = await chrome.windows.create({ url: candidate.url, focused: true });
        if (win?.id != null) {
          windowId = win.id;
          report.windowId = win.id;
          report.created += 1;
        }
      } catch {
        report.skipped.push({ url: candidate.url, reason: 'error' });
        startIndex += 1;
      }
    }
    if (windowId == null) {
      throw new AppError('INTERNAL', 'Chrome refused to open a window for these tabs.');
    }

    const seed = usable[startIndex]!;
    const existing = await chrome.tabs.query({ windowId });
    const seedTab = existing.find((tab) => tab.active) ?? existing[0];
    if (seed.pinned && seedTab?.id != null) {
      await chrome.tabs.update(seedTab.id, { pinned: true }).catch(() => undefined);
    }

    let index = existing.length;
    for (const tab of usable.slice(startIndex + 1)) {
      try {
        const created = await chrome.tabs.create({
          windowId,
          url: tab.url,
          active: false,
          pinned: tab.pinned,
          index,
        });
        index += 1;
        report.created += 1;
        if (created.id != null) discardIds.push(created.id);
      } catch {
        report.skipped.push({ url: tab.url, reason: 'error' });
      }
    }
  } else {
    let existing: chrome.tabs.Tab[];
    try {
      existing = await chrome.tabs.query({ windowId: targetWindowId });
    } catch {
      throw new AppError('INTERNAL', 'That window is no longer open. Reopen TabPilot and try again.');
    }
    if (existing.length === 0) {
      throw new AppError('INTERNAL', 'That window is no longer open. Reopen TabPilot and try again.');
    }
    let index = existing.length;

    for (const tab of usable) {
      try {
        const created = await chrome.tabs.create({
          windowId: targetWindowId,
          url: tab.url,
          active: false,
          pinned: tab.pinned,
          index,
        });
        index += 1;
        report.created += 1;
        if (created.id != null) {
          discardIds.push(created.id);
          if (seedCreatedTabId === null) seedCreatedTabId = created.id;
        }
      } catch {
        report.skipped.push({ url: tab.url, reason: 'error' });
      }
    }
  }

  // Lazy restore: unload every restored background tab except the seed.
  // Chrome reloads them when the user actually visits them, so memory stays flat.
  if (shouldDiscard && discardIds.length > 0) {
    for (const tabId of discardIds) {
      if (tabId === seedCreatedTabId) continue;
      try {
        await chrome.tabs.discard(tabId);
      } catch {
        // Not fatal: the tab is simply left loaded.
      }
    }
  }

  return report;
}

/**
 * Closes tabs, but never empties a window. Returns per-tab failures instead
 * of aborting the batch.
 */
export async function closeTabsSafely(tabIds: number[]): Promise<{
  closed: number;
  failed: { tabId: number; reason: string }[];
}> {
  const unique = [...new Set(tabIds)];
  const failed: { tabId: number; reason: string }[] = [];
  let closed = 0;

  if (unique.length === 0) {
    throw new AppError('NOTHING_TO_DO', 'No tabs were selected.');
  }

  const all = await chrome.tabs.query({});
  const byId = new Map<number, chrome.tabs.Tab>();
  const remaining = new Map<number, number>();

  for (const tab of all) {
    if (tab.id == null) continue;
    byId.set(tab.id, tab);
    remaining.set(tab.windowId, (remaining.get(tab.windowId) ?? 0) + 1);
  }

  for (const tabId of unique) {
    const tab = byId.get(tabId);
    if (!tab) {
      failed.push({ tabId, reason: 'Tab is already closed' });
      continue;
    }
    const left = remaining.get(tab.windowId) ?? 0;
    if (left <= 1) {
      failed.push({ tabId, reason: 'Skipped: it is the last tab in its window' });
      continue;
    }
    remaining.set(tab.windowId, left - 1);
    try {
      await chrome.tabs.remove(tabId);
      closed += 1;
    } catch (error) {
      failed.push({
        tabId,
        reason: error instanceof Error ? error.message : 'Could not close tab',
      });
    }
  }

  return { closed, failed };
}
