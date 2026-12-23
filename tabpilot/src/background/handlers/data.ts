import { EXPORT_FORMAT, MAX_TABS_PER_WORKSPACE, MAX_WORKSPACES } from '../../shared/constants';
import { AppError } from '../../shared/errors';
import {
  SCHEMA_VERSION,
  type ExportPayload,
  type Stats,
  type Workspace,
  type WorkspaceTab,
} from '../../core/models';
import { isRestorableUrl } from '../../core/url';
import { isWorkspaceId, sanitizeName, truncate, byUpdatedDesc } from '../../core/workspace';
import {
  bytesInUse,
  clearAllWorkspaces,
  getAllWorkspaces,
  replaceAllWorkspaces,
} from '../../platform/storage';
import { withLock } from '../lock';

const MAX_IMPORT_BYTES = 5 * 1024 * 1024;

export async function handleStats(): Promise<Stats> {
  const workspaces = await getAllWorkspaces();
  const bytes = await bytesInUse();
  return {
    bytes,
    workspaceCount: workspaces.length,
    tabCount: workspaces.reduce((sum, workspace) => sum + workspace.tabs.length, 0),
  };
}

export async function handleExport(): Promise<ExportPayload> {
  const workspaces = await getAllWorkspaces();
  const payload = {
    format: EXPORT_FORMAT,
    version: SCHEMA_VERSION,
    exportedAt: new Date().toISOString(),
    workspaces,
  };
  const stamp = new Date().toISOString().slice(0, 10);
  return {
    json: JSON.stringify(payload, null, 2),
    filename: `tabpilot-workspaces-${stamp}.json`,
  };
}

function normalizeImportedTab(raw: unknown): WorkspaceTab | null {
  if (typeof raw !== 'object' || raw === null) return null;
  const value = raw as Record<string, unknown>;
  if (typeof value.url !== 'string' || !isRestorableUrl(value.url)) return null;
  return {
    url: value.url,
    title: truncate(typeof value.title === 'string' ? value.title : value.url, 200),
    pinned: value.pinned === true,
  };
}

function safeTimestamp(value: unknown, fallback: number): number {
  // JSON can carry 1e999 (Infinity) and negative numbers; both would break
  // sorting and date formatting downstream.
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : fallback;
}

function normalizeImportedWorkspace(raw: unknown, index: number): Workspace | null {
  if (typeof raw !== 'object' || raw === null) return null;
  const value = raw as Record<string, unknown>;
  if (!Array.isArray(value.tabs)) return null;

  const tabs = value.tabs
    .map(normalizeImportedTab)
    .filter((tab): tab is WorkspaceTab => tab !== null)
    .slice(0, MAX_TABS_PER_WORKSPACE);
  if (tabs.length === 0) return null;

  const now = Date.now();
  const name =
    sanitizeName(typeof value.name === 'string' ? value.name : '') ||
    `Imported workspace ${index + 1}`;

  return {
    // Ids from a file are untrusted key material: only canonical UUIDs are
    // kept, anything else (including the reserved "index") is regenerated.
    id: isWorkspaceId(value.id) ? value.id.toLowerCase() : crypto.randomUUID(),
    name,
    createdAt: safeTimestamp(value.createdAt, now),
    updatedAt: safeTimestamp(value.updatedAt, now),
    tabCount: tabs.length,
    tabs,
    schemaVersion: SCHEMA_VERSION,
  };
}

export async function handleImport(json: string): Promise<{ imported: number }> {
  // Measure real bytes (UTF-8), not UTF-16 code units.
  if (new TextEncoder().encode(json).length > MAX_IMPORT_BYTES) {
    throw new AppError('IMPORT_FAILED', 'That file is too large to import (5 MB limit).');
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(json);
  } catch {
    throw new AppError('IMPORT_FAILED', 'That file is not valid JSON.');
  }

  const rawList = Array.isArray(parsed)
    ? parsed
    : typeof parsed === 'object' && parsed !== null && Array.isArray((parsed as { workspaces?: unknown }).workspaces)
      ? ((parsed as { workspaces: unknown[] }).workspaces)
      : null;

  if (!rawList) {
    throw new AppError('IMPORT_FAILED', 'That file does not contain TabPilot workspaces.');
  }

  const seen = new Set<string>();
  const workspaces: Workspace[] = [];

  for (const [index, raw] of rawList.entries()) {
    if (workspaces.length >= MAX_WORKSPACES) break;
    const workspace = normalizeImportedWorkspace(raw, index);
    if (!workspace) continue;
    // Keep ids unique even if the file repeats one.
    if (seen.has(workspace.id)) workspace.id = crypto.randomUUID();
    seen.add(workspace.id);
    workspaces.push(workspace);
  }

  if (workspaces.length === 0) {
    throw new AppError('IMPORT_FAILED', 'No valid workspaces were found in that file.');
  }

  workspaces.sort(byUpdatedDesc);
  await withLock(() => replaceAllWorkspaces(workspaces));
  return { imported: workspaces.length };
}

export async function handleClear(): Promise<{ cleared: true }> {
  await withLock(() => clearAllWorkspaces());
  return { cleared: true };
}
