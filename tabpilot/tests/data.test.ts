import { beforeEach, describe, expect, it } from 'vitest';
import {
  handleClear,
  handleExport,
  handleImport,
  handleStats,
} from '../src/background/handlers/data';
import { isWorkspaceId } from '../src/core/workspace';
import { getWorkspace, updateSettings } from '../src/platform/storage';
import {
  createFakeLocalStorage,
  installFakeChrome,
  type FakeLocalStorage,
} from './helpers/fakeChromeStorage';

let fake: FakeLocalStorage;

beforeEach(() => {
  fake = createFakeLocalStorage();
  installFakeChrome(fake.local);
});

const uuid = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const tab = (url: string, title = 'T', extra: Record<string, unknown> = {}) => ({
  url,
  title,
  ...extra,
});
const ws = (name: string, extra: Record<string, unknown> = {}) => ({
  name,
  tabs: [tab('https://example.com/one')],
  ...extra,
});
const indexOf = () => fake.peek('ws:index') as Array<Record<string, unknown>>;
const EXPECTED_ERROR = { code: 'IMPORT_FAILED' };

describe('data/import — valid files', () => {
  it('imports valid workspaces, drops restricted/invalid tabs and sorts newest first', async () => {
    const payload = {
      format: 'tabpilot.workspaces',
      version: 1,
      workspaces: [
        {
          name: 'One',
          id: uuid(1),
          createdAt: 1000,
          updatedAt: 5000,
          tabs: [
            tab('https://a.test/', 'A'),
            tab('chrome://settings', 'Restricted'),
            tab('not a url'),
            tab('javascript:alert(1)'),
            tab('file:///C:/secret.txt'),
            tab('https://b.test/', 'B', { pinned: true }),
          ],
        },
        {
          name: '  Two  ',
          createdAt: 2000,
          updatedAt: 6000,
          tabs: [tab('http://c.test/')],
        },
        { name: 'Only restricted tabs', tabs: [tab('chrome://extensions')] },
        { name: 'Tabs not an array', tabs: 'nope' },
        null,
        'garbage',
      ],
    };

    const result = await handleImport(JSON.stringify(payload));
    expect(result.imported).toBe(2);

    const index = indexOf();
    expect(index.map((entry) => entry.name)).toEqual(['Two', 'One']);
    expect(index.every((entry) => isWorkspaceId(entry.id))).toBe(true);

    const one = fake.peek(`ws:${uuid(1)}`) as { tabs: unknown[]; tabCount: number };
    expect(one.tabs).toEqual([
      { url: 'https://a.test/', title: 'A', pinned: false },
      { url: 'https://b.test/', title: 'B', pinned: true },
    ]);
    expect(one.tabCount).toBe(2);
  });

  it('accepts a bare array of workspaces', async () => {
    const result = await handleImport(JSON.stringify([ws('Bare')]));
    expect(result.imported).toBe(1);
    expect(indexOf()[0]!.name).toBe('Bare');
  });

  it('caps the number of imported workspaces at 50', async () => {
    const many = Array.from({ length: 60 }, (_, i) =>
      ws(`Workspace ${i}`, { updatedAt: 1000 + i }),
    );
    const result = await handleImport(JSON.stringify({ workspaces: many }));
    expect(result.imported).toBe(50);
    expect(indexOf()).toHaveLength(50);
    // The first 50 entries in file order are taken (own exports are newest-first).
    expect(indexOf().map((entry) => entry.name)).toContain('Workspace 0');
    expect(indexOf().map((entry) => entry.name)).toContain('Workspace 49');
    expect(indexOf().map((entry) => entry.name)).not.toContain('Workspace 50');
    expect(indexOf().map((entry) => entry.name)).not.toContain('Workspace 59');
    const first = indexOf().find((entry) => entry.name === 'Workspace 0')!;
    expect(fake.peek(`ws:${first.id as string}`)).toBeDefined();
  });

  it('sanitizes names and falls back when the name is blank', async () => {
    const result = await handleImport(
      JSON.stringify({
        workspaces: [
          ws('   '),
          ws('Bad\u0000\u001fname\nwith   space'),
          ws('x'.repeat(200)),
        ],
      }),
    );
    expect(result.imported).toBe(3);
    const names = indexOf().map((entry) => entry.name as string);
    expect(names).toContain('Imported workspace 1');
    expect(names).toContain('Bad name with space');
    const longest = names.find((name) => name.startsWith('xxx'))!;
    expect(Array.from(longest)).toHaveLength(60);
  });

  it('replaces negative or non-finite timestamps with the current time', async () => {
    const raw = `{"workspaces":[{"id":"${uuid(1)}","name":"Times","createdAt":-5,"updatedAt":1e999,"tabs":[{"url":"https://a.test/","title":"A"}]}]}`;
    const before = Date.now();
    await handleImport(raw);
    const body = fake.peek(`ws:${uuid(1)}`) as { createdAt: number; updatedAt: number };
    expect(Number.isFinite(body.createdAt)).toBe(true);
    expect(Number.isFinite(body.updatedAt)).toBe(true);
    expect(body.createdAt).toBeGreaterThanOrEqual(before);
    expect(body.updatedAt).toBeGreaterThanOrEqual(before);
  });

  it('keeps generated ids stable across export → import round trips', async () => {
    await handleImport(JSON.stringify({ workspaces: [ws('Round trip', { id: uuid(42) })] }));
    const exported = await handleExport();
    const parsed = JSON.parse(exported.json) as { workspaces: Array<{ id: string }> };
    expect(parsed.workspaces[0]!.id).toBe(uuid(42));

    fake = createFakeLocalStorage();
    installFakeChrome(fake.local);
    await handleImport(exported.json);
    expect(indexOf()[0]!.id).toBe(uuid(42));
  });
});

describe('data/import — forged ids and key safety', () => {
  it('never lets imported ids address reserved storage keys', async () => {
    const dangerousIds = ['index', 'ws:index', 'meta', '../evil', 'constructor', '__proto__'];
    const result = await handleImport(
      JSON.stringify({
        workspaces: [
          ...dangerousIds.map((id) => ws(`Forged ${id}`, { id })),
          ws('Legit', { id: uuid(7) }),
          ws('Upper', { id: uuid(8).toUpperCase() }),
        ],
      }),
    );
    expect(result.imported).toBe(dangerousIds.length + 2);

    // The index is still an array of summaries, not a workspace body.
    expect(Array.isArray(fake.peek('ws:index'))).toBe(true);
    const index = indexOf();
    expect(index).toHaveLength(dangerousIds.length + 2);
    expect(new Set(index.map((entry) => entry.id)).size).toBe(index.length);
    for (const entry of index) {
      expect(isWorkspaceId(entry.id), String(entry.id)).toBe(true);
    }
    // Canonical UUIDs are preserved (normalized to lower case).
    expect(index.map((entry) => entry.id)).toContain(uuid(7));
    expect(index.map((entry) => entry.id)).toContain(uuid(8));
    // Every listed workspace has a readable body under its own key.
    for (const entry of index) {
      const body = fake.peek(`ws:${entry.id as string}`) as { name: string } | undefined;
      expect(body?.name).toBe(entry.name);
    }
    // Reserved keys were not replaced by workspace bodies: "meta" is still the
    // default meta object (seeded by the import itself), not a workspace.
    const meta = fake.peek('meta') as Record<string, unknown>;
    expect(meta).toMatchObject({ schemaVersion: 1 });
    expect(meta.name).toBeUndefined();
    expect(meta.tabs).toBeUndefined();
  });

  it('regenerates duplicate ids so every imported workspace stays addressable', async () => {
    await handleImport(
      JSON.stringify({
        workspaces: [
          ws('First', { id: uuid(5) }),
          ws('Second', { id: uuid(5) }),
          ws('Third', { id: uuid(5) }),
        ],
      }),
    );
    const index = indexOf();
    expect(index).toHaveLength(3);
    expect(new Set(index.map((entry) => entry.id)).size).toBe(3);
    expect(index.some((entry) => entry.id === uuid(5))).toBe(true);
  });

  it('getWorkspace refuses non-UUID ids and never reads the index as a workspace', async () => {
    await handleImport(JSON.stringify({ workspaces: [ws('Real')] }));
    expect(await getWorkspace('index')).toBeNull();
    expect(await getWorkspace('ws:index')).toBeNull();
    expect(await getWorkspace('meta')).toBeNull();
    expect(await getWorkspace('')).toBeNull();
    expect(await getWorkspace('../ws:index')).toBeNull();
  });
});

describe('data/import — invalid input and atomicity', () => {
  const invalidInputs: Array<[string, string]> = [
    ['malformed JSON', '{not json'],
    ['JSON null', 'null'],
    ['JSON string', '"hello"'],
    ['JSON number', '42'],
    ['unrelated object', '{"hello":"world"}'],
    ['workspaces not an array', '{"workspaces":{}}'],
    ['empty workspaces array', '{"workspaces":[]}'],
    ['only invalid workspaces', '{"workspaces":[{"name":"x","tabs":[{"url":"chrome://settings"}]}, 5]}'],
    ['bare empty array', '[]'],
  ];

  for (const [label, json] of invalidInputs) {
    it(`rejects ${label} without touching existing data`, async () => {
      await handleImport(JSON.stringify({ workspaces: [ws('Keep me', { id: uuid(1) })] }));
      const before = fake.snapshot();

      await expect(handleImport(json)).rejects.toMatchObject(EXPECTED_ERROR);

      expect(fake.snapshot()).toEqual(before);
    });
  }

  it('rejects files larger than 5 MB before parsing', async () => {
    const before = fake.snapshot();
    const huge = `{"workspaces":[]}${' '.repeat(5 * 1024 * 1024)}`;
    await expect(handleImport(huge)).rejects.toMatchObject({
      code: 'IMPORT_FAILED',
      message: expect.stringMatching(/too large/i),
    });
    expect(fake.snapshot()).toEqual(before);
  });

  it('import is replace-all: old bodies are pruned and settings are preserved', async () => {
    await updateSettings({ badgeEnabled: false, lazyRestore: false });
    await handleImport(JSON.stringify({ workspaces: [ws('Old', { id: uuid(1) })] }));
    expect(fake.peek(`ws:${uuid(1)}`)).toBeDefined();

    await handleImport(JSON.stringify({ workspaces: [ws('New', { id: uuid(2) })] }));

    const stored = fake.snapshot();
    expect(stored[`ws:${uuid(1)}`]).toBeUndefined();
    expect(stored[`ws:${uuid(2)}`]).toBeDefined();
    expect(indexOf().map((entry) => entry.name)).toEqual(['New']);
    const meta = stored.meta as { settings: { badgeEnabled: boolean; lazyRestore: boolean } };
    expect(meta.settings.badgeEnabled).toBe(false);
    expect(meta.settings.lazyRestore).toBe(false);
  });
});

describe('data/export, stats and clear', () => {
  it('exports a versioned, self-describing payload with a dated filename', async () => {
    await handleImport(
      JSON.stringify({
        workspaces: [ws('One', { updatedAt: 10 }), ws('Two', { updatedAt: 20 })],
      }),
    );
    const exported = await handleExport();
    expect(exported.filename).toMatch(/^tabpilot-workspaces-\d{4}-\d{2}-\d{2}\.json$/);
    const parsed = JSON.parse(exported.json) as {
      format: string;
      version: number;
      exportedAt: string;
      workspaces: Array<{ name: string }>;
    };
    expect(parsed.format).toBe('tabpilot.workspaces');
    expect(parsed.version).toBe(1);
    expect(Number.isNaN(Date.parse(parsed.exportedAt))).toBe(false);
    expect(parsed.workspaces.map((entry) => entry.name)).toEqual(['Two', 'One']);
  });

  it('exports an empty workspace list when nothing is saved', async () => {
    const exported = await handleExport();
    expect(JSON.parse(exported.json).workspaces).toEqual([]);
  });

  it('stats reflect stored workspaces, tabs and bytes', async () => {
    expect(await handleStats()).toEqual({ bytes: 0, workspaceCount: 0, tabCount: 0 });
    await handleImport(
      JSON.stringify({
        workspaces: [
          { name: 'A', tabs: [tab('https://a.test/'), tab('https://b.test/')] },
          { name: 'B', tabs: [tab('https://c.test/')] },
        ],
      }),
    );
    const stats = await handleStats();
    expect(stats.workspaceCount).toBe(2);
    expect(stats.tabCount).toBe(3);
    expect(stats.bytes).toBeGreaterThan(0);
  });

  it('clear wipes workspaces, resets settings to defaults and re-seeds the storage shape', async () => {
    await handleImport(JSON.stringify({ workspaces: [ws('A'), ws('B')] }));
    await updateSettings({ badgeEnabled: false, ignorePinnedInDedupe: false });
    expect(await handleClear()).toEqual({ cleared: true });

    const stored = fake.snapshot();
    expect(Object.keys(stored).sort()).toEqual(['meta', 'ws:index']);
    expect(stored['ws:index']).toEqual([]);
    const meta = stored.meta as {
      schemaVersion: number;
      settings: { badgeEnabled: boolean; lazyRestore: boolean; ignorePinnedInDedupe: boolean };
    };
    expect(meta.schemaVersion).toBe(1);
    expect(meta.settings).toEqual({
      badgeEnabled: true,
      lazyRestore: true,
      ignorePinnedInDedupe: true,
    });
    // Only the re-seeded meta + empty index remain.
    const stats = await handleStats();
    expect(stats.workspaceCount).toBe(0);
    expect(stats.tabCount).toBe(0);
  });
});
