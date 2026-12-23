#!/usr/bin/env node
/**
 * Generates the Chrome Web Store listing assets from the real built extension:
 *   store/icon-128.png
 *   store/screenshot-1-workspaces.png    (1280x800)
 *   store/screenshot-2-duplicates.png    (1280x800)
 *   store/screenshot-3-settings.png      (1280x800)
 *   store/promo-small-440x280.png        (440x280)
 *   store/promo-marquee-1400x560.png     (1400x560)
 *
 * The popup and options screenshots are captured from dist/ loaded in Chromium
 * with realistic tabs (requests are fulfilled locally; no network is used), then
 * composed into marketing frames. Re-run after UI changes:
 *   npm run build && npm run store:assets
 */
import {
  copyFileSync,
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  rmSync,
  statSync,
} from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';
import { pngDimensions } from './lib/dist-check.mjs';
import { readPackageVersion } from './lib/version.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DIST = path.join(ROOT, 'dist');
const STORE = path.join(ROOT, 'store');
const TMP = mkdtempSync(path.join(os.tmpdir(), 'tabpilot-store-'));

const version = readPackageVersion(ROOT);
if (!existsSync(path.join(DIST, 'manifest.json'))) {
  throw new Error('dist/manifest.json is missing. Run "npm run build" first.');
}
const manifest = JSON.parse(readFileSync(path.join(DIST, 'manifest.json'), 'utf8'));
if (manifest.version !== version) {
  throw new Error(
    `dist/manifest.json is version ${String(manifest.version)} but package.json is ${version}. Run "npm run build" first.`,
  );
}

const escapeHtml = (text) =>
  text.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;');

// ---- Screenshot data -------------------------------------------------------
// Every URL is fulfilled by a local route handler with a realistic page title,
// so the extension sees genuine https URLs while no network request leaves the
// machine. URLs with different query strings are intentional duplicate groups.
const PAGES = {
  pulls: {
    url: 'https://github.com/acme/tabpilot/pulls',
    title: 'Pull requests · acme/tabpilot · GitHub',
  },
  pullsUtm: {
    url: 'https://github.com/acme/tabpilot/pulls?utm_source=newsletter&utm_medium=email',
    title: 'Pull requests · acme/tabpilot · GitHub',
  },
  figma: {
    url: 'https://www.figma.com/design/tabpilot/design-system',
    title: 'TabPilot – Design System – Figma',
  },
  notion: {
    url: 'https://www.notion.so/acme/product-launch-checklist',
    title: 'Product launch checklist – Notion',
  },
  linear: {
    url: 'https://linear.app/acme/cycle/24',
    title: 'Cycle 24 – Linear',
  },
  cwsPolicies: {
    url: 'https://developer.chrome.com/docs/webstore/program-policies',
    title: 'Chrome Web Store program policies | Chrome for Developers',
  },
  tabsApi: {
    url: 'https://developer.chrome.com/docs/extensions/reference/api/tabs',
    title: 'chrome.tabs | Chrome Extensions',
  },
  tabsApiUtm: {
    url: 'https://developer.chrome.com/docs/extensions/reference/api/tabs?utm_campaign=launch',
    title: 'chrome.tabs | Chrome Extensions',
  },
  serviceWorkers: {
    url: 'https://developer.chrome.com/docs/extensions/develop/concepts/service-workers',
    title: 'Extension service workers | Chrome for Developers',
  },
  mdn: {
    url: 'https://developer.mozilla.org/en-US/docs/Web/API/Window/localStorage',
    title: 'Window: localStorage property - Web APIs | MDN',
  },
  webdev: {
    url: 'https://web.dev/articles/storage-for-the-web',
    title: 'Storage for the web | web.dev',
  },
  hackerNews: {
    url: 'https://news.ycombinator.com/item?id=42123456',
    title: 'Show HN: TabPilot – Save browser windows as workspaces | Hacker News',
  },
  verge: {
    url: 'https://www.theverge.com/tech/local-first-software',
    title: 'Why local-first software is quietly winning - The Verge',
  },
  cssTricks: {
    url: 'https://css-tricks.com/snippets/css/complete-guide-grid/',
    title: 'A Complete Guide to CSS Grid | CSS-Tricks',
  },
  smashing: {
    url: 'https://smashingmagazine.com/2026/03/designing-better-error-messages/',
    title: 'Designing Better Error Messages — Smashing Magazine',
  },
};

const TITLE_BY_LOCATION = new Map();
for (const page of Object.values(PAGES)) {
  const parsed = new URL(page.url);
  TITLE_BY_LOCATION.set(`${parsed.hostname}${parsed.pathname.replace(/\/+$/, '')}`, page.title);
}

// Saved oldest -> newest; the popup lists newest first.
const WORKSPACES_TO_SAVE = [
  {
    name: 'Research Queue',
    pages: [PAGES.serviceWorkers, PAGES.mdn, PAGES.webdev],
  },
  {
    name: 'Weekend Reading',
    pages: [PAGES.hackerNews, PAGES.verge, PAGES.cssTricks, PAGES.smashing],
  },
  {
    name: 'Product Launch',
    pages: [PAGES.pulls, PAGES.figma, PAGES.notion, PAGES.linear, PAGES.cwsPolicies],
  },
];

function dataUri(file, mime = 'image/png') {
  return `data:${mime};base64,${readFileSync(file).toString('base64')}`;
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

let extensionContext;
try {
  // ---- Capture real UI screenshots ----------------------------------------
  mkdirSync(STORE, { recursive: true });
  const profile = path.join(TMP, 'profile');
  mkdirSync(profile, { recursive: true });

  const context = await chromium.launchPersistentContext(profile, {
    channel: 'chromium',
    headless: true,
    viewport: { width: 400, height: 560 },
    deviceScaleFactor: 2,
    acceptDownloads: true,
    args: [
      `--disable-extensions-except=${DIST}`,
      `--load-extension=${DIST}`,
      '--no-first-run',
      '--no-default-browser-check',
    ],
  });
  extensionContext = context;

  let [sw] = context.serviceWorkers();
  if (!sw) sw = await context.waitForEvent('serviceworker', { timeout: 15000 });
  const extensionId = new URL(sw.url()).host;
  const popupUrl = `chrome-extension://${extensionId}/popup.html`;
  const optionsUrl = `chrome-extension://${extensionId}/options.html`;

  await context.route(/^https?:\/\//, async (route) => {
    const url = new URL(route.request().url());
    const key = `${url.hostname}${url.pathname.replace(/\/+$/, '')}`;
    const title = TITLE_BY_LOCATION.get(key) ?? url.hostname;
    await route.fulfill({
      status: 200,
      contentType: 'text/html; charset=utf-8',
      body: `<!doctype html><html><head><meta charset="utf-8"><title>${escapeHtml(title)}</title></head><body style="font-family:system-ui;padding:32px"><h1>${escapeHtml(title)}</h1></body></html>`,
    });
  });

  // Opening one page first keeps the browser alive while the start page closes.
  const firstPage = await context.newPage();
  for (const page of context.pages()) {
    if (page !== firstPage) await page.close();
  }
  await firstPage.close();

  const openPages = async (pages) => {
    const opened = [];
    for (const def of pages) {
      const page = await context.newPage();
      await page.goto(def.url, { waitUntil: 'domcontentloaded' });
      await page.waitForFunction(() => document.title.length > 0);
      opened.push(page);
    }
    return opened;
  };

  const openPopup = async () => {
    const page = await context.newPage();
    await page.goto(popupUrl);
    await page.locator('h1', { hasText: 'TabPilot' }).waitFor();
    return page;
  };

  // Save three realistic workspaces through the real "Save window" flow.
  for (const workspace of WORKSPACES_TO_SAVE) {
    const tabs = await openPages(workspace.pages);
    const popup = await openPopup();
    await popup.getByRole('button', { name: /Save window/i }).click();
    await popup.locator('#workspace-name').fill(workspace.name);
    await popup.getByRole('button', { name: 'Save', exact: true }).click();
    const banner = popup.getByRole('status').first();
    await banner.waitFor({ timeout: 8000 });
    const text = (await banner.innerText()).trim();
    if (!text.startsWith(`Saved “${workspace.name}” with ${workspace.pages.length} tab`)) {
      throw new Error(`Unexpected save banner for ${workspace.name}: ${text}`);
    }
    await popup.close();
    for (const tab of tabs) await tab.close();
  }

  // ---- Raw screenshot 1: Workspaces view (expanded workspace) -------------
  const workTabs = await openPages([PAGES.pulls, PAGES.figma, PAGES.notion, PAGES.linear]);
  let popup = await openPopup();
  await popup.getByRole('heading', { name: 'Product Launch' }).waitFor();
  await popup.getByText(/5 tabs · saved/).first().waitFor();
  await popup.getByRole('button', { name: 'Show tabs in Product Launch' }).click();
  await popup.getByRole('button', { name: 'Hide tabs in Product Launch' }).waitFor();
  await popup.getByText('Pull requests · acme/tabpilot · GitHub').waitFor();
  await popup.getByText('Chrome Web Store program policies').waitFor();
  await sleep(200);
  const rawWorkspaces = path.join(TMP, 'raw-workspaces.png');
  await popup.screenshot({ path: rawWorkspaces });
  await popup.close();
  for (const tab of workTabs) await tab.close();

  // ---- Raw screenshot 2: Duplicates view ----------------------------------
  const liveTabs = await openPages([
    PAGES.pulls,
    PAGES.pullsUtm,
    PAGES.tabsApi,
    PAGES.tabsApiUtm,
    PAGES.serviceWorkers,
    PAGES.figma,
    PAGES.linear,
  ]);
  popup = await openPopup();
  await popup.getByRole('tab', { name: /Duplicates/ }).click();
  await popup.getByText(/redundant tabs? in 2 groups/).waitFor({ timeout: 8000 });
  await sleep(250);
  const rawDuplicates = path.join(TMP, 'raw-duplicates.png');
  await popup.screenshot({ path: rawDuplicates });
  await popup.close();
  for (const tab of liveTabs) await tab.close();

  // ---- Raw screenshot 3: Options / settings page ---------------------------
  const options = await context.newPage();
  await options.setViewportSize({ width: 860, height: 920 });
  await options.goto(optionsUrl);
  await options.getByText('TabPilot settings').waitFor();
  await options.getByText('3 workspaces · 12 saved tabs').waitFor({ timeout: 8000 });
  await options.getByText('Show duplicate count on the toolbar badge').waitFor();
  await sleep(250);
  const rawSettings = path.join(TMP, 'raw-settings.png');
  await options.screenshot({ path: rawSettings });
  await options.close();

  await context.close();
  extensionContext = undefined;

  // ---- Compose marketing frames -------------------------------------------
  const iconDataUri = dataUri(path.join(DIST, 'icons', 'icon128.png'));
  const workspacesShot = dataUri(rawWorkspaces);
  const duplicatesShot = dataUri(rawDuplicates);
  const settingsShot = dataUri(rawSettings);

  const browser = await chromium.launch({ channel: 'chromium', headless: true });
  try {
    const render = async ({ width, height, html, outPath }) => {
      const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1 });
      await page.setContent(html, { waitUntil: 'load' });
      await page.evaluate(() => document.fonts.ready);
      await page.screenshot({ path: outPath });
      await page.close();
    };

    const WIDE_CSS = `
      * { box-sizing: border-box; }
      html, body { margin: 0; padding: 0; overflow: hidden; }
      body {
        width: 1280px; height: 800px; color: #0b1220;
        font-family: "Segoe UI Variable Display", "Segoe UI", system-ui, -apple-system, "Helvetica Neue", Arial, sans-serif;
        background:
          radial-gradient(900px 620px at 86% 8%, rgba(124, 58, 237, 0.17), transparent 62%),
          radial-gradient(820px 620px at 4% 96%, rgba(79, 70, 229, 0.15), transparent 62%),
          linear-gradient(180deg, #fcfdff 0%, #f1f4fb 100%);
      }
      .frame { position: relative; width: 1280px; height: 800px; overflow: hidden; }
      .dots {
        position: absolute; inset: 0;
        background-image: radial-gradient(rgba(100, 116, 139, 0.24) 1px, transparent 1px);
        background-size: 26px 26px;
        -webkit-mask-image: linear-gradient(180deg, rgba(0,0,0,0.6), rgba(0,0,0,0.18) 55%, transparent 90%);
        mask-image: linear-gradient(180deg, rgba(0,0,0,0.6), rgba(0,0,0,0.18) 55%, transparent 90%);
      }
      .glow { position: absolute; border-radius: 999px; filter: blur(10px); opacity: 0.6; }
      .glow.a { width: 360px; height: 360px; right: 430px; top: -150px; background: radial-gradient(circle, rgba(167, 139, 250, 0.5), transparent 70%); }
      .glow.b { width: 460px; height: 460px; right: -120px; bottom: -220px; background: radial-gradient(circle, rgba(99, 102, 241, 0.45), transparent 70%); }
      .copy { position: absolute; left: 84px; top: 50%; transform: translateY(-50%); width: 500px; z-index: 2; }
      .eyebrow {
        display: inline-flex; align-items: center; gap: 10px; padding: 6px 15px 6px 7px;
        border-radius: 999px; background: rgba(255, 255, 255, 0.86); border: 1px solid rgba(15, 23, 42, 0.08);
        box-shadow: 0 1px 2px rgba(15, 23, 42, 0.06); font-size: 12px; font-weight: 700;
        letter-spacing: 0.13em; color: #4338ca; text-transform: uppercase;
      }
      .eyebrow img { width: 26px; height: 26px; border-radius: 7px; }
      h1 { margin: 22px 0 0; font-size: 56px; line-height: 1.05; letter-spacing: -0.035em; font-weight: 760; }
      h1 em {
        font-style: normal; background: linear-gradient(100deg, #4f46e5 0%, #7c3aed 75%);
        -webkit-background-clip: text; background-clip: text; color: transparent;
      }
      .sub { margin: 20px 0 0; font-size: 20px; line-height: 1.5; color: #475569; max-width: 470px; }
      ul.features { margin: 30px 0 0; padding: 0; list-style: none; display: grid; gap: 13px; }
      li { display: flex; align-items: center; gap: 12px; font-size: 16.5px; color: #1e293b; font-weight: 500; }
      .tick {
        width: 24px; height: 24px; border-radius: 999px; display: inline-flex; align-items: center;
        justify-content: center; flex: none; color: #fff; font-size: 13px; font-weight: 800;
        background: linear-gradient(135deg, #4f46e5, #7c3aed); box-shadow: 0 4px 10px -2px rgba(79, 70, 229, 0.55);
      }
      .stage { position: absolute; top: 50%; transform: translateY(-50%); z-index: 1; }
      .shot {
        background: #fff; border-radius: 22px; overflow: hidden; border: 1px solid rgba(15, 23, 42, 0.1);
        box-shadow: 0 42px 84px -26px rgba(15, 23, 42, 0.4), 0 26px 52px -30px rgba(79, 70, 229, 0.5);
      }
      .shot img { display: block; height: 100%; width: auto; }
      .popup-shot { height: 700px; }
      .stage.popup { right: 78px; }
      .compact .copy { width: 432px; left: 78px; }
      .compact h1 { font-size: 47px; }
      .compact .sub { font-size: 18.5px; max-width: 430px; }
      .compact ul.features { margin-top: 24px; gap: 11px; }
      .compact li { font-size: 15.5px; }
      .options-shot { height: 660px; }
      .stage.options { right: 66px; }
    `;

    const wideFrame = ({ eyebrow, title, sub, features, shot, stageClass, shotClass, extraClass = '' }) => `<!doctype html>
      <html><head><meta charset="utf-8"><style>${WIDE_CSS}</style></head>
      <body><div class="frame ${extraClass}">
        <div class="glow a"></div><div class="glow b"></div><div class="dots"></div>
        <div class="copy">
          <div class="eyebrow"><img src="${iconDataUri}" alt=""><span>${eyebrow}</span></div>
          <h1>${title}</h1>
          <p class="sub">${sub}</p>
          <ul class="features">${features.map((f) => `<li><span class="tick">✓</span>${f}</li>`).join('')}</ul>
        </div>
        <div class="stage ${stageClass}"><div class="shot ${shotClass}"><img src="${shot}" alt=""></div></div>
      </div></body></html>`;

    const screenshots = [
      {
        out: 'screenshot-1-workspaces.png',
        html: wideFrame({
          eyebrow: 'TabPilot · Chrome Extension',
          title: 'Save any window.<br><em>Restore it in one click.</em>',
          sub: 'Turn a whole browser window into a named workspace, find it instantly, and bring every tab back in order.',
          features: [
            'Save every open tab as a named workspace',
            'Search names, tab titles and URLs',
            'Restore into a new window or the current one',
          ],
          shot: workspacesShot,
          stageClass: 'popup',
          shotClass: 'popup-shot',
        }),
      },
      {
        out: 'screenshot-2-duplicates.png',
        html: wideFrame({
          eyebrow: 'TabPilot · Duplicate Tabs',
          title: 'Close duplicate tabs.<br><em>Keep the right one.</em>',
          sub: 'TabPilot spots the same page across your windows — even with tracking parameters — and lets you choose what to close.',
          features: [
            'Ignores common tracking parameters like utm_*',
            'You decide exactly which tabs are closed',
            'Pinned and surviving tabs stay safe by default',
          ],
          shot: duplicatesShot,
          stageClass: 'popup',
          shotClass: 'popup-shot',
        }),
      },
      {
        out: 'screenshot-3-settings.png',
        html: wideFrame({
          eyebrow: 'TabPilot · Private by Design',
          title: 'Local-only.<br><em>No accounts, no tracking.</em>',
          sub: 'Everything stays in your browser profile. Back up and move workspaces with plain JSON export and import.',
          features: [
            'No analytics, no ads, no network requests',
            'Only two permissions: storage and tabs',
            'Export and import workspaces whenever you like',
          ],
          shot: settingsShot,
          stageClass: 'options',
          shotClass: 'options-shot',
          extraClass: 'compact',
        }),
      },
    ];

    for (const screenshot of screenshots) {
      await render({
        width: 1280,
        height: 800,
        html: screenshot.html,
        outPath: path.join(STORE, screenshot.out),
      });
    }

    // ---- Promo marquee (1400x560) -----------------------------------------
    const marqueeHtml = `<!doctype html>
      <html><head><meta charset="utf-8"><style>
        * { box-sizing: border-box; }
        html, body { margin: 0; padding: 0; overflow: hidden; }
        body {
          width: 1400px; height: 560px; color: #0b1220;
          font-family: "Segoe UI Variable Display", "Segoe UI", system-ui, -apple-system, "Helvetica Neue", Arial, sans-serif;
          background:
            radial-gradient(760px 520px at 90% 6%, rgba(124, 58, 237, 0.18), transparent 62%),
            radial-gradient(700px 520px at 0% 100%, rgba(79, 70, 229, 0.15), transparent 62%),
            linear-gradient(180deg, #fcfdff 0%, #f1f4fb 100%);
        }
        .frame { position: relative; width: 1400px; height: 560px; overflow: hidden; }
        .dots {
          position: absolute; inset: 0;
          background-image: radial-gradient(rgba(100, 116, 139, 0.24) 1px, transparent 1px);
          background-size: 24px 24px;
          -webkit-mask-image: linear-gradient(180deg, rgba(0,0,0,0.55), transparent 92%);
          mask-image: linear-gradient(180deg, rgba(0,0,0,0.55), transparent 92%);
        }
        .copy { position: absolute; left: 84px; top: 50%; transform: translateY(-50%); width: 600px; z-index: 2; }
        .eyebrow {
          display: inline-flex; align-items: center; gap: 10px; padding: 6px 15px 6px 7px;
          border-radius: 999px; background: rgba(255, 255, 255, 0.86); border: 1px solid rgba(15, 23, 42, 0.08);
          box-shadow: 0 1px 2px rgba(15, 23, 42, 0.06); font-size: 12px; font-weight: 700;
          letter-spacing: 0.13em; color: #4338ca; text-transform: uppercase;
        }
        .eyebrow img { width: 26px; height: 26px; border-radius: 7px; }
        h1 { margin: 20px 0 0; font-size: 52px; line-height: 1.05; letter-spacing: -0.035em; font-weight: 760; }
        h1 em {
          font-style: normal; background: linear-gradient(100deg, #4f46e5 0%, #7c3aed 75%);
          -webkit-background-clip: text; background-clip: text; color: transparent;
        }
        .sub { margin: 18px 0 0; font-size: 19px; line-height: 1.5; color: #475569; max-width: 540px; }
        ul { margin: 24px 0 0; padding: 0; list-style: none; display: grid; gap: 10px; }
        li { display: flex; align-items: center; gap: 11px; font-size: 15.5px; color: #1e293b; font-weight: 500; }
        .tick {
          width: 22px; height: 22px; border-radius: 999px; display: inline-flex; align-items: center;
          justify-content: center; flex: none; color: #fff; font-size: 12px; font-weight: 800;
          background: linear-gradient(135deg, #4f46e5, #7c3aed); box-shadow: 0 4px 10px -2px rgba(79, 70, 229, 0.55);
        }
        .stage { position: absolute; right: 172px; top: 50%; transform: translateY(-50%); z-index: 1; }
        .shot {
          height: 482px; background: #fff; border-radius: 20px; overflow: hidden;
          border: 1px solid rgba(15, 23, 42, 0.1);
          box-shadow: 0 40px 76px -26px rgba(15, 23, 42, 0.4), 0 24px 48px -28px rgba(79, 70, 229, 0.5);
        }
        .shot img { display: block; height: 100%; width: auto; }
        .ring {
          position: absolute; right: 30px; top: 50%; width: 480px; height: 480px; transform: translateY(-50%);
          border-radius: 999px; border: 1px dashed rgba(99, 102, 241, 0.35);
        }
      </style></head>
      <body><div class="frame">
        <div class="dots"></div><div class="ring"></div>
        <div class="copy">
          <div class="eyebrow"><img src="${iconDataUri}" alt=""><span>TabPilot · Chrome Extension</span></div>
          <h1>Every window,<br><em>one click away.</em></h1>
          <p class="sub">Save browser windows as named workspaces, restore them in order, and close duplicate tabs — all on your device.</p>
          <ul>
            <li><span class="tick">✓</span>Named workspaces with instant search</li>
            <li><span class="tick">✓</span>Duplicate tab finder that respects tracking params</li>
            <li><span class="tick">✓</span>Local-only: no accounts, no analytics, no network</li>
          </ul>
        </div>
        <div class="stage"><div class="shot"><img src="${workspacesShot}" alt=""></div></div>
      </div></body></html>`;

    await render({
      width: 1400,
      height: 560,
      html: marqueeHtml,
      outPath: path.join(STORE, 'promo-marquee-1400x560.png'),
    });

    // ---- Small promo tile (440x280) ----------------------------------------
    const promoHtml = `<!doctype html>
      <html><head><meta charset="utf-8"><style>
        * { box-sizing: border-box; }
        html, body { margin: 0; padding: 0; overflow: hidden; }
        body {
          width: 440px; height: 280px; color: #fff;
          font-family: "Segoe UI Variable Display", "Segoe UI", system-ui, -apple-system, "Helvetica Neue", Arial, sans-serif;
          background:
            radial-gradient(260px 220px at 100% 0%, rgba(196, 181, 253, 0.55), transparent 70%),
            radial-gradient(220px 200px at 0% 100%, rgba(56, 189, 248, 0.35), transparent 70%),
            linear-gradient(135deg, #4338ca 0%, #5b21b6 55%, #6d28d9 100%);
        }
        .frame { position: relative; width: 440px; height: 280px; padding: 24px 26px; overflow: hidden; }
        .dots {
          position: absolute; inset: 0;
          background-image: radial-gradient(rgba(255, 255, 255, 0.22) 1px, transparent 1px);
          background-size: 20px 20px;
          -webkit-mask-image: linear-gradient(160deg, rgba(0,0,0,0.6), transparent 75%);
          mask-image: linear-gradient(160deg, rgba(0,0,0,0.6), transparent 75%);
        }
        .top { position: relative; display: flex; align-items: center; gap: 10px; }
        .top img { width: 38px; height: 38px; border-radius: 10px; box-shadow: 0 6px 16px -6px rgba(0, 0, 0, 0.5); }
        .top span { font-size: 18px; font-weight: 700; letter-spacing: -0.01em; }
        h1 { position: relative; margin: 20px 0 0; font-size: 33px; line-height: 1.06; letter-spacing: -0.03em; font-weight: 760; }
        h1 em { font-style: normal; color: #ddd6fe; }
        p { position: relative; margin: 12px 0 0; font-size: 14.5px; line-height: 1.45; color: rgba(237, 233, 254, 0.92); max-width: 330px; }
        .chips { position: relative; display: flex; gap: 8px; margin-top: 16px; }
        .chips span {
          padding: 5px 10px; border-radius: 999px; font-size: 11.5px; font-weight: 600;
          background: rgba(255, 255, 255, 0.14); border: 1px solid rgba(255, 255, 255, 0.22);
          color: #f5f3ff; backdrop-filter: blur(4px);
        }
      </style></head>
      <body><div class="frame">
        <div class="dots"></div>
        <div class="top"><img src="${iconDataUri}" alt=""><span>TabPilot</span></div>
        <h1>Every window,<br><em>one click away.</em></h1>
        <p>Save tab workspaces. Close duplicate tabs. Local-only.</p>
        <div class="chips"><span>No accounts</span><span>No tracking</span><span>No network</span></div>
      </div></body></html>`;

    await render({
      width: 440,
      height: 280,
      html: promoHtml,
      outPath: path.join(STORE, 'promo-small-440x280.png'),
    });
  } finally {
    await browser.close();
  }

  // ---- Store icon and final verification ----------------------------------
  copyFileSync(path.join(DIST, 'icons', 'icon128.png'), path.join(STORE, 'icon-128.png'));

  const expected = [
    ['icon-128.png', 128, 128],
    ['screenshot-1-workspaces.png', 1280, 800],
    ['screenshot-2-duplicates.png', 1280, 800],
    ['screenshot-3-settings.png', 1280, 800],
    ['promo-small-440x280.png', 440, 280],
    ['promo-marquee-1400x560.png', 1400, 560],
  ];
  console.log(`✓ Store assets generated for TabPilot ${version} in store/`);
  for (const [name, width, height] of expected) {
    const file = path.join(STORE, name);
    const buf = readFileSync(file);
    const dims = pngDimensions(buf);
    if (!dims || dims.width !== width || dims.height !== height) {
      throw new Error(`${name} has wrong dimensions: expected ${width}x${height}, got ${JSON.stringify(dims)}`);
    }
    if (statSync(file).size < (name === 'icon-128.png' ? 500 : 10 * 1024)) {
      throw new Error(`${name} is suspiciously small.`);
    }
    console.log(`  ${name.padEnd(32)} ${String(dims.width).padStart(4)}x${String(dims.height).padEnd(4)}  ${(buf.length / 1024).toFixed(1)} KB`);
  }
} catch (error) {
  console.error(`✗ ${error instanceof Error ? error.message : String(error)}`);
  process.exitCode = 1;
} finally {
  if (extensionContext) await extensionContext.close().catch(() => undefined);
  rmSync(TMP, { recursive: true, force: true });
}
