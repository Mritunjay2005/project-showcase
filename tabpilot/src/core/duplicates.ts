import type { DuplicateGroup, TabSnapshot } from './models';
import { dedupeKey } from './url';

export interface DedupeOptions {
  ignorePinned: boolean;
  stripTracking: boolean;
}

/**
 * Picks the tab the user most likely wants to keep.
 *
 * Order of preference:
 *   1. the active tab;
 *   2. when pinned tabs are protected, the first pinned tab;
 *   3. the left-most tab.
 *
 * Pinned preference is skipped when the user has opted into closing pinned
 * duplicates, otherwise a pinned tab could never be closed in a mixed group.
 */
function pickSurvivor(tabs: TabSnapshot[], protectPinned: boolean): TabSnapshot {
  const active = tabs.find((tab) => tab.active);
  if (active) return active;

  const ordered = [...tabs].sort((a, b) => a.index - b.index);
  if (protectPinned) {
    const pinned = ordered.find((tab) => tab.pinned);
    if (pinned) return pinned;
  }
  return ordered[0]!;
}

/**
 * Groups live tabs by normalized URL and works out which ones are redundant.
 * Pure function: no chrome.* access, fully unit-testable.
 */
export function groupDuplicates(tabs: TabSnapshot[], options: DedupeOptions): DuplicateGroup[] {
  const buckets = new Map<string, TabSnapshot[]>();

  for (const tab of tabs) {
    const key = dedupeKey(tab.url, { stripTracking: options.stripTracking });
    if (!key) continue;
    const bucket = buckets.get(key);
    if (bucket) bucket.push(tab);
    else buckets.set(key, [tab]);
  }

  const groups: DuplicateGroup[] = [];

  for (const [key, bucket] of buckets) {
    if (bucket.length < 2) continue;

    const survivor = pickSurvivor(bucket, options.ignorePinned);
    const removable = bucket
      .filter((tab) => tab.tabId !== survivor.tabId && !(options.ignorePinned && tab.pinned))
      .sort((a, b) => a.index - b.index);
    if (removable.length === 0) continue;

    groups.push({
      key,
      displayUrl: bucket[0]!.url,
      tabs: [...bucket].sort((a, b) => a.index - b.index),
      survivorTabId: survivor.tabId,
      removableTabIds: removable.map((tab) => tab.tabId),
    });
  }

  return groups.sort((a, b) => b.removableTabIds.length - a.removableTabIds.length);
}

export function totalRemovable(groups: DuplicateGroup[]): number {
  return groups.reduce((sum, group) => sum + group.removableTabIds.length, 0);
}
