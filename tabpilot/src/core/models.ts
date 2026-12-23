export type SchemaVersion = 1;

export const SCHEMA_VERSION: SchemaVersion = 1;

/** A single saved tab. Only the fields we can restore faithfully. */
export interface WorkspaceTab {
  url: string;
  title: string;
  pinned: boolean;
}

/** Lightweight record kept in the index so lists never load tab bodies. */
export interface WorkspaceSummary {
  id: string;
  name: string;
  createdAt: number;
  updatedAt: number;
  tabCount: number;
}

export interface Workspace extends WorkspaceSummary {
  tabs: WorkspaceTab[];
  schemaVersion: SchemaVersion;
}

export interface Settings {
  badgeEnabled: boolean;
  lazyRestore: boolean;
  ignorePinnedInDedupe: boolean;
}

export interface Meta {
  schemaVersion: SchemaVersion;
  installedAt: number;
  settings: Settings;
}

/** Transient view of a live tab. Never persisted. */
export interface TabSnapshot {
  tabId: number;
  windowId: number;
  index: number;
  url: string;
  title: string;
  pinned: boolean;
  active: boolean;
}

export interface DuplicateGroup {
  /** Normalized URL used for grouping. */
  key: string;
  /** Raw URL of the first tab in the group, for display. */
  displayUrl: string;
  tabs: TabSnapshot[];
  survivorTabId: number;
  removableTabIds: number[];
}

export type RestoreMode = 'new-window' | 'current-window';

export interface SkippedTab {
  url: string;
  reason: 'unsupported-scheme' | 'blocked' | 'error';
}

export interface RestoreReport {
  created: number;
  skipped: SkippedTab[];
  windowId?: number;
}

export interface SaveResult {
  summary: WorkspaceSummary;
  /** Tabs that could not be saved (chrome:// pages and friends). */
  skipped: number;
}

export interface CloseResult {
  closed: number;
  failed: { tabId: number; reason: string }[];
}

export interface ScanResult {
  groups: DuplicateGroup[];
  removableCount: number;
  tabCount: number;
}

export interface Stats {
  bytes: number;
  workspaceCount: number;
  tabCount: number;
}

export interface ExportPayload {
  json: string;
  filename: string;
}
