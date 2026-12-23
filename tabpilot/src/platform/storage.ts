import {
  DEFAULT_SETTINGS,
  MAX_TABS_PER_WORKSPACE,
  MAX_WORKSPACES,
  STORAGE_HARD_LIMIT_BYTES,
  STORAGE_KEYS,
} from '../shared/constants';
import { AppError } from '../shared/errors';
import { SCHEMA_VERSION, type Meta, type Settings, type Workspace, type WorkspaceSummary } from '../core/models';
import {
  byUpdatedDesc,
  isWorkspace,
  isWorkspaceId,
  isWorkspaceSummary,
  sanitizeName,
  toSummary,
} from '../core/workspace';

/**
 * All chrome.storage.local access lives here.
 *
 * Layout:
 *   meta        -> Meta
 *   ws:index    -> WorkspaceSummary[]
 *   ws:<uuid>   -> Workspace
 *
 * Workspaces are keyed individually so saving one never rewrites the rest,
 * and the body + index entry are always written in a single atomic set().
 */

const local = () => chrome.storage.local;
const bodyKey = (id: string) => `${STORAGE_KEYS.bodyPrefix}${id}`;

function createDefaultMeta(): Meta {
  return {
    schemaVersion: SCHEMA_VERSION,
    installedAt: Date.now(),
    settings: { ...DEFAULT_SETTINGS },
  };
}

function normalizeSettings(raw: unknown): Settings {
  const value = (typeof raw === 'object' && raw !== null ? raw : {}) as Record<string, unknown>;
  return {
    badgeEnabled:
      typeof value.badgeEnabled === 'boolean' ? value.badgeEnabled : DEFAULT_SETTINGS.badgeEnabled,
    lazyRestore:
      typeof value.lazyRestore === 'boolean' ? value.lazyRestore : DEFAULT_SETTINGS.lazyRestore,
    ignorePinnedInDedupe:
      typeof value.ignorePinnedInDedupe === 'boolean'
        ? value.ignorePinnedInDedupe
        : DEFAULT_SETTINGS.ignorePinnedInDedupe,
  };
}

function normalizeMeta(raw: unknown): Meta | null {
  if (typeof raw !== 'object' || raw === null) return null;
  const value = raw as Record<string, unknown>;
  if (value.schemaVersion !== SCHEMA_VERSION) return null;
  return {
    schemaVersion: SCHEMA_VERSION,
    installedAt: typeof value.installedAt === 'number' ? value.installedAt : Date.now(),
    settings: normalizeSettings(value.settings),
  };
}

export async function getMeta(): Promise<Meta> {
  const stored = (await local().get(STORAGE_KEYS.meta))[STORAGE_KEYS.meta];
  const meta = normalizeMeta(stored);
  if (meta) return meta;
  const fresh = createDefaultMeta();
  await local().set({ [STORAGE_KEYS.meta]: fresh });
  return fresh;
}

export async function updateSettings(patch: Partial<Settings>): Promise<Meta> {
  const meta = await getMeta();
  const next: Meta = {
    ...meta,
    settings: normalizeSettings({ ...meta.settings, ...patch }),
  };
  await local().set({ [STORAGE_KEYS.meta]: next });
  return next;
}

export async function listSummaries(): Promise<WorkspaceSummary[]> {
  const stored = (await local().get(STORAGE_KEYS.index))[STORAGE_KEYS.index];
  if (!Array.isArray(stored)) return [];
  return stored.filter(isWorkspaceSummary).sort(byUpdatedDesc);
}

export async function getWorkspace(id: string): Promise<Workspace | null> {
  // Reject anything that is not a UUID: `ws:<id>` would otherwise be able to
  // address the reserved index key or arbitrary storage entries.
  if (!isWorkspaceId(id)) return null;
  const stored = (await local().get(bodyKey(id)))[bodyKey(id)];
  return isWorkspace(stored) ? stored : null;
}

export async function getAllWorkspaces(): Promise<Workspace[]> {
  const all = await local().get(null);
  return collectBodies(all).sort(byUpdatedDesc);
}

function collectBodies(all: Record<string, unknown>): Workspace[] {
  const result: Workspace[] = [];
  for (const [key, value] of Object.entries(all)) {
    if (!key.startsWith(STORAGE_KEYS.bodyPrefix)) continue;
    if (key === STORAGE_KEYS.index) continue;
    if (isWorkspace(value)) result.push(value);
  }
  return result;
}

/**
 * chrome.storage reports its own byte count; this is our safety net.
 * When overwriting an existing workspace (e.g. rename), the bytes it already
 * occupies are credited back so a near-limit workspace can still be renamed.
 */
async function assertRoomFor(workspace: Workspace): Promise<void> {
  const used = await local().getBytesInUse(null);
  const projected = JSON.stringify(workspace).length * 2; // UTF-16 estimate
  const key = bodyKey(workspace.id);
  const previous = (await local().get(key))[key];
  const freed = previous === undefined ? 0 : JSON.stringify(previous).length * 2;
  if (used - freed + projected > STORAGE_HARD_LIMIT_BYTES) {
    throw new AppError(
      'STORAGE_FULL',
      'Local storage is almost full. Delete a workspace or export and clear your data.',
    );
  }
}

export async function saveWorkspace(workspace: Workspace): Promise<void> {
  if (!isWorkspaceId(workspace.id)) {
    throw new AppError('INVALID_PAYLOAD', 'Invalid workspace id.');
  }
  if (workspace.tabs.length === 0) {
    throw new AppError('EMPTY_WINDOW', 'There are no saveable tabs in this window.');
  }
  if (workspace.tabs.length > MAX_TABS_PER_WORKSPACE) {
    throw new AppError('TAB_LIMIT', `A workspace can hold at most ${MAX_TABS_PER_WORKSPACE} tabs.`);
  }

  const index = await listSummaries();
  const exists = index.some((entry) => entry.id === workspace.id);
  if (!exists && index.length >= MAX_WORKSPACES) {
    throw new AppError(
      'WORKSPACE_LIMIT',
      `You have reached ${MAX_WORKSPACES} workspaces. Delete one before saving another.`,
    );
  }

  await assertRoomFor(workspace);

  const nextIndex = [toSummary(workspace), ...index.filter((entry) => entry.id !== workspace.id)]
    .sort(byUpdatedDesc);

  // Single atomic write: the index can never point at a body that wasn't saved.
  await local().set({
    [bodyKey(workspace.id)]: workspace,
    [STORAGE_KEYS.index]: nextIndex,
  });
}

export async function renameWorkspace(id: string, rawName: string): Promise<Workspace> {
  const name = sanitizeName(rawName);
  if (!name) throw new AppError('INVALID_PAYLOAD', 'The workspace name cannot be empty.');

  const workspace = await getWorkspace(id);
  if (!workspace) throw new AppError('WORKSPACE_NOT_FOUND', 'That workspace no longer exists.');

  const updated: Workspace = { ...workspace, name, updatedAt: Date.now() };
  await saveWorkspace(updated);
  return updated;
}

export async function deleteWorkspace(id: string): Promise<void> {
  if (!isWorkspaceId(id)) return;
  // Remove the body first: if the second write fails, the index briefly points
  // at a missing body (which repairIndex drops) instead of leaving an orphan
  // body that repairIndex would resurrect on the next startup.
  await local().remove(bodyKey(id));
  const index = await listSummaries();
  const next = index.filter((entry) => entry.id !== id);
  await local().set({ [STORAGE_KEYS.index]: next });
}

/**
 * Drops index entries whose body is missing and re-adds bodies missing
 * from the index. Cheap enough to run on startup and after unexpected
 * storage states.
 */
export async function repairIndex(): Promise<void> {
  const all = await local().get(null);
  const bodies = collectBodies(all);
  const derived = bodies.map(toSummary).sort(byUpdatedDesc);

  // De-duplicate by id in case the same id somehow appears twice.
  const seen = new Set<string>();
  const cleanIndex = derived.filter((entry) => {
    if (seen.has(entry.id)) return false;
    seen.add(entry.id);
    return true;
  });

  const current = all[STORAGE_KEYS.index];
  const currentValid = Array.isArray(current) ? current.filter(isWorkspaceSummary) : null;
  const same =
    currentValid !== null &&
    JSON.stringify(currentValid) === JSON.stringify(cleanIndex) &&
    Array.isArray(current) &&
    current.length === cleanIndex.length;

  if (!same) {
    await local().set({ [STORAGE_KEYS.index]: cleanIndex });
  }
}

export interface ReplaceResult {
  imported: number;
  bytes: number;
}

/** Replaces every stored workspace with the given set. Meta is preserved. */
export async function replaceAllWorkspaces(workspaces: Workspace[]): Promise<ReplaceResult> {
  const before = await local().get(null);
  const meta = normalizeMeta(before[STORAGE_KEYS.meta]) ?? createDefaultMeta();

  const payload: Record<string, unknown> = {
    [STORAGE_KEYS.meta]: meta,
    [STORAGE_KEYS.index]: workspaces.map(toSummary).sort(byUpdatedDesc),
  };
  for (const workspace of workspaces) {
    payload[bodyKey(workspace.id)] = workspace;
  }

  const projected = JSON.stringify(payload).length * 2;
  if (projected > STORAGE_HARD_LIMIT_BYTES) {
    throw new AppError('STORAGE_FULL', 'That import is too large to store locally.');
  }

  const had = Object.keys(before).filter(
    (key) => key.startsWith(STORAGE_KEYS.bodyPrefix) && key !== STORAGE_KEYS.index,
  );
  const stale = had.filter((key) => !(key in payload));

  // Write first, then prune — a failed write never destroys existing data.
  await local().set(payload);
  if (stale.length > 0) await local().remove(stale);

  return { imported: workspaces.length, bytes: projected };
}

export async function clearAllWorkspaces(): Promise<void> {
  await local().clear();
  // Re-seed the invariant storage shape: defaults + empty index.
  await local().set({
    [STORAGE_KEYS.meta]: createDefaultMeta(),
    [STORAGE_KEYS.index]: [],
  });
}

export async function bytesInUse(): Promise<number> {
  return local().getBytesInUse(null);
}
