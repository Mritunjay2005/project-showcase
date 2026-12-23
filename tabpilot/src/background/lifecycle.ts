import { getMeta, repairIndex } from '../platform/storage';
import { withLock } from './lock';

/** Runs on install/update: seeds meta and reconciles a possibly drifted index. */
export async function onInstalled(reason: string): Promise<void> {
  await getMeta();
  await withLock(() => repairIndex());
  if (reason === 'install') {
    await chrome.action.setBadgeText({ text: '' });
  }
}

export async function onStartup(): Promise<void> {
  await getMeta();
  // Serialized with saves/imports so a repair can never clobber a fresh write.
  await withLock(() => repairIndex());
}
