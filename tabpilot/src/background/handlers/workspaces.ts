import type { RestoreMode, RestoreReport, SaveResult, WorkspaceSummary } from '../../core/models';
import { createWorkspace, toSummary, toWorkspaceTabs } from '../../core/workspace';
import { AppError } from '../../shared/errors';
import {
  deleteWorkspace,
  getWorkspace,
  renameWorkspace,
  saveWorkspace,
} from '../../platform/storage';
import { restoreWorkspaceTabs, snapshotWindow } from '../../platform/tabs';
import { withLock } from '../lock';

export async function handleSave(name: string, windowId: number): Promise<SaveResult> {
  const snapshots = await snapshotWindow(windowId);
  const { tabs, skipped } = toWorkspaceTabs(
    snapshots.map((tab) => ({ url: tab.url, title: tab.title, pinned: tab.pinned })),
  );

  if (tabs.length === 0) {
    throw new AppError(
      'EMPTY_WINDOW',
      'Nothing to save — Chrome pages and other restricted tabs cannot be restored.',
    );
  }

  const workspace = createWorkspace(name, tabs);
  await withLock(() => saveWorkspace(workspace));

  return { summary: toSummary(workspace), skipped };
}

export async function handleRestore(
  id: string,
  mode: RestoreMode,
  lazy: boolean,
  windowId: number,
): Promise<RestoreReport> {
  const workspace = await getWorkspace(id);
  if (!workspace) {
    throw new AppError('WORKSPACE_NOT_FOUND', 'That workspace no longer exists.');
  }
  return restoreWorkspaceTabs(workspace.tabs, mode, windowId, lazy);
}

export async function handleRename(id: string, name: string): Promise<WorkspaceSummary> {
  const workspace = await withLock(() => renameWorkspace(id, name));
  return toSummary(workspace);
}

export async function handleDelete(id: string): Promise<{ id: string }> {
  await withLock(() => deleteWorkspace(id));
  return { id };
}
