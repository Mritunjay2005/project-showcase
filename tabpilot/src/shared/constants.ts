import type { Settings } from '../core/models';

/** Upper bound on stored workspaces. Keeps the index small and the UI fast. */
export const MAX_WORKSPACES = 50;
export const MAX_TABS_PER_WORKSPACE = 500;
export const MAX_URL_LENGTH = 2048;
export const MAX_NAME_LENGTH = 60;
export const MAX_TITLE_LENGTH = 200;

/** chrome.storage.local quota is 10 MB; we stop well before it. */
export const STORAGE_HARD_LIMIT_BYTES = 8 * 1024 * 1024;
export const STORAGE_SOFT_LIMIT_BYTES = 4 * 1024 * 1024;

export const DEFAULT_SETTINGS: Settings = {
  badgeEnabled: true,
  lazyRestore: true,
  ignorePinnedInDedupe: true,
};

/** Restored tabs above this count are discarded immediately to save memory. */
export const LAZY_RESTORE_THRESHOLD = 6;

export const STORAGE_KEYS = {
  meta: 'meta',
  index: 'ws:index',
  bodyPrefix: 'ws:',
} as const;

export const EXPORT_FORMAT = 'tabpilot.workspaces';
