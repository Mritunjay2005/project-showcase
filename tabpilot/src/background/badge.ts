import { groupDuplicates, totalRemovable } from '../core/duplicates';
import { getMeta } from '../platform/storage';
import { snapshotAllWindows } from '../platform/tabs';

/**
 * The badge shows how many redundant tabs are closeable right now.
 * Always recomputed from live tabs, never from a cached counter, so a
 * service worker restart can't leave it stale.
 */

let running = false;
let dirty = false;

export function refreshBadge(): void {
  void run();
}

async function run(): Promise<void> {
  if (running) {
    dirty = true;
    return;
  }
  running = true;
  try {
    do {
      dirty = false;
      await compute();
    } while (dirty);
  } catch {
    // A failed badge update must never break the caller.
  } finally {
    running = false;
  }
}

async function compute(): Promise<void> {
  const { settings } = await getMeta();

  if (!settings.badgeEnabled) {
    await chrome.action.setBadgeText({ text: '' });
    return;
  }

  const snapshots = await snapshotAllWindows();
  const groups = groupDuplicates(snapshots, {
    ignorePinned: settings.ignorePinnedInDedupe,
    stripTracking: true,
  });
  const count = totalRemovable(groups);

  await chrome.action.setBadgeText({
    text: count > 0 ? (count > 99 ? '99+' : String(count)) : '',
  });
  if (count > 0) {
    await chrome.action.setBadgeBackgroundColor({ color: '#f59e0b' });
  }
}
