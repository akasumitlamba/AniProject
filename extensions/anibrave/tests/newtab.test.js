import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync, existsSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {parseCatalog, matchSite, siteLabel} from '../newtab-core.js';

const root = new URL('../', import.meta.url);
const catalog = parseCatalog(JSON.parse(readFileSync(new URL('assets/banner-catalog.json', root), 'utf8')));

test('bundled banner catalogue has a preview for each entry', () => {
  assert(catalog.length > 500);
  for (const entry of catalog) {
    assert(existsSync(fileURLToPath(new URL(`assets/${entry.file}`, root))), entry.file);
  }
});

test('site labels use the product name instead of private or noisy page titles', () => {
  const site = {url: 'https://mail.google.com/', host: 'mail.google.com', title: 'Inbox (38) - person@example.test - Gmail'};
  const entry = matchSite(catalog, site.url, site.title);
  assert.equal(siteLabel(site, entry), 'Gmail');
  assert.equal(siteLabel({host: 'www.example.org', title: 'Personal document title'}, null), 'example.org');
  assert.equal(siteLabel({host: 'web.whatsapp.com'}, {name: 'WhatsApp'}), 'WhatsApp');
});

test('every catalogue wallpaper is visited once before the cycle repeats', async () => {
  const {runInNewContext} = await import('node:vm');
  const wallpapers = JSON.parse(readFileSync(new URL('assets/wallpapers.json', root), 'utf8'));
  const script = readFileSync(new URL('newtab-wallpaper.js', root), 'utf8');
  const saved = new Map();
  const visited = [];
  const document = {documentElement: {dataset: {}, style: {setProperty: (_, value) => visited.push(value)}}};
  const localStorage = {getItem: key => saved.get(key), setItem: (key, value) => saved.set(key, value)};
  for (let i = 0; i <= wallpapers.length; i++) runInNewContext(script, {document, localStorage});
  assert.equal(new Set(visited.slice(0, -1)).size, wallpapers.length);
  assert.equal(visited.at(-1), visited[0]);
  for (const wallpaper of wallpapers) assert(existsSync(new URL(wallpaper.file, root)));
});

test('every bookmark count and width gives complete, even rows', async () => {
  const {pageGrid, showCount} = await import('../newtab-core.js');
  for (const width of [320, 354, 560, 752, 852, 1200, 1360, 1520]) for (const expanded of [false, true]) for (let n = 1; n <= 60; n++) {
    const plan = pageGrid(width, n, 5, expanded), note = JSON.stringify({width, n, expanded, plan});
    assert([2, 4, 6].includes(plan.columns), note);
    assert.equal((plan.shown + plan.open) % plan.columns, 0, note);
    assert(plan.open < plan.columns && plan.topSites % plan.columns === 0, note);
    if (!expanded && n > 12) assert.equal(plan.open, 0, note);
    if (plan.columns > 2) assert(plan.columns % Math.max(1, showCount(plan.columns, 9)) === 0, note);
  }
  assert.equal(pageGrid(1360, 8).columns, 4);
  assert.equal(pageGrid(1360, 8).open, 0);
  assert.equal((5 + pageGrid(1360, 0, 5).topOpen) % 4, 0);
});
