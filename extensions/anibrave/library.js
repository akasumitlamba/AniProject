import {episodeLabel, titleKey} from './core.js';
import {episodeID, isFinished, safeURL} from './continuation-core.js';
import {progressOf} from './newtab-core.js';

const $ = selector => document.querySelector(selector);
const make = (tag, text, className) => {
  const el = document.createElement(tag);
  if (text) el.textContent = text;
  if (className) el.className = className;
  return el;
};
async function request(data) {
  const reply = await chrome.runtime.sendMessage(data);
  if (!reply?.ok) throw Error(reply?.error || 'AniBrave didn’t answer. Reload this page.');
  return reply.value;
}
function status(text, undo) {
  $('#status').textContent = text;
  if (!undo) return;
  const button = make('button', 'Undo');
  button.type = 'button';
  button.onclick = async () => { try { await undo(); status('Restored.'); } catch (error) { status(error.message); } };
  $('#status').append(' ', button);
}
const day = new Intl.DateTimeFormat(undefined, {day: 'numeric', month: 'short', year: 'numeric'});
const open = new Set();

/** One group per show: the last-watched entry plus every stored episode by season. */
function group(history, episodes) {
  const shows = new Map();
  for (const entry of Object.values(history)) if (entry?.title) shows.set(titleKey(entry.title), {last: entry, episodes: new Map([[episodeID(entry), entry]])});
  for (const entry of Object.values(episodes)) {
    if (!entry?.title) continue;
    const key = titleKey(entry.title);
    if (!shows.has(key)) shows.set(key, {last: entry, episodes: new Map()});
    const show = shows.get(key);
    show.episodes.set(episodeID(entry), entry);
    if ((entry.updated || 0) > (show.last.updated || 0)) show.last = entry;
  }
  return [...shows].sort(([, a], [, b]) => (b.last.updated || 0) - (a.last.updated || 0));
}

function episodeLink(entry, showKey) {
  const item = make('li'), link = make('a'), url = safeURL(entry.url), {percent, left} = progressOf(entry);
  const done = isFinished(entry) || entry.completed;
  link.append(make('span', entry.kind === 'movie' ? 'Movie' : `Episode ${entry.episode}`), make('small', done ? 'Finished' : left || entry.host));
  link.style.setProperty('--progress', `${done ? 100 : percent}%`);
  link.title = entry.host || '';
  if (url) {
    link.href = url;
    link.onclick = async event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      try { await request({type: 'openEpisode', key: showKey, id: episodeID(entry)}); } catch { location.assign(url); }
    };
  }
  item.append(link);
  return item;
}

async function render() {
  const {history = {}, episodes = {}} = await chrome.storage.local.get(['history', 'episodes']);
  const all = group(history, episodes), query = titleKey($('#filter').value);
  const shows = all.filter(([key]) => key.includes(query));
  const total = all.reduce((sum, [, show]) => sum + show.episodes.size, 0);
  $('#summary').textContent = all.length ? `${all.length} ${all.length === 1 ? 'show' : 'shows'}, ${total} ${total === 1 ? 'episode' : 'episodes'}` : '';
  const nodes = shows.map(([key, show]) => {
    const box = make('details'), head = make('summary'), body = make('div', '', 'body');
    box.open = open.has(key);
    box.ontoggle = () => { if (box.open) open.add(key); else open.delete(key); };
    const when = make('time', show.last.updated ? day.format(show.last.updated) : '');
    head.append(make('strong', show.last.title), when, make('span', `Last watched: ${episodeLabel(show.last)} on ${show.last.host}`));
    const seasons = new Map();
    for (const entry of show.episodes.values()) seasons.set(entry.season || 1, [...seasons.get(entry.season || 1) || [], entry]);
    for (const [season, entries] of [...seasons].sort(([a], [b]) => a - b)) {
      if (seasons.size > 1 || season > 1) body.append(make('h2', `Season ${season}`));
      const list = make('ul', '', 'episodes');
      list.append(...entries.sort((a, b) => a.episode - b.episode).map(entry => episodeLink(entry, key)));
      body.append(list);
    }
    const forget = make('button', 'Forget this show', 'plain');
    forget.type = 'button';
    forget.onclick = async () => {
      try {
        const removed = await request({type: 'forget', title: show.last.title});
        status(`${show.last.title} forgotten.`, () => request({type: 'restore', data: removed}));
      } catch (error) { status(error.message); }
    };
    body.append(forget);
    box.append(head, body);
    return box;
  });
  $('#shows').replaceChildren(...nodes.length ? nodes : [make('p', query ? 'No anime with that name.' : 'Episodes you watch appear here after about 15 seconds of playback.', 'empty')]);
}

$('#filter').oninput = render;
$('#export').onclick = async () => {
  const all = await chrome.storage.local.get(null);
  const data = {app: 'AniBrave', format: 1, saved: new Date().toISOString(), sites: {}};
  for (const key of ['history', 'episodes', 'seasons', 'titleAliases', 'newtabNames', 'newtabBannerOverrides']) data[key] = all[key] || {};
  for (const [key, value] of Object.entries(all)) if (key.startsWith('site:')) data.sites[key.slice(5)] = value;
  const link = make('a');
  link.href = URL.createObjectURL(new Blob([JSON.stringify(data)], {type: 'application/json'}));
  link.download = `anibrave-backup-${new Date().toISOString().slice(0, 10)}.json`;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 10000);
  status('Backup saved to your downloads.');
};
$('#import').onclick = () => $('#file').click();
$('#file').onchange = async event => {
  const file = event.target.files[0];
  event.target.value = '';
  if (!file) return;
  try {
    let data = null;
    if (file.size <= 60 * 1024 * 1024) try { data = JSON.parse(await file.text()); } catch { /* reported below */ }
    if (data?.app !== 'AniBrave' || data.format !== 1) { status('That isn’t an AniBrave backup file.'); return; }
    const done = await request({type: 'restore', data: {history: data.history, episodes: data.episodes, seasons: data.seasons, titleAliases: data.titleAliases, sites: data.sites}});
    const stored = await chrome.storage.local.get(['newtabNames', 'newtabBannerOverrides']);
    const names = Object.entries(data.newtabNames || {}).filter(([url, name]) => safeURL(url) && typeof name === 'string').map(([url, name]) => [url, name.slice(0, 120)]);
    const banners = Object.entries(data.newtabBannerOverrides || {}).filter(([, value]) => typeof value === 'string' ? value.startsWith('data:image/webp;base64,') : /^images\/[a-z0-9-]+\.(png|webp)$/.test(value?.file || ''));
    await chrome.storage.local.set({newtabNames: {...Object.fromEntries(names), ...stored.newtabNames}, newtabBannerOverrides: {...Object.fromEntries(banners), ...stored.newtabBannerOverrides}});
    status(`Restored ${done.shows} shows and ${done.episodes} episodes. Newer progress in this browser was kept.`);
  } catch (error) { status(error.message); }
};
chrome.storage.onChanged.addListener((changes, area) => { if (area === 'local' && (changes.history || changes.episodes)) render(); });
render();
