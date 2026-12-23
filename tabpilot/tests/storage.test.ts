import { beforeEach, describe, expect, it } from 'vitest';
import type { Workspace, WorkspaceTab } from '../src/core/models';
import { createWorkspace } from '../src/core/workspace';
import {
  clearAllWorkspaces,
  deleteWorkspace,
  getAllWorkspaces,
  getMeta,
  getWorkspace,
  listSummaries,
  renameWorkspace,
  repairIndex,
  replaceAllWorkspaces,
  saveWorkspace,
  updateSettings,
} from '../src/platform/storage';
import { MAX_TABS_PER_WORKSPACE, MAX_WORKSPACES, STORAGE_HARD_LIMIT_BYTES } from '../src/shared/constants';
import { createFakeLocalStorage, installFakeChrome, type FakeLocalStorage } from './helpers/fakeChromeStorage';

let fake: FakeLocalStorage;

beforeEach(() => {
  fake = createFakeLocalStorage();
  installFakeChrome(fake.local);
});

const tab = (path = 'one'): WorkspaceTab => ({
  url: `https://example.com/${path}`,
  title: `Tab ${path}`,
  pinned: false,
});

/** Builds a valid (UUID-id) workspace directly, bypassing createWorkspace when needed. */
function make(name: string, now = 1000, tabs: WorkspaceTab[] = [tab()]): Workspace {
  const base = createWorkspace(name, tabs, now);
  return { ...base, tabCount: tabs.length };
}

/** Simulates closing and reopening the browser: only the serialized data survives. */
function reloadBrowser(): void {
  const persisted = fake.snapshot();
  fake = createFakeLocalStorage(persisted);
  installFakeChrome(fake.local);
}

describe('meta and settings', () => {
  it('seeds default meta on first read and keeps it stable afterwards', async () => {
    const first = await getMeta();
    expect(first.schemaVersion).toBe(1);
    expect(first.settings).toEqual({
      badgeEnabled: true,
      lazyRestore: true,
      ignorePinnedInDedupe: true,
    });
    const second = await getMeta();
    expect(second.installedAt).toBe(first.installedAt);
    expect(fake.peek('meta')).toEqual(first);
  });

  it('resets corrupted or unknown-schema meta to defaults', async () => {
    fake = createFakeLocalStorage({ meta: { schemaVersion: 99, settings: { badgeEnabled: false } } });
    installFakeChrome(fake.local);
    expect((await getMeta()).settings.badgeEnabled).toBe(true);

    fake = createFakeLocalStorage({ meta: 'not an object' });
    installFakeChrome(fake.local);
    expect((await getMeta()).schemaVersion).toBe(1);
  });

  it('updateSettings merges patches and coerces invalid values to defaults', async () => {
    await updateSettings({ badgeEnabled: false });
    await updateSettings({ lazyRestore: false });
    expect((await getMeta()).settings).toEqual({
      badgeEnabled: false,
      lazyRestore: false,
      ignorePinnedInDedupe: true,
    });

    // Simulate a tampered meta payload.
    fake = createFakeLocalStorage({
      meta: { schemaVersion: 1, installedAt: 5, settings: { badgeEnabled: 'yes', lazyRestore: 0 } },
    });
    installFakeChrome(fake.local);
    expect((await getMeta()).settings).toEqual({
      badgeEnabled: true,
      lazyRestore: true,
      ignorePinnedInDedupe: true,
    });
  });
});

describe('saving and listing workspaces', () => {
  it('writes the body and the index in a single atomic set()', async () => {
    const workspace = make('Atomic');
    const batches: string[][] = [];
    const originalSet = fake.local.set;
    fake.local.set = async (items) => {
      batches.push(Object.keys(items).sort());
      return originalSet(items);
    };

    await saveWorkspace(workspace);

    expect(batches).toEqual([[`ws:${workspace.id}`, 'ws:index'].sort()]);
    expect((fake.peek('ws:index') as unknown[]).length).toBe(1);
  });

  it('lists summaries newest-first without needing the bodies', async () => {
    const older = make('Older', 1000);
    const newer = make('Newer', 3000);
    const middle = make('Middle', 2000);
    await saveWorkspace(older);
    await saveWorkspace(newer);
    await saveWorkspace(middle);
    const summaries = await listSummaries();
    expect(summaries.map((entry) => entry.name)).toEqual(['Newer', 'Middle', 'Older']);
    expect(summaries[0]!.tabCount).toBe(1);
  });

  it('persists across a simulated browser restart', async () => {
    const workspace = make('Persisted', 1000, [tab('a'), tab('b')]);
    await saveWorkspace(workspace);
    await updateSettings({ badgeEnabled: false });

    reloadBrowser();

    expect((await listSummaries()).map((entry) => entry.name)).toEqual(['Persisted']);
    expect(await getWorkspace(workspace.id)).toEqual(workspace);
    expect((await getMeta()).settings.badgeEnabled).toBe(false);
    expect(await getAllWorkspaces()).toHaveLength(1);
  });

  it('getWorkspace returns null for unknown or dangerously shaped ids', async () => {
    await saveWorkspace(make('Real'));
    expect(await getWorkspace('00000000-0000-4000-8000-000000000000')).toBeNull();
    for (const id of ['', 'index', 'ws:index', 'meta', 'Real', '../ws:index', 'constructor']) {
      expect(await getWorkspace(id), id).toBeNull();
    }
  });

  it('rejects empty and oversized tab lists', async () => {
    const empty = { ...make('Empty'), tabs: [], tabCount: 0 };
    await expect(saveWorkspace(empty)).rejects.toMatchObject({ code: 'EMPTY_WINDOW' });

    const many = Array.from({ length: MAX_TABS_PER_WORKSPACE + 1 }, (_, i) => tab(String(i)));
    const oversized = { ...make('Many'), tabs: many, tabCount: many.length };
    await expect(saveWorkspace(oversized)).rejects.toMatchObject({ code: 'TAB_LIMIT' });
    expect(fake.snapshot()).toEqual({});
  });

  it('rejects non-UUID workspace ids', async () => {
    const forged = { ...make('Forged'), id: 'index' };
    await expect(saveWorkspace(forged)).rejects.toMatchObject({ code: 'INVALID_PAYLOAD' });
    expect(fake.snapshot()).toEqual({});
  });

  it('enforces the 50-workspace cap but still allows updating an existing one', async () => {
    const workspaces: Workspace[] = [];
    for (let i = 0; i < MAX_WORKSPACES; i += 1) {
      const workspace = make(`W${i}`, 1000 + i);
      workspaces.push(workspace);
      await saveWorkspace(workspace);
    }
    await expect(saveWorkspace(make('One too many', 9999))).rejects.toMatchObject({
      code: 'WORKSPACE_LIMIT',
    });

    const existing = workspaces[0]!;
    const updated = { ...existing, name: 'Renamed in place', updatedAt: 5000 };
    await expect(saveWorkspace(updated)).resolves.toBeUndefined();
    expect((await listSummaries()).length).toBe(MAX_WORKSPACES);
    expect((await listSummaries())[0]!.name).toBe('Renamed in place');
  });
});

describe('storage capacity guard', () => {
  it('refuses a new workspace that would cross the 8 MB safety limit', async () => {
    fake.setExtraBytes(STORAGE_HARD_LIMIT_BYTES - 100);
    const workspace = make('No room');
    await expect(saveWorkspace(workspace)).rejects.toMatchObject({ code: 'STORAGE_FULL' });
    expect(fake.peek(`ws:${workspace.id}`)).toBeUndefined();
    expect(fake.peek('ws:index')).toBeUndefined();
  });

  it('credits back the bytes of the workspace being overwritten (rename near the limit)', async () => {
    const workspace = make('Original');
    await saveWorkspace(workspace);

    // Leave only ~200 bytes of headroom while the workspace itself is larger.
    const used = await fake.local.getBytesInUse(null);
    fake.setExtraBytes(STORAGE_HARD_LIMIT_BYTES - used - 200);

    // Without crediting back the existing body, used + projected would exceed the limit.
    const renamed = await renameWorkspace(workspace.id, 'Renamed near limit');
    expect(renamed.name).toBe('Renamed near limit');
    expect((await getWorkspace(workspace.id))?.name).toBe('Renamed near limit');
  });
});

describe('rename', () => {
  it('persists the sanitized name, bumps updatedAt and keeps everything else', async () => {
    const workspace = make('Before', 1000, [tab('a'), tab('b')]);
    await saveWorkspace(workspace);

    const renamed = await renameWorkspace(workspace.id, '  After\tname  ');

    expect(renamed.name).toBe('After name');
    expect(renamed.updatedAt).toBeGreaterThan(1000);
    expect(renamed.createdAt).toBe(1000);
    expect(renamed.tabs).toEqual(workspace.tabs);
    reloadBrowser();
    expect(await getWorkspace(workspace.id)).toEqual(renamed);
    expect((await listSummaries())[0]!.name).toBe('After name');
  });

  it('rejects blank names and unknown workspaces', async () => {
    const workspace = make('Keep');
    await saveWorkspace(workspace);
    await expect(renameWorkspace(workspace.id, '   ')).rejects.toMatchObject({
      code: 'INVALID_PAYLOAD',
    });
    await expect(
      renameWorkspace('00000000-0000-4000-8000-000000000000', 'Nope'),
    ).rejects.toMatchObject({ code: 'WORKSPACE_NOT_FOUND' });
    await expect(renameWorkspace('index', 'Nope')).rejects.toMatchObject({
      code: 'WORKSPACE_NOT_FOUND',
    });
    expect((await getWorkspace(workspace.id))?.name).toBe('Keep');
  });
});

describe('delete', () => {
  it('removes the body and the index entry, leaving other workspaces intact', async () => {
    const a = make('A', 1000);
    const b = make('B', 2000);
    await saveWorkspace(a);
    await saveWorkspace(b);

    await deleteWorkspace(a.id);

    expect(fake.peek(`ws:${a.id}`)).toBeUndefined();
    expect((await listSummaries()).map((entry) => entry.id)).toEqual([b.id]);
    expect(await getWorkspace(b.id)).toEqual(b);
  });

  it('removes the body before writing the index so a failed write cannot resurrect it', async () => {
    const workspace = make('Doomed');
    await saveWorkspace(workspace);

    fake.failNextSet('simulated disk error');
    await expect(deleteWorkspace(workspace.id)).rejects.toThrow('simulated disk error');

    // Body is already gone; the stale index entry is harmless and repair cleans it.
    expect(fake.peek(`ws:${workspace.id}`)).toBeUndefined();
    await repairIndex();
    expect(await listSummaries()).toEqual([]);
  });

  it('ignores unknown or invalid ids without rewriting storage', async () => {
    const workspace = make('Stay');
    await saveWorkspace(workspace);
    const before = fake.snapshot();

    await deleteWorkspace('00000000-0000-4000-8000-000000000000');
    await deleteWorkspace('index');
    await deleteWorkspace('meta');

    expect(fake.snapshot()).toEqual(before);
  });
});

describe('repairIndex and corrupted storage', () => {
  it('drops index entries whose body is missing and restores bodies missing from the index', async () => {
    const kept = make('Kept', 1000);
    const orphan = make('Orphan', 3000);
    fake = createFakeLocalStorage({
      meta: { schemaVersion: 1, installedAt: 1, settings: {} },
      'ws:index': [
        { id: kept.id, name: 'Kept', createdAt: 1000, updatedAt: 1000, tabCount: 1 },
        {
          id: '00000000-0000-4000-8000-000000000999',
          name: 'Ghost',
          createdAt: 1,
          updatedAt: 2,
          tabCount: 4,
        },
        { id: 'index', name: 'Evil', createdAt: 1, updatedAt: 2, tabCount: 1 },
      ],
      [`ws:${kept.id}`]: kept,
      [`ws:${orphan.id}`]: orphan,
      'ws:garbage': { id: 'garbage', tabs: 'nope' },
    });
    installFakeChrome(fake.local);

    await repairIndex();

    const index = fake.peek('ws:index') as Array<{ id: string; name: string }>;
    expect(index.map((entry) => entry.name)).toEqual(['Orphan', 'Kept']);
    // Second run is a no-op.
    const before = fake.snapshot();
    await repairIndex();
    expect(fake.snapshot()).toEqual(before);
  });

  it('treats non-array indices and invalid bodies as empty', async () => {
    fake = createFakeLocalStorage({ 'ws:index': { not: 'an array' } });
    installFakeChrome(fake.local);
    expect(await listSummaries()).toEqual([]);
    expect(await getAllWorkspaces()).toEqual([]);

    await repairIndex();
    expect(fake.peek('ws:index')).toEqual([]);
  });

  it('filters malformed index entries when listing', async () => {
    fake = createFakeLocalStorage({
      'ws:index': [
        null,
        'string',
        { id: 'not-a-uuid', name: 'X', createdAt: 1, updatedAt: 1, tabCount: 1 },
        { id: '00000000-0000-4000-8000-000000000001', name: 'Ok', createdAt: 1, updatedAt: 1, tabCount: 2 },
        { id: '00000000-0000-4000-8000-000000000002', name: 'BadCount', createdAt: 1, updatedAt: 1, tabCount: 'x' },
      ],
    });
    installFakeChrome(fake.local);
    expect((await listSummaries()).map((entry) => entry.name)).toEqual(['Ok']);
  });

  it('only counts genuine workspace bodies when collecting all workspaces', async () => {
    const real = make('Real');
    fake = createFakeLocalStorage({
      [`ws:${real.id}`]: real,
      'ws:garbage': 'nope',
      other: { hello: 'world' },
    });
    installFakeChrome(fake.local);
    expect((await getAllWorkspaces()).map((entry) => entry.name)).toEqual(['Real']);
  });
});

describe('replaceAllWorkspaces and clear', () => {
  it('replaces everything, prunes stale bodies and keeps meta', async () => {
    const oldOne = make('Old one', 1000);
    const oldTwo = make('Old two', 2000);
    await saveWorkspace(oldOne);
    await saveWorkspace(oldTwo);
    await updateSettings({ lazyRestore: false });

    const fresh = make('Fresh', 5000);
    await replaceAllWorkspaces([fresh]);

    const stored = fake.snapshot();
    expect(stored[`ws:${oldOne.id}`]).toBeUndefined();
    expect(stored[`ws:${oldTwo.id}`]).toBeUndefined();
    expect(stored[`ws:${fresh.id}`]).toEqual(fresh);
    expect((stored['ws:index'] as Array<{ name: string }>).map((entry) => entry.name)).toEqual([
      'Fresh',
    ]);
    expect((await getMeta()).settings.lazyRestore).toBe(false);
  });

  it('refuses payloads whose projected size exceeds the safety limit', async () => {
    const existing = make('Existing');
    await saveWorkspace(existing);

    const huge: Workspace = {
      ...make('Huge'),
      tabs: [{ url: 'https://example.com/', title: 'x'.repeat(5_000_000), pinned: false }],
      tabCount: 1,
    };
    await expect(replaceAllWorkspaces([huge])).rejects.toMatchObject({ code: 'STORAGE_FULL' });
    expect(await getWorkspace(existing.id)).toEqual(existing);
  });

  it('clearAllWorkspaces wipes keys and re-seeds defaults', async () => {
    await saveWorkspace(make('Gone'));
    await updateSettings({ badgeEnabled: false });
    await clearAllWorkspaces();
    const stored = fake.snapshot();
    expect(Object.keys(stored).sort()).toEqual(['meta', 'ws:index']);
    expect(stored['ws:index']).toEqual([]);
    expect((await getMeta()).settings.badgeEnabled).toBe(true);
  });
});
