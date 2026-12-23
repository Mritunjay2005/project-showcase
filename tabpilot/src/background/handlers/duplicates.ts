import { groupDuplicates, totalRemovable } from '../../core/duplicates';
import type { CloseResult, ScanResult } from '../../core/models';
import { getMeta } from '../../platform/storage';
import { closeTabsSafely, snapshotAllWindows } from '../../platform/tabs';

export async function handleScan(): Promise<ScanResult> {
  const { settings } = await getMeta();
  const snapshots = await snapshotAllWindows();

  const groups = groupDuplicates(snapshots, {
    ignorePinned: settings.ignorePinnedInDedupe,
    stripTracking: true,
  });

  return {
    groups,
    removableCount: totalRemovable(groups),
    tabCount: snapshots.length,
  };
}

export async function handleClose(tabIds: number[]): Promise<CloseResult> {
  return closeTabsSafely(tabIds);
}
