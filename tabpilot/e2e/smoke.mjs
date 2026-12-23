/**
 * End-to-end smoke test against the *built* extension (dist/), driven by a
 * real Chromium with a persistent profile.
 *
 * Run: npm run build && npm run e2e
 * Optional: CHROME_PATH=/path/to/chromium npm run e2e   (default: Playwright's Chromium)
 * Optional: HEADED=1 npm run e2e                         (watch it run)
 */
import assert from 'node:assert/strict';
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const DIST = path.resolve(HERE, '..', 'dist');

// Branded Chrome no longer honours --load-extension, so the default is
// Playwright's bundled Chromium. CHROME_PATH can point at any Chromium build
// (e.g. Chrome for Testing).
const CHROME = process.env.CHROME_PATH;
if (CHROME && !existsSync(CHROME)) {
  throw new Error(`CHROME_PATH does not exist: ${CHROME}`);
}
if (!existsSync(path.join(DIST, 'manifest.json'))) {
  throw new Error('dist/manifest.json is missing. Run "npm run build" first.');
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const log = (message) => console.log(`  ✓ ${message}`);
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// ---- Local test site ------------------------------------------------------
const PAGE_TITLES = { '/a': 'Page A', '/b': 'Page B', '/c': 'Page C' };
const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://localhost');
  const pathname = url.pathname.replace(/\/+$/, '') || '/';
  let title = PAGE_TITLES[pathname];
  let status = title ? 200 : 404;
  if (!title && pathname === '/lazy') {
    title = `Lazy tab ${url.searchParams.get('i') ?? '?'}`;
    status = 200;
  }
  res.writeHead(status, { 'content-type': 'text/html; charset=utf-8' });
  res.end(`<!doctype html><title>${title ?? 'Not found'}</title><h1>${title ?? 'Not found'}</h1>`);
});
await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const site = `http://127.0.0.1:${server.address().port}`;

// ---- Browser --------------------------------------------------------------
const profile = mkdtempSync(path.join(os.tmpdir(), 'tabpilot-e2e-'));
let context;
let headless = process.env.HEADED !== '1';

async function launch(isHeadless) {
  const ctx = await chromium.launchPersistentContext(profile, {
    // channel 'chromium' uses the full build in new headless mode, which
    // (unlike the headless shell) supports extensions.
    ...(CHROME ? { executablePath: CHROME } : { channel: 'chromium' }),
    headless: isHeadless,
    acceptDownloads: true,
    args: [
      `--disable-extensions-except=${DIST}`,
      `--load-extension=${DIST}`,
      '--no-first-run',
      '--no-default-browser-check',
      // GitHub-hosted Linux runners cannot use the Chromium sandbox; keep the
      // sandbox enabled locally.
      ...(process.env.CI ? ['--no-sandbox'] : []),
    ],
  });
  let [worker] = ctx.serviceWorkers();
  if (!worker) {
    try {
      worker = await ctx.waitForEvent('serviceworker', { timeout: 10000 });
    } catch {
      await ctx.close();
      return null;
    }
  }
  return { ctx, worker };
}

let launched = await launch(headless);
if (!launched && headless) {
  log('headless mode did not expose the service worker; retrying headed');
  headless = false;
  launched = await launch(false);
}
if (!launched) {
  server.close();
  rmSync(profile, { recursive: true, force: true });
  throw new Error(
    'Could not load the extension. Run "npx playwright install chromium", or set CHROME_PATH to a Chromium / Chrome for Testing build.',
  );
}
context = launched.ctx;
let sw = launched.worker;
const extensionId = new URL(sw.url()).host;
log(`extension loaded (id ${extensionId}, ${headless ? 'headless' : 'headed'} Chrome ${context.browser()?.version() ?? ''})`);

const popupUrl = `chrome-extension://${extensionId}/popup.html`;
const optionsUrl = `chrome-extension://${extensionId}/options.html`;

const pageErrors = [];
const watch = (page, name) => {
  page.on('pageerror', (error) => pageErrors.push(`[${name}] pageerror: ${error.message}`));
  page.on('console', (message) => {
    if (message.type() === 'error') pageErrors.push(`[${name}] console.error: ${message.text()}`);
  });
};

try {
  // ---- Helpers -------------------------------------------------------------
  const getStored = () => sw.evaluate(() => chrome.storage.local.get(null));
  const badgeText = () => sw.evaluate(() => chrome.action.getBadgeText({}));
  const windowIds = () => sw.evaluate(() => chrome.windows.getAll().then((wins) => wins.map((w) => w.id)));
  const poll = async (read, done, timeoutMs = 8000) => {
    const started = Date.now();
    let last;
    while (Date.now() - started < timeoutMs) {
      last = await read().catch(() => undefined);
      if (done(last)) return last;
      await sleep(150);
    }
    return last;
  };
  const findNewWindow = (beforeIds, minTabs) =>
    sw.evaluate(
      async ({ beforeIds: before, minTabs: min }) => {
        const wins = await chrome.windows.getAll({ populate: true });
        return (
          wins.find(
            (w) =>
              w.id != null &&
              !before.includes(w.id) &&
              w.tabs != null &&
              w.tabs.length >= min &&
              w.tabs.every((t) => t.url && !t.url.startsWith('chrome-extension://')),
          ) ?? null
        );
      },
      { beforeIds, minTabs },
    );

  // ---- Set up live tabs ---------------------------------------------------
  const pageA1 = await context.newPage();
  await pageA1.goto(`${site}/a`);
  const pageA2 = await context.newPage();
  await pageA2.goto(`${site}/a?utm_source=newsletter&utm_medium=email`);
  const pageB = await context.newPage();
  await pageB.goto(`${site}/b`);
  log('opened /a, /a?utm_… and /b in one window');

  // ---- Background: badge reflects closeable duplicates ---------------------
  const badge = await poll(badgeText, (text) => text === '1');
  assert.equal(badge, '1', 'badge should report the one redundant tab');
  log('service worker badge reports 1 closeable duplicate');

  // ---- Popup: save window -------------------------------------------------
  const openPopup = async () => {
    const page = await context.newPage();
    watch(page, 'popup');
    await page.goto(popupUrl);
    await page.locator('h1', { hasText: 'TabPilot' }).waitFor();
    return page;
  };
  let popup = await openPopup();
  await popup.getByRole('button', { name: /Save window/i }).click();
  await popup.locator('#workspace-name').fill('E2E Workspace');
  await popup.getByRole('button', { name: 'Save', exact: true }).click();
  await popup.getByRole('heading', { name: 'E2E Workspace' }).waitFor();

  const bannerText = await popup.getByRole('status').first().innerText();
  assert.match(bannerText, /Saved “E2E Workspace” with 3 tabs/);
  // Skipped tabs: the popup page itself + the browser's initial blank/new-tab tab.
  assert.match(bannerText, /2 tabs could not be saved/);
  log(`saved window as workspace, restricted tabs reported: "${bannerText.trim()}"`);

  const stored = await getStored();
  const index = stored['ws:index'];
  assert.equal(index.length, 1);
  assert.equal(index[0].name, 'E2E Workspace');
  assert.equal(index[0].tabCount, 3);
  assert.match(index[0].id, UUID_RE);
  const body = stored[`ws:${index[0].id}`];
  assert.equal(body.tabs.length, 3);
  assert.deepEqual(
    body.tabs.map((t) => t.url),
    [`${site}/a`, `${site}/a?utm_source=newsletter&utm_medium=email`, `${site}/b`],
  );
  assert.ok(!body.tabs.some((t) => t.url.startsWith('chrome-extension://')));
  log('chrome.storage.local holds the index and the workspace body (restricted URL excluded)');

  // ---- Popup: search ------------------------------------------------------
  const search = popup.getByLabel('Search workspaces');
  await search.fill('nope');
  await popup.getByText('No matching workspaces').waitFor();
  await search.fill('E2E');
  await popup.getByRole('heading', { name: 'E2E Workspace' }).waitFor();
  await search.fill('page b');
  await popup.getByText('Match:').waitFor();
  assert.equal(await popup.getByRole('heading', { name: 'E2E Workspace' }).count(), 1);
  await search.fill('');
  await popup.getByRole('heading', { name: 'E2E Workspace' }).waitFor();
  log('search filters by name (with empty state) and matches saved tab titles');

  // ---- Popup: rename ------------------------------------------------------
  await popup.getByRole('button', { name: 'Rename workspace' }).click();
  await popup.getByLabel('Workspace name').fill('E2E Renamed');
  await popup.getByRole('button', { name: 'Save', exact: true }).click();
  await popup.getByRole('heading', { name: 'E2E Renamed' }).waitFor();
  const renamed = await getStored();
  assert.equal(renamed['ws:index'][0].name, 'E2E Renamed');
  log('rename updates the workspace and the index');

  // ---- Popup: expand ------------------------------------------------------
  await popup.getByRole('button', { name: 'Show tabs in E2E Renamed' }).click();
  await popup.getByText('Page A').first().waitFor();
  assert.ok((await popup.getByText('Page B').count()) >= 1);
  log('expanding a workspace lazily loads its saved tabs');

  // ---- Popup: duplicates, selection persistence across rescans ------------
  await popup.getByRole('tab', { name: /Duplicates/ }).click();
  await popup.getByText(/in 1 group/).waitFor();
  assert.match(await popup.getByText(/redundant tab/).first().innerText(), /1 redundant tab/);

  const dupCheckbox = popup.getByRole('checkbox', { name: 'Close duplicate Page A' });
  assert.equal(await dupCheckbox.isChecked(), true, 'engine should preselect the duplicate');
  await dupCheckbox.click();
  await popup.getByRole('button', { name: 'Close selected (0)' }).waitFor();

  // An unrelated tab opening + closing triggers automatic rescans in the popup.
  const extra = await context.newPage();
  await extra.goto(`${site}/c`);
  await sleep(1000);
  assert.equal(
    await popup.getByRole('checkbox', { name: 'Close duplicate Page A' }).isChecked(),
    false,
    'an automatic rescan must not re-check a tab the user unchecked',
  );
  await popup.getByRole('button', { name: 'Close selected (0)' }).waitFor();
  await extra.close();
  await sleep(800);
  assert.equal(
    await popup.getByRole('checkbox', { name: 'Close duplicate Page A' }).isChecked(),
    false,
    'closing the unrelated tab must not re-check the duplicate either',
  );
  await popup.getByRole('checkbox', { name: 'Close duplicate Page A' }).check();
  await popup.getByRole('button', { name: 'Close selected (1)' }).waitFor();
  log('unchecking a duplicate survives automatic rescans; re-checking selects it again');

  // ---- Popup: confirm dialog focus handling, cancel, then close -----------
  await popup.getByRole('button', { name: 'Close selected (1)' }).click();
  await popup.getByRole('dialog').waitFor();
  assert.equal(
    await popup.evaluate(() => document.activeElement?.textContent?.trim()),
    'Cancel',
    'dialog should open with focus on the safe action',
  );
  await popup.keyboard.press('Tab');
  assert.equal(
    await popup.evaluate(() => document.activeElement?.textContent?.trim()),
    'Close 1 tab',
    'Tab should move focus to the confirm button inside the dialog',
  );
  await popup.keyboard.press('Tab');
  assert.equal(
    await popup.evaluate(() => document.activeElement?.textContent?.trim()),
    'Cancel',
    'Tab must stay trapped inside the dialog',
  );
  await popup.keyboard.press('Escape');
  await popup.getByRole('dialog').waitFor({ state: 'detached' });
  assert.match(
    await popup.evaluate(() => document.activeElement?.textContent?.trim() ?? ''),
    /^Close selected \(1\)$/,
    'Escape should cancel and return focus to the trigger',
  );
  await popup.getByRole('button', { name: 'Close selected (1)' }).click();
  await popup.getByRole('dialog').getByRole('button', { name: 'Close 1 tab', exact: true }).click();
  await popup.getByText('No duplicate tabs').waitFor();

  const urlsAfterClose = await sw.evaluate(async () => (await chrome.tabs.query({})).map((tab) => tab.url));
  const aTabs = urlsAfterClose.filter((u) => u && u.startsWith(`${site}/a`) && !u.includes('/a?'));
  assert.equal(aTabs.length, 1, `expected one /a tab, got ${JSON.stringify(aTabs)}`);
  const utmTabs = urlsAfterClose.filter((u) => u && u.includes('utm_source'));
  assert.equal(utmTabs.length, 0, 'tracking-parameter duplicate should have been closed');
  const badgeAfterClose = await poll(badgeText, (text) => text === '');
  assert.equal(badgeAfterClose, '', 'badge should clear once no duplicates remain');
  log('duplicate group closed via confirm dialog; redundant tab closed and badge cleared');

  // ---- Popup: restore into a new window ------------------------------------
  const windowIdsBefore = await windowIds();
  await popup.getByRole('tab', { name: /Workspaces/ }).click();
  await popup.getByRole('button', { name: 'Restore', exact: true }).click();

  const newWindow = await poll(() => findNewWindow(windowIdsBefore, 3), (win) => win !== null && win != null);
  assert.ok(newWindow && newWindow.tabs, 'restore should have opened a new window');
  const restoredUrls = newWindow.tabs.map((t) => t.url);
  assert.deepEqual(restoredUrls, [
    `${site}/a`,
    `${site}/a?utm_source=newsletter&utm_medium=email`,
    `${site}/b`,
  ]);
  log(`restore opened a new window with ${restoredUrls.length} tabs in the original order`);

  await poll(async () => popup.isClosed(), (closed) => closed === true, 5000);
  assert.equal(popup.isClosed(), true, 'the popup should close itself after a clean new-window restore');
  log('popup closed itself after the clean new-window restore');

  await sw.evaluate((id) => chrome.windows.remove(id), newWindow.id);
  await poll(badgeText, (text) => text === '');
  log('closing the restored window leaves the original window with no duplicates');

  // ---- Popup: restore (add) into the current window ------------------------
  popup = await openPopup();
  const popupWindowId = await popup.evaluate(() => chrome.windows.getCurrent().then((w) => w.id));
  const beforeAdd = await sw.evaluate(
    (wid) => chrome.tabs.query({ windowId: wid }).then((tabs) => tabs.length),
    popupWindowId,
  );
  await popup.getByRole('button', { name: 'Add tabs to current window' }).click();
  await popup.getByText(/Added 3 tabs from “E2E Renamed” to this window/).waitFor();

  const expectedAdded = [
    `${site}/a`,
    `${site}/a?utm_source=newsletter&utm_medium=email`,
    `${site}/b`,
  ];
  const afterAdd = await poll(
    () =>
      sw.evaluate(
        (wid) =>
          chrome.tabs.query({ windowId: wid }).then((tabs) => ({
            urls: tabs.sort((a, b) => a.index - b.index).map((t) => t.url),
          })),
        popupWindowId,
      ),
    (state) =>
      state != null &&
      state.urls.length === beforeAdd + 3 &&
      state.urls.slice(-3).join('\n') === expectedAdded.join('\n'),
  );
  assert.ok(afterAdd, 'tabs should have been appended to the popup window');
  assert.deepEqual(afterAdd.urls.slice(-3), expectedAdded);
  // /a group: old /a + new /a + new /a?utm -> 2 removable; /b group: old + new -> 1.
  assert.equal(await poll(badgeText, (text) => text === '3'), '3');
  log('restore into the current window appended 3 tabs in order; badge now reports 3');

  // ---- Popup footer: Settings link opens the options page ------------------
  const [settingsTab] = await Promise.all([
    context.waitForEvent('page', { timeout: 10000 }),
    popup.getByRole('button', { name: /Settings/ }).click(),
  ]);
  watch(settingsTab, 'options');
  await settingsTab.waitForLoadState();
  assert.ok(settingsTab.url().includes('/options.html'), `unexpected settings url: ${settingsTab.url()}`);
  await settingsTab.getByText('TabPilot settings').waitFor();
  await settingsTab.close();
  log('popup footer "Settings" opens options.html via chrome.runtime.openOptionsPage()');

  // ---- Options page: settings, badge refresh ------------------------------
  const options = await context.newPage();
  watch(options, 'options');
  await options.goto(optionsUrl);
  await options.getByText('TabPilot settings').waitFor();
  await options.getByText('1 workspace').waitFor();

  const badgeSwitch = options.getByRole('switch', { name: /Show duplicate count/ });
  assert.equal(await badgeSwitch.getAttribute('aria-checked'), 'true');
  await badgeSwitch.click();
  await options.waitForFunction(async () => {
    const meta = (await chrome.storage.local.get('meta')).meta;
    return meta.settings.badgeEnabled === false;
  });
  assert.equal(
    await poll(badgeText, (text) => text === '', 4000),
    '',
    'disabling the badge setting should clear the badge without waiting for a tab event',
  );
  assert.equal(await badgeSwitch.getAttribute('aria-checked'), 'false');
  await badgeSwitch.click();
  await options.waitForFunction(async () => {
    const meta = (await chrome.storage.local.get('meta')).meta;
    return meta.settings.badgeEnabled === true;
  });
  assert.equal(
    await poll(badgeText, (text) => text === '3', 4000),
    '3',
    're-enabling the badge setting should restore the count immediately',
  );
  log('badge toggle persists and refreshes the toolbar badge immediately (off → empty, on → 3)');

  // ---- Options page: export via the real button (download) ----------------
  const [download] = await Promise.all([
    options.waitForEvent('download', { timeout: 15000 }),
    options.getByRole('button', { name: /Export workspaces/ }).click(),
  ]);
  assert.equal(await download.failure(), null);
  assert.match(download.suggestedFilename(), /^tabpilot-workspaces-\d{4}-\d{2}-\d{2}\.json$/);
  const downloadPath = await download.path();
  assert.ok(downloadPath, 'download should have a readable path');
  const exported = JSON.parse(readFileSync(downloadPath, 'utf8'));
  assert.equal(exported.format, 'tabpilot.workspaces');
  assert.equal(exported.version, 1);
  assert.equal(exported.workspaces.length, 1);
  assert.equal(exported.workspaces[0].name, 'E2E Renamed');
  assert.equal(exported.workspaces[0].tabs.length, 3);
  await options.getByText(/Exported 1 workspace to tabpilot-workspaces-/).waitFor();
  log(`export button downloaded ${download.suggestedFilename()} with 1 workspace`);

  // ---- Options page: import via file picker, with a forged reserved id -----
  const craftedId = '11111111-2222-4333-8444-555555555555';
  const importFile = path.join(profile, 'import-crafted.json');
  writeFileSync(
    importFile,
    JSON.stringify({
      format: 'tabpilot.workspaces',
      version: 1,
      workspaces: [
        {
          id: 'index',
          name: 'Imported One',
          tabs: [
            { url: 'https://example.com/one', title: 'One' },
            { url: 'chrome://settings', title: 'nope' },
          ],
        },
        {
          id: craftedId,
          name: 'Imported Two',
          tabs: [{ url: 'https://example.com/two', title: 'Two', pinned: true }],
        },
        { id: 'ws:index', name: 'Evil', tabs: [{ url: 'javascript:alert(1)' }] },
      ],
    }),
  );
  await options.locator('input[type=file]').setInputFiles(importFile);
  await options.getByRole('dialog').waitFor();
  await options.getByRole('dialog').getByRole('button', { name: 'Replace and import' }).click();
  await options.getByText(/Imported 2 workspaces\. Your previous workspaces were replaced\./).waitFor();

  const afterImport = await getStored();
  assert.ok(Array.isArray(afterImport['ws:index']), 'ws:index must still be the index array');
  assert.deepEqual(afterImport['ws:index'].map((s) => s.name).sort(), ['Imported One', 'Imported Two']);
  for (const entry of afterImport['ws:index']) {
    assert.match(entry.id, UUID_RE, `imported id should be a UUID, got ${entry.id}`);
    assert.notEqual(entry.id, 'index');
    assert.ok(afterImport[`ws:${entry.id}`], 'each index entry must have a body');
  }
  assert.ok(afterImport['ws:index'].some((s) => s.id === craftedId && s.name === 'Imported Two'));
  const importedOne = afterImport['ws:index'].find((s) => s.name === 'Imported One');
  assert.equal(importedOne.tabCount, 1);
  assert.deepEqual(Object.keys(afterImport).sort(), ['meta', `ws:${importedOne.id}`, `ws:${craftedId}`, 'ws:index'].sort());
  await options.getByText('2 workspaces · 2 saved tabs').waitFor();
  log('import via file picker replaced data, dropped invalid tabs, regenerated forged "index" id');

  const broken = await options.evaluate(() => chrome.runtime.sendMessage({ type: 'data/import', json: '{not json' }));
  assert.equal(broken.ok, false);
  assert.equal(broken.error.code, 'IMPORT_FAILED');
  const unchanged = await getStored();
  assert.deepEqual(unchanged['ws:index'].map((s) => s.name).sort(), ['Imported One', 'Imported Two']);
  log('malformed import is rejected without touching existing data');

  // ---- Options page: delete everything via UI ------------------------------
  await options.getByRole('button', { name: 'Delete all TabPilot data' }).click();
  await options.getByRole('dialog').getByRole('button', { name: 'Delete everything' }).click();
  await options.getByText('All saved workspaces and settings were deleted.').waitFor();
  await options.getByText('0 workspaces · 0 saved tabs').waitFor();
  const afterClear = await getStored();
  assert.deepEqual(afterClear['ws:index'], []);
  assert.deepEqual(Object.keys(afterClear).sort(), ['meta', 'ws:index']);
  assert.equal(afterClear.meta.settings.badgeEnabled, true);
  log('delete-all button clears workspaces and resets settings to defaults');

  const bad = await options.evaluate(() => chrome.runtime.sendMessage({ type: 'evil/do-things' }));
  assert.equal(bad.ok, false);
  assert.equal(bad.error.code, 'INVALID_PAYLOAD');
  log('background worker rejects unknown message types');
  await options.close();

  // ---- Lazy restore for a large workspace ----------------------------------
  for (let i = 0; i < 8; i += 1) {
    const lazyPage = await context.newPage();
    await lazyPage.goto(`${site}/lazy?i=${i}`);
  }
  await popup.getByRole('button', { name: /Save window/i }).click();
  await popup.locator('#workspace-name').fill('Lazy Session');
  await popup.getByRole('button', { name: 'Save', exact: true }).click();
  await popup.getByRole('heading', { name: 'Lazy Session' }).waitFor();
  const lazyBanner = await popup.getByRole('status').first().innerText();
  const savedCount = Number(/with (\d+) tabs/.exec(lazyBanner)?.[1]);
  assert.ok(savedCount >= 8, `expected at least 8 saved tabs, banner: ${lazyBanner}`);

  const lazyStored = await getStored();
  const lazySummary = lazyStored['ws:index'].find((s) => s.name === 'Lazy Session');
  assert.ok(lazySummary, 'Lazy Session should be in the index');
  const expectedUrls = lazyStored[`ws:${lazySummary.id}`].tabs.map((t) => t.url);

  const idsBeforeLazy = await windowIds();
  await popup.getByRole('button', { name: 'Restore', exact: true }).click();

  const lazyWindow = await poll(
    () => findNewWindow(idsBeforeLazy, savedCount),
    (win) => win != null && win.tabs.length === savedCount,
    15000,
  );
  assert.ok(lazyWindow && lazyWindow.tabs, 'lazy restore should have opened a new window');
  assert.deepEqual(lazyWindow.tabs.map((t) => t.url), expectedUrls);

  const discardedState = await poll(
    () =>
      sw.evaluate(async (wid) => {
        const tabs = (await chrome.tabs.query({ windowId: wid })).sort((a, b) => a.index - b.index);
        return tabs.map((t) => ({ url: t.url, discarded: t.discarded === true, active: t.active === true }));
      }, lazyWindow.id),
    (tabs) => Array.isArray(tabs) && tabs.slice(1).every((t) => t.discarded),
    10000,
  );
  assert.ok(Array.isArray(discardedState), 'should be able to read tabs of the restored window');
  assert.equal(discardedState.length, savedCount);
  assert.equal(discardedState[0].active, true, 'seed tab should be the active one');
  assert.equal(discardedState[0].discarded, false, 'the seed tab must stay loaded');
  const stillLoaded = discardedState.slice(1).filter((t) => !t.discarded);
  assert.equal(
    stillLoaded.length,
    0,
    `all ${savedCount - 1} non-seed tabs should be discarded, still loaded: ${JSON.stringify(stillLoaded)}`,
  );
  log(`lazy restore opened ${savedCount} tabs; seed stays loaded, other ${savedCount - 1} are discarded`);
  await sw.evaluate((id) => chrome.windows.remove(id), lazyWindow.id);
  log('closed the lazy-restored window');

  // ---- Phase 2: full browser restart with the same profile -----------------
  await context.close();
  const relaunched = await launch(headless);
  assert.ok(relaunched, 'browser should relaunch with the same profile');
  context = relaunched.ctx;
  sw = relaunched.worker;
  assert.equal(new URL(sw.url()).host, extensionId, 'extension id should be stable across restarts');

  const afterRestart = await getStored();
  assert.deepEqual(afterRestart['ws:index'].map((s) => s.name), ['Lazy Session']);
  assert.equal(afterRestart['ws:index'][0].tabCount, savedCount);
  popup = await openPopup();
  await popup.getByRole('heading', { name: 'Lazy Session' }).waitFor();
  log('after a full browser restart the saved workspace is still listed');

  // A freshly started service worker must derive the badge from live tabs.
  const r1 = await context.newPage();
  await r1.goto(`${site}/a`);
  const r2 = await context.newPage();
  await r2.goto(`${site}/a?utm_source=after-restart`);
  const restartedBadge = await poll(badgeText, (text) => text === '1', 8000);
  assert.equal(restartedBadge, '1', 'relaunched worker should report the new duplicate on the badge');
  log('relaunched service worker recomputed the badge from live tabs (1 duplicate)');

  const optionsAfterRestart = await context.newPage();
  watch(optionsAfterRestart, 'options');
  await optionsAfterRestart.goto(optionsUrl);
  await optionsAfterRestart.getByText(`1 workspace · ${savedCount} saved tabs`).waitFor();
  log('options page reads persisted workspace stats after the restart');
  await optionsAfterRestart.close();

  // ---- No runtime errors in extension pages --------------------------------
  assert.deepEqual(pageErrors, [], `extension pages logged errors:\n${pageErrors.join('\n')}`);
  log('no console errors or uncaught exceptions in popup or options (both sessions)');

  console.log('\nE2E smoke test passed.');
} finally {
  await context.close().catch(() => {});
  server.close();
  rmSync(profile, { recursive: true, force: true });
}
