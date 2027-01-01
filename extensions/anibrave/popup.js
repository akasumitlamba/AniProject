import {episodeLabel, formatSpeed, normalizeSpeed, sameName, titleKey} from './core.js';
import {isFinished} from './continuation-core.js';

const $ = selector => document.querySelector(selector);
let tabId, state, editingKey = null, correcting = null;

async function request(data) {
  const reply = await chrome.runtime.sendMessage({...data, tabId});
  if (!reply.ok) throw Error(reply.error);
  return reply.value;
}
function status(text, action) {
  $('#status').textContent = text;
  if (!action) return;
  const button = document.createElement('button');
  button.className = 'text';
  button.textContent = action.label;
  button.onclick = action.run;
  $('#status').append(' ', button);
}
const attempt = task => async event => {
  try { await task(event); } catch (error) { status(error.message); }
};

function renderSettings(next) {
  const stamp = Number(next.speedUpdated) || 0, current = Number(state.settings?.speedUpdated) || 0;
  if (stamp && current && stamp < current) return;
  const speed = normalizeSpeed(next.speed) ?? 1;
  state.settings = {...state.settings, ...next, speed, speedUpdated: stamp || current};
  $('#rate').textContent = formatSpeed(speed);
  $('#mode').value = state.settings.mode;
  $('#decrease').disabled = speed <= .25;
  $('#increase').disabled = speed >= 5;
  for (const button of document.querySelectorAll('.presets button')) button.setAttribute('aria-pressed', String(Number(button.dataset.speed) === speed));
}

function openForm(entry) {
  $('#manual').hidden = false;
  $('#memory > details').open = true;
  $('#title').value = entry?.title || '';
  $('#season').value = entry?.season || 1;
  $('#episode').value = entry?.episode || '';
  $('#title').focus();
}

function renderHistory() {
  const list = $('#history'), query = $('#filter').value.trim().toLowerCase();
  $('#filter').hidden = state.history.length < 6;
  const entries = state.history.filter(entry => !query || entry.title.toLowerCase().includes(query));
  list.replaceChildren();
  if (!entries.length) { list.textContent = query ? 'No anime with that name.' : 'Your next episode starts here.'; return; }
  for (const entry of entries.slice(0, 30)) {
    const row = document.createElement('div');
    row.className = 'entry';
    const title = document.createElement('strong');
    title.textContent = entry.title;
    const detail = document.createElement('p');
    detail.textContent = `${episodeLabel(entry)}${isFinished(entry) ? ' · Finished' : ''} · ${entry.host}`;
    const actions = document.createElement('div');
    actions.className = 'row';
    const button = (label, run) => {
      const el = document.createElement('button');
      el.textContent = label;
      el.onclick = attempt(run);
      actions.append(el);
    };
    button('Continue here', async () => { await request({type: 'continue', key: entry.key}); window.close(); });
    button('Edit', () => { editingKey = entry.key; correcting = null; openForm(entry); });
    button('Forget', async () => {
      const removed = await request({type: 'forget', title: entry.title});
      await load();
      status(`${entry.title} forgotten.`, {label: 'Undo', run: attempt(async () => { await request({type: 'restore', data: removed}); await load(); status('Restored.'); })});
    });
    row.append(title, detail, actions);
    if (/^https?:\/\//.test(entry.url)) {
      const link = document.createElement('a');
      link.textContent = 'Return to episode ↗';
      link.href = entry.url; link.target = '_blank'; link.rel = 'noreferrer';
      row.append(link);
    }
    list.append(row);
  }
}

let detected = null;
async function renderNow() {
  const page = await chrome.tabs.sendMessage(tabId, {type: 'detect'}, {frameId: 0}).catch(() => null);
  detected = page?.identity || null;
  $('#now').hidden = !detected;
  if (detected) {
    // Show the corrected name when this page has been corrected before.
    const {titleAliases = {}} = await chrome.storage.local.get('titleAliases');
    const alias = titleAliases[`${state.host}|${titleKey(detected.title)}|s${detected.season || 1}`];
    const shown = alias ? {...detected, title: alias.title, season: alias.season, episode: detected.episode + alias.offset, seasonKnown: true} : detected;
    $('#now-text').textContent = `Remembering ${shown.title} · ${episodeLabel(shown)}`;
    detected.shown = shown;
  }
  // Sites with their own adapter always remember episodes; others are the user's choice.
  $('#track-row').hidden = !page || !!page.adapter;
  $('#track').checked = state.settings?.track === true;
  const others = [...new Set(state.history.map(entry => entry.host))].filter(host => host && host !== state.host);
  const old = others.filter(host => sameName(host, state.host));
  $('#moved').hidden = !old.length;
  if (old.length) { $('#moved-text').textContent = `You have episodes saved on ${old[0]}.`; $('#move').dataset.host = old[0]; }
  $('#old-address').hidden = !others.length;
  $('#old-host').replaceChildren(...others.map(host => new Option(host, host)));
}

async function load() {
  const next = await request({type: 'state'});
  state = !state || state.host !== next.host ? next : {...next, settings: state.settings};
  $('#host').textContent = state.host;
  $('#memory').hidden = !!state.privateMode;
  renderSettings(next.settings);
  renderHistory();
  await renderNow();
}
async function settings(data) {
  try {
    renderSettings(await request({type: 'settings', ...data}));
    status(data.mode ? 'View saved. Tab reloaded.' : '');
  } catch (error) { status(error.message); }
}
async function setSpeed(value) {
  if (!state?.settings) return;
  const speed = normalizeSpeed(Math.min(5, Math.max(.25, value)));
  if (speed == null) return;
  const speedUpdated = Math.max(Date.now(), (state.settings.speedUpdated || 0) + 1);
  renderSettings({...state.settings, speed, speedUpdated});
  await settings({speed, speedUpdated});
}

$('#decrease').onclick = () => setSpeed(state.settings.speed - .25);
$('#increase').onclick = () => setSpeed(state.settings.speed + .25);
for (const button of document.querySelectorAll('.presets button')) button.onclick = () => setSpeed(Number(button.dataset.speed));
$('#mode').onchange = event => settings({mode: event.target.value});
$('#track').onchange = attempt(async event => {
  const track = event.target.checked;
  await request({type: 'settings', track});
  state.settings.track = track;
  status(track ? 'Episodes will be remembered when the page names them.' : 'Episodes on this site are no longer remembered.');
  setTimeout(renderNow, 300);
});
$('#toggle').onclick = () => {
  const open = $('#manual').hidden || editingKey || correcting;
  editingKey = null; correcting = null;
  if (open) openForm(); else $('#manual').hidden = true;
};
$('#wrong').onclick = () => { editingKey = null; correcting = detected; openForm(detected.shown); };
const move = host => attempt(async () => { const from = host(); await request({type: 'moveSite', from}); await load(); status(`Moved from ${from}.`); });
$('#move').onclick = move(() => $('#move').dataset.host);
$('#move-old').onclick = move(() => $('#old-host').value);
$('#filter').oninput = renderHistory;
$('#manual').onsubmit = attempt(async event => {
  event.preventDefault();
  const data = {title: $('#title').value, episode: Number($('#episode').value), season: Number($('#season').value)};
  if (correcting) await request({type: 'correct', detected: correcting, ...data});
  else await request({type: 'save', replaceKey: editingKey, ...data});
  status(correcting ? 'Corrected. Later episodes here will follow.' : 'Episode remembered.');
  editingKey = null; correcting = null;
  $('#manual').hidden = true;
  await load();
});
chrome.storage.onChanged.addListener((changes, area) => {
  if (area !== 'local' || !state?.host) return;
  const siteChange = changes['site:' + state.host];
  if (siteChange?.newValue) renderSettings(siteChange.newValue);
  if (changes.history && !state.privateMode) {
    state.history = Object.values(changes.history.newValue || {}).sort((a, b) => b.updated - a.updated);
    renderHistory();
  }
});
try {
  [{id: tabId}] = await chrome.tabs.query({active: true, currentWindow: true});
  await load();
} catch (error) {
  status(error.message);
  document.querySelectorAll('button,input,select').forEach(el => { el.disabled = true; });
}
