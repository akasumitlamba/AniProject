import {episodeLabel} from './core.js';
import {isFinished} from './continuation-core.js';
import {BANNER_STORE, bannerRequest, catalogFromStorage, catalogIsFresh, collectSites, continueRow, destination, flattenBookmarks, imageDecision, matchSite, parseCatalog, pauseAfterStatus, pageGrid, pauseAllows, progressOf, publicUrl, showCount, siteLabel, suggest} from './newtab-core.js';

const $ = selector => document.querySelector(selector);
let statusTimer = 0;
const status = (text, undo) => {
  $('#status').textContent = text;
  clearTimeout(statusTimer);
  statusTimer = setTimeout(() => { $('#status').textContent = ''; }, 10000);
  if (!undo) return;
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = 'Undo';
  button.addEventListener('click', async () => {
    try { await undo(); status('Restored.'); } catch { status('That couldn’t be restored.'); }
  });
  $('#status').append(' ', button);
};
const mark = title => (String(title || '').trim().charAt(0) || '•').toUpperCase();

const artworkKey = entry => `${entry.file}:${entry.sha256}`;
const localArtwork = new Map();
const pageState = {sites: null, catalog: [], artwork: {}, overrides: {}, names: {}, hiddenSites: {}, history: {}, hiddenShows: {}, hideContinue: false};
const incognito = globalThis.chrome?.extension?.inIncognitoContext === true;
const overrideFor = (site, overrides) => overrides[site.url] ?? overrides[site.host];

// A website without a banner gets its own icon on its own colour.
const iconUrl = (url, size = 64) => `/_favicon/?pageUrl=${encodeURIComponent(url)}&size=${size}`;
const iconBytes = async url => (await (await fetch(iconUrl(url))).blob()).text();
let blankIcon = null;
async function siteIcon(site) {
  try {
    blankIcon ||= iconBytes('https://no-such-site.invalid/');
    if (await iconBytes(site.url) === await blankIcon) return null;
    const image = new Image();
    image.alt = '';
    image.className = 'icon';
    image.src = iconUrl(site.url);
    await image.decode();
    return image;
  } catch { return null; }
}
const hue = text => [...text].reduce((sum, letter) => (sum * 31 + letter.charCodeAt(0)) % 360, 7);

async function fill(section, sites, catalog, savedArtwork, overrides, current, open = 0) {
  const list = section.querySelector('.grid');
  const items = await Promise.all(sites.map(async site => {
    const original = matchSite(catalog, site.url, site.title);
    const override = overrideFor(site, overrides);
    const entry = override?.file ? catalog.find(item => item.file === override.file) || original : original;
    site.entry = entry;
    site.hasArtwork = false;
    const title = site.label;
    const item = document.createElement('li');
    const link = document.createElement('a');
    link.href = site.url;
    link.title = title;
    const art = document.createElement('span');
    art.className = 'art';
    const name = document.createElement('span');
    name.className = 'name';
    name.textContent = title;
    const fallback = document.createElement('span');
    fallback.className = 'fallback';
    fallback.setAttribute('aria-hidden', 'true');
    fallback.textContent = mark(title);
    fallback.style.setProperty('--hue', hue(site.host));
    art.append(fallback);
    if (!entry && !override) { const icon = await siteIcon(site); if (icon) fallback.replaceChildren(icon); }
    const custom = typeof override === 'string' && override.startsWith('data:image/webp;base64,') ? override : null;
    if (entry || custom) {
      const saved = entry ? savedArtwork[artworkKey(entry)] : null;
      const bundled = entry && localArtwork.get(entry.file) === entry.sha256;
      const source = custom || (typeof saved === 'string' && saved.startsWith('data:image/webp;base64,')
        ? saved : bundled ? `assets/${entry.file}` : null);
      if (source) {
        const image = new Image();
        image.alt = '';
        image.src = source;
        try {
          await image.decode();
          art.replaceChildren(image);
          site.hasArtwork = true;
        } catch {
          // A corrupt preview keeps its name tile until the verified download is ready.
        }
      }
    }
    link.append(art, name);
    const more = document.createElement('button');
    more.type = 'button';
    more.className = 'more';
    more.setAttribute('aria-label', `Options for ${title}`);
    more.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 12h.01M12 12h.01M18 12h.01"/></svg>';
    more.addEventListener('click', () => openMenu(site, more.getBoundingClientRect()));
    item.addEventListener('contextmenu', event => { event.preventDefault(); openMenu(site, {left: event.clientX, bottom: event.clientY}); });
    if (site.id) makeDraggable(item, link, site);
    item.append(link, more);
    site.art = art;
    return item;
  }));
  if (!current()) return;
  list.replaceChildren(...items, ...Array.from({length: open}, openPlace));
  section.hidden = sites.length === 0;
}

/** An empty place that completes the last row and adds a website. */
function openPlace() {
  const item = document.createElement('li'), button = document.createElement('button');
  button.type = 'button';
  button.className = 'place';
  button.setAttribute('aria-label', 'Add website');
  button.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>';
  button.addEventListener('click', () => $('#add-site').click());
  item.append(button);
  return item;
}

let grid = null;
const expanded = () => localStorage.getItem('anibraveShowAll') === '1';
function measure() {
  // The page is wider than its columns when four tiles are enough, so read the outer space.
  const width = Math.min(1520, document.documentElement.clientWidth - (innerWidth <= 600 ? 36 : innerWidth <= 900 ? 48 : 80));
  grid = pageGrid(width, pageState.sites.bookmarks.length, pageState.sites.topSites.length, expanded());
  document.documentElement.style.setProperty('--columns', grid.columns);
  return grid;
}

async function mapPool(items, limit, task) {
  const queue = items.slice();
  const workers = Array.from({length: Math.min(limit, queue.length)}, async () => {
    while (queue.length) await task(queue.shift());
  });
  await Promise.all(workers);
}

async function storeGet(keys) {
  return chrome.storage.local.get(keys);
}

async function fetchBytes(url, accept) {
  const response = await fetch(url, {
    redirect: 'error',
    credentials: 'omit',
    referrerPolicy: 'no-referrer',
    cache: 'no-store',
    headers: {Accept: accept},
    signal: AbortSignal.timeout(15000)
  });
  if (!response.ok || !response.url.startsWith(BANNER_STORE)) {
    const error = Error('Banner store unavailable');
    error.status = response.status;
    throw error;
  }
  const limit = accept === 'application/json' ? 1024 * 1024 : 4 * 1024 * 1024;
  const reader = response.body.getReader();
  const chunks = [];
  let length = 0;
  try {
    while (true) {
      const {done, value} = await reader.read();
      if (done) break;
      length += value.byteLength;
      if (length > limit) {
        await reader.cancel();
        throw Error('Banner store response too large');
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const bytes = new Uint8Array(length);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return bytes;
}

async function fetchCatalog() {
  const bytes = await fetchBytes(bannerRequest('catalog.json'), 'application/json');
  if (bytes.byteLength > 1024 * 1024) throw Error('Banner catalog too large');
  return parseCatalog(JSON.parse(new TextDecoder().decode(bytes)));
}

async function loadCatalog(storedRaw, bundled, now = Date.now()) {
  const stored = catalogFromStorage(storedRaw.bannerStoreCatalog);
  if ((!stored || !catalogIsFresh(stored, now)) && pauseAllows(storedRaw.bannerStorePause, now)) {
    // Refresh for the next new tab without holding up the current page.
    fetchCatalog().then(entries => chrome.storage.local.set({
      bannerStoreCatalog: {at: now, entries}, bannerStorePause: {until: 0, status: 0}
    })).catch(error => {
      if (error.status) chrome.storage.local.set({bannerStorePause: pauseAfterStatus(error.status, now)}).catch(() => {});
    });
  }
  return stored?.entries || bundled;
}

async function bitmapSize(bytes, type) {
  const bitmap = await createImageBitmap(new Blob([bytes], {type}));
  try { return {width: bitmap.width, height: bitmap.height}; }
  finally { bitmap.close(); }
}

async function loadVerifiedImage(entry) {
  const key = bannerRequest(entry.file, entry.sha256.slice(0, 16));
  let cache = null;
  try { if ('caches' in globalThis) cache = await caches.open('anibrave-banners'); }
  catch { cache = null; }
  const cached = cache ? await cache.match(key).catch(() => null) : null;
  let bytes = cached ? new Uint8Array(await cached.arrayBuffer()) : null;
  let size = null;
  if (bytes) {
    try { size = await bitmapSize(bytes, typeFor(entry.file)); }
    catch { bytes = null; }
  }
  if (!bytes || !(await imageDecision(bytes, entry.sha256, size)).ok) {
    if (cache) await cache.delete(key);
    bytes = await fetchBytes(key, 'image/webp, image/png');
    try { size = await bitmapSize(bytes, typeFor(entry.file)); }
    catch { size = null; }
    if (!(await imageDecision(bytes, entry.sha256, size)).ok) {
      bytes = await fetchBytes(bannerRequest(entry.file, entry.sha256.slice(0, 16), String(Date.now())), 'image/webp, image/png');
      try { size = await bitmapSize(bytes, typeFor(entry.file)); }
      catch { size = null; }
      const decision = await imageDecision(bytes, entry.sha256, size);
      if (!decision.ok) throw Error(decision.reason);
    }
    if (cache) await cache.put(key, new Response(bytes.slice(), {headers: {'Content-Type': typeFor(entry.file)}}));
  }
  return new Blob([bytes], {type: typeFor(entry.file)});
}

function typeFor(file) {
  return file.endsWith('.png') ? 'image/png' : 'image/webp';
}

async function previewData(blob) {
  const bitmap = await createImageBitmap(blob);
  try {
    const canvas = document.createElement('canvas');
    canvas.width = 480;
    canvas.height = Math.round(480 * bitmap.height / bitmap.width);
    canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    return canvas.toDataURL('image/webp', .86);
  } finally {
    bitmap.close();
  }
}

async function paint(sites, savedArtwork) {
  const jobs = sites.filter(site => site.entry && !site.hasArtwork);
  let changed = false;
  await mapPool(jobs, 4, async site => {
    try {
      const entry = site.entry;
      const art = site.art;
      const blob = await loadVerifiedImage(entry);
      const preview = await previewData(blob);
      savedArtwork[artworkKey(entry)] = preview;
      changed = true;
      if (!art.isConnected || site.art !== art) return;
      const image = new Image();
      image.alt = '';
      image.src = preview;
      await image.decode();
      art.replaceChildren(image);
    } catch {
      // Network failures leave a stable site tile in place.
    }
  });
  if (changed) {
    const entries = Object.entries(savedArtwork).slice(-40);
    const bounded = {};
    let total = 0;
    for (const [key, value] of entries.reverse()) {
      if (typeof value !== 'string' || total + value.length > 4_000_000) continue;
      bounded[key] = value;
      total += value.length;
    }
    await chrome.storage.local.set({newtabArtwork: bounded}).catch(() => {});
  }
}

async function go(text) {
  const action = destination(text);
  if (!action) return;
  if (action.type === 'url') {
    location.assign(action.url);
    return;
  }
  try {
    await chrome.search.query({text: action.text, disposition: 'CURRENT_TAB'});
  } catch {
    status('Search needs this browser’s default search engine.');
  }
}

function setupSearch() {
  const input = $('#query'), list = $('#suggestions');
  let options = [], active = -1;
  function close() { options = []; active = -1; list.hidden = true; list.replaceChildren(); input.setAttribute('aria-expanded', 'false'); input.removeAttribute('aria-activedescendant'); }
  function choose(option) { close(); if (option.type === 'show') openShow(option.show); else location.assign(option.site.url); }
  function highlight(next) {
    active = next;
    [...list.children].forEach((item, n) => item.setAttribute('aria-selected', String(n === active)));
    if (active < 0) input.removeAttribute('aria-activedescendant'); else input.setAttribute('aria-activedescendant', `suggestion-${active}`);
  }
  input.addEventListener('input', () => {
    if (!pageState.sites) return;
    options = suggest(input.value, [...pageState.sites.bookmarks, ...pageState.sites.topSites], (pageState.hideContinue ? [] : Object.values(pageState.history)).filter(show => publicUrl(show.url)));
    active = -1;
    list.replaceChildren(...options.map((option, n) => {
      const item = document.createElement('li');
      item.id = `suggestion-${n}`;
      item.setAttribute('role', 'option');
      item.setAttribute('aria-selected', 'false');
      const name = document.createElement('span'), detail = document.createElement('small');
      name.textContent = option.label;
      detail.textContent = option.type === 'show' ? episodeLabel(option.show) : option.site.host;
      item.append(name, detail);
      // Keep focus in the field so the click lands before it blurs.
      item.addEventListener('pointerdown', event => event.preventDefault());
      item.addEventListener('click', () => choose(option));
      return item;
    }));
    list.hidden = !options.length;
    input.setAttribute('aria-expanded', String(options.length > 0));
  });
  input.addEventListener('keydown', event => {
    if (event.key === 'Escape' && options.length) { event.preventDefault(); close(); return; }
    if (!options.length || !['ArrowDown', 'ArrowUp'].includes(event.key)) return;
    event.preventDefault();
    const total = options.length + 1;
    highlight((active + 1 + (event.key === 'ArrowDown' ? 1 : -1) + total) % total - 1);
  });
  input.addEventListener('blur', close);
  $('#search').addEventListener('submit', event => {
    event.preventDefault();
    if (active >= 0) { choose(options[active]); return; }
    close();
    go(input.value);
  });
}

async function openShow(show) {
  const reply = await chrome.runtime.sendMessage({type: 'openEpisode', key: show.key}).catch(() => null);
  if (!reply?.ok) location.assign(show.url);
}

function renderShows() {
  const shows = incognito || pageState.hideContinue ? [] : continueRow(pageState.history, pageState.hiddenShows, 3);
  shows.length = showCount(measure().columns, shows.length);
  document.documentElement.style.setProperty('--shows', grid.columns === 2 ? 1 : shows.length || 1);
  $('#continue').hidden = !shows.length;
  $('#continue .shows').replaceChildren(...shows.map(show => {
    const item = document.createElement('li'), link = document.createElement('a');
    const finished = isFinished(show), {percent, left} = progressOf(show);
    link.href = show.url;
    link.addEventListener('click', event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      openShow(show);
    });
    const title = document.createElement('strong'), detail = document.createElement('span'), site = document.createElement('small');
    title.textContent = show.title;
    detail.textContent = [episodeLabel(show), finished ? 'Finished' : left].filter(Boolean).join(' · ');
    site.textContent = matchSite(pageState.catalog, show.url)?.name || show.host;
    const bar = document.createElement('span');
    bar.className = 'progress';
    bar.style.setProperty('--progress', `${finished ? 100 : percent}%`);
    link.append(title, detail, site, bar);
    const hide = document.createElement('button');
    hide.type = 'button';
    hide.className = 'hide';
    hide.textContent = '×';
    hide.setAttribute('aria-label', `Hide ${show.title}`);
    hide.title = 'Hide until the next episode';
    hide.addEventListener('click', async () => {
      const before = pageState.hiddenShows;
      const save = async value => { await chrome.storage.local.set({newtabHiddenShows: value}); pageState.hiddenShows = value; renderShows(); };
      await save({...before, [show.key]: `${show.season || 1}|${show.episode}`});
      status(`${show.title} hidden. It stays in your history.`, () => save(before));
    });
    item.append(link, hide);
    return item;
  }));
}

async function showContinue(show) {
  await chrome.storage.local.set({newtabHideContinue: !show});
  pageState.hideContinue = !show;
  renderShows();
}
function setupContinue() {
  const toggle = $('#show-continue');
  $('#customise').addEventListener('click', () => { toggle.checked = !pageState.hideContinue; });
  toggle.addEventListener('change', () => showContinue(toggle.checked).catch(() => { toggle.checked = !pageState.hideContinue; }));
  $('#hide-continue').addEventListener('click', async () => {
    try {
      await showContinue(false);
      status('Continue watching is hidden. Turn it back on from Customise home screen.', () => showContinue(true));
    } catch { status('That couldn’t be saved.'); }
  });
}

async function readSites() {
  const [tree, topSites] = await Promise.all([
    chrome.bookmarks.getTree().catch(() => []),
    incognito ? [] : chrome.topSites.get().catch(() => [])
  ]);
  pageState.sites = collectSites(flattenBookmarks(tree), topSites, {hidden: pageState.hiddenSites});
}

const record = value => value && typeof value === 'object' && !Array.isArray(value) ? value : {};
async function start() {
  if (!globalThis.chrome?.bookmarks || !chrome.storage?.local) return;
  const [storedRaw, bundled] = await Promise.all([
    storeGet(['bannerStoreCatalog', 'bannerStorePause', 'newtabArtwork', 'newtabBannerOverrides', 'newtabNames', 'newtabHiddenSites', 'newtabHiddenShows', 'newtabHideContinue', 'history']).catch(() => ({})),
    fetch('assets/banner-catalog.json').then(response => response.json()).then(parseCatalog).catch(() => [])
  ]);
  for (const entry of bundled) localArtwork.set(entry.file, entry.sha256);
  pageState.catalog = await loadCatalog(storedRaw, bundled);
  pageState.artwork = record(storedRaw.newtabArtwork);
  pageState.overrides = record(storedRaw.newtabBannerOverrides);
  pageState.names = record(storedRaw.newtabNames);
  pageState.hiddenSites = record(storedRaw.newtabHiddenSites);
  pageState.hiddenShows = record(storedRaw.newtabHiddenShows);
  pageState.history = record(storedRaw.history);
  pageState.hideContinue = storedRaw.newtabHideContinue === true;
  await readSites();
  renderShows();
  setupSearch();
  await renderSites();
  setupEditor();
  setupAddSite();
  setupRename();
  setupMenu();
  setupContinue();
  watchChanges();
}

let renderCount = 0;
async function renderSites() {
  const {sites, catalog, artwork, overrides, names} = pageState, turn = ++renderCount, current = () => turn === renderCount;
  for (const site of [...sites.bookmarks, ...sites.topSites]) site.label = siteLabel(site, matchSite(catalog, site.url, site.title), names);
  const before = grid?.columns, plan = measure();
  if (before !== plan.columns) renderShows();
  const visible = sites.bookmarks.slice(0, plan.shown), visited = sites.topSites.slice(0, plan.topSites);
  $('#show-all').hidden = !plan.more;
  $('#show-all').textContent = expanded() ? 'Show fewer' : `Show all ${sites.bookmarks.length}`;
  await Promise.all([
    fill($('#bookmarks'), visible, catalog, artwork, overrides, current, plan.open),
    fill($('#top-sites'), visited, catalog, artwork, overrides, current, plan.topOpen)
  ]);
  if (!current()) return;
  const shown = [...visible, ...visited];
  $('#empty').hidden = shown.length > 0;
  $('.sites').setAttribute('aria-busy', 'false');
  // Cached and bundled images are already in place. Fetch only new or changed artwork.
  paint(shown, artwork).catch(() => {});
}

async function refreshSites() { await readSites(); await renderSites(); }

/** Open tabs follow bookmark changes and episodes watched elsewhere. */
function watchChanges() {
  let timer = 0;
  const later = () => { clearTimeout(timer); timer = setTimeout(() => { refreshSites().catch(() => {}); }, 200); };
  for (const name of ['onCreated', 'onRemoved', 'onChanged', 'onMoved', 'onChildrenReordered']) chrome.bookmarks[name]?.addListener(later);
  chrome.storage.onChanged.addListener((changes, area) => {
    if (area !== 'local') return;
    if (changes.history || changes.newtabHiddenShows || changes.newtabHideContinue) {
      if (changes.newtabHideContinue) pageState.hideContinue = changes.newtabHideContinue.newValue === true;
      if (changes.history) pageState.history = record(changes.history.newValue);
      if (changes.newtabHiddenShows) pageState.hiddenShows = record(changes.newtabHiddenShows.newValue);
      renderShows();
    }
  });
  $('#show-all').addEventListener('click', () => {
    localStorage.setItem('anibraveShowAll', expanded() ? '0' : '1');
    renderSites();
  });
}

addEventListener('resize', () => {
  if (!grid) return;
  const before = JSON.stringify(grid);
  if (JSON.stringify(measure()) !== before) { renderShows(); renderSites(); }
});

let dragged = null;
function makeDraggable(item, link, site) {
  link.draggable = true;
  link.addEventListener('dragstart', event => {
    dragged = site;
    event.dataTransfer.effectAllowed = 'move';
    item.classList.add('dragging');
  });
  link.addEventListener('dragend', () => { dragged = null; item.classList.remove('dragging'); });
  const after = event => { const box = item.getBoundingClientRect(); return event.clientX > box.left + box.width / 2; };
  item.addEventListener('dragover', event => {
    if (!dragged || dragged === site) return;
    event.preventDefault();
    item.dataset.drop = after(event) ? 'after' : 'before';
  });
  item.addEventListener('dragleave', () => { delete item.dataset.drop; });
  item.addEventListener('drop', async event => {
    if (!dragged || dragged === site) return;
    event.preventDefault();
    delete item.dataset.drop;
    const moving = dragged;
    try {
      const [target] = await chrome.bookmarks.get(site.id);
      await chrome.bookmarks.move(moving.id, {parentId: target.parentId, index: target.index + (after(event) ? 1 : 0)});
      await refreshSites();
    } catch { status('That bookmark couldn’t be moved.'); }
  });
}

let menuSite = null, editBanner = () => {}, renameSite = () => {};
function openMenu(site, at) {
  const menu = $('#tile-menu');
  menuSite = site;
  menu.querySelector('[data-action="remove"]').textContent = site.id ? 'Remove bookmark' : 'Hide from top sites';
  menu.showPopover();
  menu.style.left = `${Math.max(8, Math.min(at.left, innerWidth - menu.offsetWidth - 8))}px`;
  menu.style.top = `${Math.max(8, Math.min(at.bottom + 4, innerHeight - menu.offsetHeight - 8))}px`;
  menu.querySelector('button').focus();
}
function setupMenu() {
  const menu = $('#tile-menu');
  menu.addEventListener('keydown', event => {
    if (!['ArrowDown', 'ArrowUp'].includes(event.key)) return;
    event.preventDefault();
    const buttons = [...menu.children];
    buttons[(buttons.indexOf(document.activeElement) + (event.key === 'ArrowDown' ? 1 : -1) + buttons.length) % buttons.length].focus();
  });
  menu.addEventListener('click', async event => {
    const action = event.target.closest('button')?.dataset.action, site = menuSite;
    if (!action || !site) return;
    menu.hidePopover();
    if (action === 'tab') chrome.tabs.create({url: site.url, active: false});
    if (action === 'rename') renameSite(site);
    if (action === 'banner') editBanner(site);
    if (action === 'remove') {
      try {
        if (site.id) {
          const [node] = await chrome.bookmarks.get(site.id);
          await chrome.bookmarks.remove(site.id);
          await refreshSites();
          status(`${site.label} removed from bookmarks.`, async () => {
            await chrome.bookmarks.create({parentId: node.parentId, index: node.index, title: node.title, url: node.url});
            await refreshSites();
          });
        } else {
          const before = pageState.hiddenSites;
          const save = async value => { await chrome.storage.local.set({newtabHiddenSites: value}); pageState.hiddenSites = value; await refreshSites(); };
          await save({...before, [site.host]: true});
          status(`${site.label} hidden.`, () => save(before));
        }
      } catch { status('That couldn’t be removed.'); }
    }
  });
}

async function saveName(url, name) {
  const next = {...pageState.names};
  if (name) next[url] = name; else delete next[url];
  await chrome.storage.local.set({newtabNames: next});
  pageState.names = next;
}
function setupRename() {
  const dialog = $('#rename-dialog'), input = $('#rename-name');
  let site = null;
  renameSite = next => { site = next; input.value = site.label; dialog.showModal(); input.select(); };
  dialog.querySelector('.close').addEventListener('click', () => dialog.close());
  $('#rename-form').addEventListener('submit', async event => {
    event.preventDefault();
    try { await saveName(site.url, input.value.trim()); await renderSites(); dialog.close(); } catch { status('That name couldn’t be saved.'); dialog.close(); }
  });
}

/** Fit a chosen picture to a canvas, covering it. */
async function fitPicture(file, width, height, quality) {
  const bitmap = await createImageBitmap(file);
  try {
    const canvas = document.createElement('canvas');
    canvas.width = width; canvas.height = height;
    const scale = Math.max(width / bitmap.width, height / bitmap.height), w = width / scale, h = height / scale;
    canvas.getContext('2d').drawImage(bitmap, (bitmap.width - w) / 2, (bitmap.height - h) / 2, w, h, 0, 0, width, height);
    return canvas.toDataURL('image/webp', quality);
  } finally { bitmap.close(); }
}

function setupEditor() {
  const dialog = $('#banner-editor');
  const picker = $('#edit-site');
  const allSites = () => [...pageState.sites.bookmarks, ...pageState.sites.topSites];
  const editorStatus = text => { $('#editor-status').textContent = text; };
  function populateSites() {
    picker.replaceChildren();
    for (const site of allSites()) {
      const option = document.createElement('option');
      option.value = site.url;
      option.textContent = site.label;
      picker.append(option);
    }
  }
  const selected = () => allSites().find(site => site.url === picker.value);
  function preview() {
    const current = selected()?.art?.querySelector('img:not(.icon)');
    const image = $('#edit-preview');
    image.hidden = !current;
    if (current) image.src = current.src;
    editorStatus('');
  }
  let saving = Promise.resolve();
  function save(value) {
    const site = selected();
    if (!site) return Promise.resolve();
    saving = saving.then(async () => {
      const next = {...pageState.overrides};
      if (value) next[site.url] = value;
      else { delete next[site.url]; delete next[site.host]; }
      try {
        await chrome.storage.local.set({newtabBannerOverrides: next});
        pageState.overrides = next;
        await renderSites();
        preview();
        editorStatus('Banner saved.');
      } catch {
        editorStatus('Couldn’t save that image. Try a smaller picture.');
      }
    });
    return saving;
  }
  function results() {
    const query = $('#banner-search').value.trim().toLowerCase();
    const entries = pageState.catalog.filter(entry => !query || [entry.name, ...entry.aliases].some(name => name.toLowerCase().includes(query))).slice(0, 18);
    $('#banner-results').replaceChildren();
    for (const entry of entries) {
      const button = document.createElement('button');
      button.type = 'button';
      const image = new Image();
      image.alt = '';
      image.loading = 'lazy';
      image.src = localArtwork.get(entry.file) === entry.sha256
        ? `assets/${entry.file}` : BANNER_STORE + entry.file;
      const name = document.createElement('span');
      name.textContent = entry.name;
      button.append(image, name);
      button.addEventListener('click', () => save({file: entry.file}));
      $('#banner-results').append(button);
    }
  }
  editBanner = site => {
    if (!allSites().length) { status('Save a bookmark first to choose its banner.'); return; }
    populateSites();
    if (site) picker.value = site.url;
    preview();
    results();
    dialog.showModal();
  };
  $('#edit-banners').addEventListener('click', () => { $('#wallpaper-editor').close(); editBanner(); });
  $('#close-editor').addEventListener('click', () => dialog.close());
  picker.addEventListener('change', preview);
  $('#banner-search').addEventListener('input', results);
  $('#reset-banner').addEventListener('click', () => save(null));
  $('#choose-image').addEventListener('click', () => $('#banner-file').click());
  $('#banner-file').addEventListener('change', async event => {
    const file = event.target.files[0];
    if (!file) return;
    if (file.size > 12 * 1024 * 1024) { editorStatus('Choose an image under 12 MB.'); return; }
    try {
      await save(await fitPicture(file, 800, 494, .9));
    } catch {
      editorStatus('That image couldn’t open. Choose a PNG, JPEG or WebP.');
    } finally {
      event.target.value = '';
    }
  });
  $('#copy-prompt').addEventListener('click', async () => {
    const site = selected();
    if (!site) return;
    const prompt = `Create one landscape 1.62:1 launcher banner for ${site.label} (${site.host}). Use the genuine official logo as a reference, a full-bleed brand-colour background, generous safe margins and a clear, readable name. Preserve the logo's proportions and colours. Keep the design clean at small sizes. No outer border, rounded corners, watermark or extra slogans. Output a high-quality PNG or WebP. Attach the official app icon as a reference.`;
    try {
      await navigator.clipboard.writeText(prompt);
      editorStatus('Image prompt copied. Paste it into your image tool with the official icon.');
    } catch {
      editorStatus('Clipboard access failed. Keep this tab active and try again.');
    }
  });
}

function setupAddSite() {
  const dialog = $('#add-site-dialog');
  const form = $('#add-site-form');
  const message = $('#add-site-status');
  const submit = $('#save-site');
  $('#add-site').disabled = false;
  $('#add-site').addEventListener('click', () => {
    form.reset();
    message.textContent = '';
    dialog.showModal();
  });
  $('#close-add-site').addEventListener('click', () => dialog.close());
  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (submit.disabled) return;
    const title = $('#site-name').value.trim();
    const action = destination($('#site-address').value);
    if (!title || action?.type !== 'url') {
      message.textContent = 'Enter a name and a valid website address, such as example.com.';
      return;
    }
    submit.disabled = true;
    let saved = false;
    try {
      const existing = await chrome.bookmarks.search({url: action.url});
      if (existing.length) {
        message.textContent = 'That address is already bookmarked.';
        return;
      }
      const tree = await chrome.bookmarks.getTree();
      const bar = tree[0]?.children?.find(folder => folder.folderType === 'bookmarks-bar') || tree[0]?.children?.[0];
      const bookmark = {title, url: action.url, index: 0};
      if (bar?.id) bookmark.parentId = bar.id;
      await chrome.bookmarks.create(bookmark);
      saved = true;
      await saveName(publicUrl(action.url), title);
      await refreshSites();
      dialog.close();
      status(`${title} added to bookmarks.`);
    } catch {
      if (saved) {
        dialog.close();
        status('Bookmark saved. Open a new tab to see it.');
      } else {
        message.textContent = 'Couldn’t save the bookmark. Try again.';
      }
    } finally {
      submit.disabled = false;
    }
  });
}

function setupWallpaper() {
  const papers = globalThis.AniWallpaper, dialog = $('#wallpaper-editor'), mode = $('#wallpaper-mode');
  const say = text => { $('#wallpaper-status').textContent = text; };
  function credit() {
    const {wallpaperName, wallpaperSource} = document.documentElement.dataset, link = $('#wallpaper-link');
    link.textContent = wallpaperName || 'Wallpapers';
    if (wallpaperSource) link.href = 'https://github.com/akasumitlamba/AniProject/blob/main/banners/wallpapers/' + wallpaperSource;
    else link.removeAttribute('href');
  }
  credit();
  // Keep the gallery's last row complete too.
  $('#wallpaper-results').style.setProperty('--across', [4, 3, 5].find(n => papers.list.length % n === 0) || 4);
  $('#next-wallpaper').addEventListener('click', () => { if (papers.mode() === 'own') { papers.setMode('keep'); mode.value = 'keep'; } papers.next(); credit(); });
  $('#customise').addEventListener('click', () => {
    const own = papers.mode() === 'own';
    mode.querySelector('[value="own"]').hidden = !own;
    mode.value = papers.mode();
    say('');
    if (!$('#wallpaper-results').childElementCount) $('#wallpaper-results').append(...papers.list.map((paper, n) => {
      const button = document.createElement('button'), image = new Image(), name = document.createElement('span');
      button.type = 'button';
      image.alt = ''; image.loading = 'lazy'; image.decoding = 'async'; image.src = paper.file;
      name.textContent = paper.name;
      button.append(image, name);
      button.addEventListener('click', () => { papers.pick(n); papers.setMode('keep'); mode.value = 'keep'; credit(); say(`${paper.name} will stay until you change it.`); });
      return button;
    }));
    dialog.showModal();
  });
  dialog.querySelector('.close').addEventListener('click', () => dialog.close());
  mode.addEventListener('change', () => { papers.setMode(mode.value); say('Saved.'); });
  $('#own-wallpaper').addEventListener('click', () => $('#wallpaper-file').click());
  $('#wallpaper-file').addEventListener('change', async event => {
    const file = event.target.files[0];
    if (!file) return;
    try {
      let saved = false;
      // Page storage is small, so step the quality down until the picture fits.
      for (const quality of [.85, .7, .5]) if (papers.useOwn(await fitPicture(file, 1920, 1080, quality))) { saved = true; break; }
      if (!saved) { say('That picture is too detailed to save. Try another one.'); return; }
      mode.querySelector('[value="own"]').hidden = false;
      mode.value = 'own';
      credit();
      say('Your picture is set.');
    } catch { say('That image couldn’t open. Choose a PNG, JPEG or WebP.'); }
    finally { event.target.value = ''; }
  });
}
setupWallpaper();

start().catch(() => {
  $('.sites').setAttribute('aria-busy', 'false');
  status('Your sites couldn’t load. Open a new tab to try again.');
});
