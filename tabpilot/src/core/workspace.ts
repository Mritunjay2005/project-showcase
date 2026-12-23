import { MAX_NAME_LENGTH, MAX_TITLE_LENGTH, MAX_TABS_PER_WORKSPACE } from '../shared/constants';
import { AppError } from '../shared/errors';
import {
  SCHEMA_VERSION,
  type Workspace,
  type WorkspaceSummary,
  type WorkspaceTab,
} from './models';
import { isRestorableUrl } from './url';

/** Truncates by code points so emoji and surrogate pairs stay intact. */
export function truncate(value: string, max: number): string {
  const chars = Array.from(value);
  if (chars.length <= max) return value;
  return `${chars.slice(0, max - 1).join('')}…`;
}

/** Trims, collapses whitespace, strips control characters and caps the length. */
export function sanitizeName(raw: string): string {
  const cleaned = raw
    // eslint-disable-next-line no-control-regex -- deliberately strips control characters
    .replace(/[\u0000-\u001f\u007f]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  return truncate(cleaned, MAX_NAME_LENGTH);
}

export function createWorkspace(name: string, tabs: WorkspaceTab[], now = Date.now()): Workspace {
  const cleanName = sanitizeName(name);
  if (!cleanName) {
    throw new AppError('INVALID_PAYLOAD', 'Give the workspace a name.');
  }
  if (tabs.length === 0) {
    throw new AppError('EMPTY_WINDOW', 'There are no saveable tabs in this window.');
  }
  if (tabs.length > MAX_TABS_PER_WORKSPACE) {
    throw new AppError('TAB_LIMIT', `A workspace can hold at most ${MAX_TABS_PER_WORKSPACE} tabs.`);
  }

  return {
    id: crypto.randomUUID(),
    name: cleanName,
    createdAt: now,
    updatedAt: now,
    tabCount: tabs.length,
    tabs,
    schemaVersion: SCHEMA_VERSION,
  };
}

export function toSummary(workspace: Workspace): WorkspaceSummary {
  return {
    id: workspace.id,
    name: workspace.name,
    createdAt: workspace.createdAt,
    updatedAt: workspace.updatedAt,
    tabCount: workspace.tabCount,
  };
}

export function isWorkspaceTab(value: unknown): value is WorkspaceTab {
  if (typeof value !== 'object' || value === null) return false;
  const tab = value as Record<string, unknown>;
  return typeof tab.url === 'string' && typeof tab.title === 'string' && typeof tab.pinned === 'boolean';
}

const WORKSPACE_ID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Workspace ids double as storage key suffixes (`ws:<id>`), and `ws:index` is
 * a reserved key. Only canonical UUIDs are accepted so an imported or
 * corrupted id can never address (and overwrite) another storage entry.
 */
export function isWorkspaceId(value: unknown): value is string {
  return typeof value === 'string' && WORKSPACE_ID_PATTERN.test(value);
}

export function isWorkspaceSummary(value: unknown): value is WorkspaceSummary {
  if (typeof value !== 'object' || value === null) return false;
  const summary = value as Record<string, unknown>;
  return (
    isWorkspaceId(summary.id) &&
    typeof summary.name === 'string' &&
    typeof summary.createdAt === 'number' &&
    Number.isFinite(summary.createdAt) &&
    typeof summary.updatedAt === 'number' &&
    Number.isFinite(summary.updatedAt) &&
    typeof summary.tabCount === 'number' &&
    Number.isInteger(summary.tabCount) &&
    summary.tabCount >= 0
  );
}

export function isWorkspace(value: unknown): value is Workspace {
  if (!isWorkspaceSummary(value)) return false;
  const workspace = value as unknown as Record<string, unknown>;
  return Array.isArray(workspace.tabs) && workspace.tabs.every(isWorkspaceTab);
}

export function byUpdatedDesc(a: WorkspaceSummary, b: WorkspaceSummary): number {
  return b.updatedAt - a.updatedAt;
}

/** Turns live tabs into storable tabs, dropping anything we cannot reopen. */
export function toWorkspaceTabs(tabs: {
  url: string;
  title: string;
  pinned: boolean;
}[]): { tabs: WorkspaceTab[]; skipped: number } {
  const kept: WorkspaceTab[] = [];
  let skipped = 0;

  for (const tab of tabs) {
    if (!isRestorableUrl(tab.url)) {
      skipped += 1;
      continue;
    }
    if (kept.length >= MAX_TABS_PER_WORKSPACE) {
      skipped += 1;
      continue;
    }
    kept.push({
      url: tab.url,
      title: truncate(tab.title || tab.url, MAX_TITLE_LENGTH),
      pinned: tab.pinned,
    });
  }

  return { tabs: kept, skipped };
}
