import {test} from 'node:test';
import assert from 'node:assert/strict';
import '../sites.js';
import {moveRecords, rekeyMemory, cleanMemory, mergeMemory, isFinished, searchURL} from '../continuation-core.js';
import {recordEntry} from '../core.js';
const {family, sameName, splitTitle, label} = globalThis.AniSites;

test('sites that change their ending keep their identity', () => {
  assert.equal(family('anikototv.to'), 'anikoto');
  assert.equal(family('anikototv.bz'), 'anikoto');
  assert.equal(family('www.hianime.to'), 'hianime');
  assert.equal(family('crunchyroll.evil'), null);
  assert.equal(family('nothianime.to'), null);
  assert(sameName('anikototv.to', 'anikototv.bz'));
  assert(sameName('example.to', 'example.net'));
  assert(!sameName('example.to', 'other.to'));
  assert(!sameName('mail.example.com', 'www.example.com'));
  assert(!sameName('10.0.0.1', '10.0.0.2'));
  assert.equal(searchURL('https://hianime.sx/', 'A B'), 'https://hianime.sx/search?keyword=A%20B');
});
test('season wording is read from titles without damaging names', () => {
  const cases = [['Jujutsu Kaisen 2nd Season', 'Jujutsu Kaisen', 2], ['Mob Psycho 100 Season 3', 'Mob Psycho 100', 3], ['Attack on Titan Season 3 Part 2', 'Attack on Titan Part 2', 3],
    ['Mushoku Tensei: Jobless Reincarnation Second Season', 'Mushoku Tensei: Jobless Reincarnation', 2], ['Re:ZERO -Starting Life in Another World- Season 2', 'Re:ZERO -Starting Life in Another World', 2],
    ['Spy x Family (TV)', 'Spy x Family', 0], ['Overlord II', 'Overlord II', 0], ['86', '86', 0], ['Season 2', 'Season 2', 0], ['The Eminence in Shadow S2', 'The Eminence in Shadow', 2], ['Four Seasons', 'Four Seasons', 0]];
  for (const [full, title, season] of cases) assert.deepEqual(splitTitle(full), {title, season}, full);
  assert.equal(recordEntry({title: 'Jujutsu Kaisen 2nd Season', episode: 5}, 'h', '').key, 'jujutsu kaisen');
  assert.equal(recordEntry({title: 'Bleach', episode: 12.5}, 'h', '').episode, 12.5);
  assert.throws(() => recordEntry({title: 'Bleach', episode: 12.34}, 'h', ''));
  assert.equal(label({kind: 'movie', episode: 1}), 'Movie');
  assert.equal(label({episode: 3, season: 1, seasonKnown: false}), 'Episode 3');
});
test('a moved site keeps its episodes, links and learned names', () => {
  const data = {history: {a: {title: 'A', host: 'x.to', url: 'https://www.x.to/watch/a/ep-3?q=1'}, b: {title: 'B', host: 'y.to', url: 'https://y.to/1'}},
    episodes: {'a|s1|e3': {title: 'A', host: 'x.to', url: 'https://x.to/w', locations: {'x.to': 'https://x.to/w', 'z.com': 'https://z.com/w'}}}, titleAliases: {'x.to|q|s1': {title: 'A'}}};
  const moved = moveRecords(data, 'x.to', 'x.bz');
  assert.equal(moved.history.a.url, 'https://x.bz/watch/a/ep-3?q=1');
  assert.equal(moved.history.b.url, 'https://y.to/1');
  assert.deepEqual(moved.episodes['a|s1|e3'].locations, {'x.bz': 'https://x.bz/w', 'z.com': 'https://z.com/w'});
  assert.deepEqual(Object.keys(moved.titleAliases), ['x.bz|q|s1']);
});
test('older season-in-title records join the right show', () => {
  const out = rekeyMemory({history: {'a 2nd season': {key: 'a 2nd season', title: 'A 2nd Season', season: 1, episode: 4, updated: 5}, a: {key: 'a', title: 'A', season: 1, episode: 12, updated: 2}},
    episodes: {'a 2nd season|s1|e4': {title: 'A 2nd Season', season: 1, episode: 4, completed: true, updated: 5}}, seasons: {}, titleAliases: {}});
  assert.deepEqual(Object.keys(out.history), ['a']);
  assert.equal(out.history.a.season, 2);
  assert.equal(out.episodes['a|s2|e4'].completed, true);
});
test('backups are cleaned and merged without losing newer progress', () => {
  const clean = cleanMemory({history: {x: {title: 'A', episode: 2, updated: 1, url: 'javascript:alert(1)'}, y: {title: '!!!', episode: 1}, z: 5}, episodes: {e: {title: 'A', episode: 2, completed: true, locations: {'a.com': 'https://evil.com/', 'b.com': 'https://b.com/1'}}}});
  assert.deepEqual(Object.keys(clean.history), ['a']);
  assert.equal(clean.history.a.url, '');
  assert.deepEqual(clean.episodes['a|s1|e2'].locations, {'b.com': 'https://b.com/1'});
  const merged = mergeMemory({history: {a: {episode: 7, updated: 9}}}, clean);
  assert.equal(merged.history.a.episode, 7);
  assert.deepEqual(cleanMemory(null).history, {});
});
test('a rewatch in progress is not shown as finished', () => {
  assert(isFinished({completed: true, duration: 100, position: 95}));
  assert(!isFinished({completed: true, duration: 100, position: 20}));
  assert(!isFinished({completed: false, duration: 100, position: 95}));
});
