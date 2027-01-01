// Moved sites, home-screen features, the speed-hold gesture, shortcuts' storage path and backup, in real Brave.
const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
const assert = require('node:assert/strict'), fs = require('node:fs'), os = require('node:os'), path = require('node:path'), http = require('node:http');
(async () => {
  const extension = path.resolve(__dirname, '..'), profile = fs.mkdtempSync(path.join(os.tmpdir(), 'anibrave-features-'));
  const shots = process.env.SHOTS;
  // A real server gives real 301s; the host rules stand in for DNS.
  const server = http.createServer((req, res) => {
    const host = req.headers.host.split(':')[0];
    if (host === 'anikototv.to') { res.writeHead(301, {Location: `http://anikototv.bz:${server.address().port}${req.url}`}); res.end(); return; }
    res.setHeader('Content-Type', 'text/html');
    res.end('<!doctype html><title>Naruto</title><h1>Naruto</h1><video style="width:640px;height:360px"></video>');
  });
  await new Promise(done => server.listen(0, '127.0.0.1', done));
  const port = server.address().port;
  const context = await chromium.launchPersistentContext(profile, {executablePath: process.env.BRAVE_BINARY || '/usr/bin/brave-browser', headless: true, viewport: {width: 1440, height: 820}, acceptDownloads: true,
    args: ['--no-sandbox', `--disable-extensions-except=${extension}`, `--load-extension=${extension}`, '--host-resolver-rules=MAP anikototv.* 127.0.0.1, MAP plain.test 127.0.0.1', '--disable-features=HttpsUpgrades,HttpsFirstBalancedModeAutoEnable']});
  context.setDefaultTimeout(15000);
  const errors = [];
  context.on('page', page => page.on('pageerror', error => errors.push(error.message)));
  try {
    const worker = context.serviceWorkers()[0] || await context.waitForEvent('serviceworker');
    const root = `chrome-extension://${new URL(worker.url()).host}/`;
    const store = key => worker.evaluate(async key => (await chrome.storage.local.get(key))[key], key);
    await context.route('https://**', route => route.abort());
    // Records are written straight to storage below, so let the first-run upgrade finish first.
    await worker.evaluate(async () => { while ((await chrome.storage.local.get('memoryVersion')).memoryVersion !== 2) await new Promise(done => setTimeout(done, 20)); });
    await worker.evaluate(async port => {
      const entry = (title, season, episode, position, host, url, updated, extra) => ({key: title.toLowerCase(), title, season, episode, position, duration: 1440, host, url, updated, ...extra});
      const now = Date.now();
      const rows = [entry('Naruto', 1, 12, 400, 'anikototv.to', `http://anikototv.to:${port}/watch/naruto/ep-12`, now, {seasonKnown: false}),
        entry('Frieren', 1, 9, 700, 'crunchyroll.com', 'https://www.crunchyroll.com/watch/a', now - 1000),
        entry('One Piece', 1, 1100, 1400, 'crunchyroll.com', 'https://www.crunchyroll.com/watch/b', now - 2000, {completed: true}),
        entry('Jujutsu Kaisen', 2, 5, 200, 'hianime.to', 'https://hianime.to/watch/c', now - 3000)];
      await chrome.storage.local.set({history: Object.fromEntries(rows.map(e => [e.key, e])), 'site:anikototv.to': {speed: 1.5, mode: 'desktop', speedUpdated: 5}});
      for (const [title, url] of [['Crunchyroll', 'https://www.crunchyroll.com/'], ['HiAnime', 'https://hianime.to/'], ['AniKoto', 'https://anikototv.bz/'], ['YouTube', 'https://www.youtube.com/'], ['Repo one', 'https://github.com/a/one'], ['Repo two', 'https://github.com/a/two'], ['ChatGPT', 'https://chatgpt.com/'], ['Gmail', 'https://mail.google.com/'], ['LiveChart', 'https://livechart.me/'], ['LeetCode', 'https://leetcode.com/'], ['Budget', 'https://docs.google.com/spreadsheets/d/1'], ['AWS', 'https://console.aws.amazon.com/'], ['Netflix', 'https://netflix.com/'], ['Reddit', 'https://reddit.com/']]) await chrome.bookmarks.create({title, url});
    }, port);

    const home = await context.newPage();
    const ready = () => home.waitForFunction(() => document.querySelector('.sites').getAttribute('aria-busy') === 'false');
    await home.goto(root + 'newtab.html'); await ready();
    const labels = () => home.locator('#bookmarks .name').allTextContents();
    assert.match(await home.evaluate(() => getComputedStyle(document.querySelector('.brand')).fontFamily), /^Archivo/);
    assert.equal(await home.locator('.shows li').count(), 3);
    assert.match(await home.locator('.shows').textContent(), /Frieren.*12 min left/);
    assert.match(await home.locator('.shows').textContent(), /One Piece.*Finished/);
    assert.deepEqual((await labels()).slice(4, 6), ['Repo one', 'Repo two']);
    assert.equal((await labels()).length, 12);
    if (shots) { await home.waitForTimeout(400); await home.screenshot({path: path.join(shots, 'home.png')}); }
    await home.locator('#show-all').click(); await home.waitForFunction(() => document.querySelectorAll('#bookmarks .name').length === 14);

    // Colons are ordinary text in a search, and suggestions open saved shows.
    await worker.evaluate(() => { globalThis.searched = []; });
    await home.evaluate(() => { chrome.search.query = async value => { window.searched = value.text; }; });
    await home.locator('#query').fill('Re:Zero'); await home.locator('#query').press('Enter');
    assert.equal(await home.evaluate(() => window.searched), 'Re:Zero');
    await home.locator('#query').fill('fri'); assert.match(await home.locator('#suggestions').textContent(), /Frieren/);
    if (shots) await home.screenshot({path: path.join(shots, 'suggest.png')});
    await home.locator('#query').press('Escape'); assert.equal(await home.locator('#suggestions li').count(), 0); await home.locator('#query').fill('');

    // Tile menu: rename, remove and undo. Dragging reorders the real bookmarks.
    const tile = name => home.locator('#bookmarks li').filter({hasText: name});
    await tile('LeetCode').or(home.locator('#bookmarks li').filter({hasText: 'leetcode.com'})).first().click({button: 'right'});
    if (shots) await home.screenshot({path: path.join(shots, 'menu.png')});
    await home.getByRole('menuitem', {name: 'Rename'}).click(); await home.locator('#rename-name').fill('Practice'); await home.getByRole('button', {name: 'Save name'}).click();
    await tile('Practice').waitFor(); await home.reload(); await ready(); await tile('Practice').waitFor();
    await tile('Practice').click({button: 'right'}); await home.getByRole('menuitem', {name: 'Remove bookmark'}).click();
    await home.waitForFunction(() => document.querySelectorAll('#bookmarks .name').length === 13);
    await home.getByRole('button', {name: 'Undo'}).click(); await tile('Practice').waitFor();
    await tile('YouTube').locator('a').dragTo(tile('Crunchyroll').locator('a'), {targetPosition: {x: 10, y: 40}});
    await home.waitForFunction(() => document.querySelector('#bookmarks .name').textContent === 'YouTube');
    await worker.evaluate(() => chrome.bookmarks.create({title: 'Late', url: 'https://late.example/'})); await tile('late.example').waitFor();
    await home.locator('.shows li').filter({hasText: 'One Piece'}).hover(); await home.getByRole('button', {name: 'Hide One Piece'}).click();
    await home.locator('.shows').getByText('Jujutsu Kaisen').waitFor();

    // The whole row is optional, and stays hidden.
    await home.locator('#hide-continue').click(); await home.locator('#continue').waitFor({state: 'hidden'});
    if (shots) await home.screenshot({path: path.join(shots, 'toast.png')});
    await home.reload(); await ready(); assert.equal(await home.locator('#continue').isVisible(), false);
    await home.locator('#query').fill('fri'); assert.equal(await home.locator('#suggestions li').count(), 0); await home.locator('#query').fill('');
    if (shots) await home.screenshot({path: path.join(shots, 'hidden.png')});
    await home.locator('#customise').click(); assert.equal(await home.locator('#show-continue').isChecked(), false);
    await home.locator('#show-continue').check(); await home.waitForTimeout(800);
    if (shots) await home.screenshot({path: path.join(shots, 'customise.png')});
    await home.keyboard.press('Escape'); assert.equal(await home.locator('.shows li').count(), 3);

    // Wallpaper can be kept.
    await home.locator('#customise').click(); await home.locator('#wallpaper-results button').filter({hasText: 'Sakura Haze'}).click();
    if (shots) await home.screenshot({path: path.join(shots, 'wallpaper.png')});
    await home.keyboard.press('Escape'); await home.reload(); await ready();
    assert.equal(await home.evaluate(() => document.documentElement.dataset.wallpaperName), 'Sakura Haze');
    for (const [width, name] of [[1920, 'wide'], [1280, 'laptop'], [800, 'tablet'], [390, 'narrow']]) {
      await home.setViewportSize({width, height: 900}); await home.waitForTimeout(400);
      // Every row is complete and everything shares the same two edges.
      const shape = await home.evaluate(() => {
        const columns = Number(getComputedStyle(document.documentElement).getPropertyValue('--columns'));
        const edges = selector => { const box = document.querySelector(selector).getBoundingClientRect(); return [Math.round(box.left), Math.round(box.right)].join(); };
        return {columns, tiles: document.querySelectorAll('#bookmarks .grid > li').length, edges: ['.masthead', '#search', '.shows', '#bookmarks .grid'].map(edges)};
      });
      assert.equal(shape.columns % 2, 0); assert.equal(shape.tiles % shape.columns, 0, `${width}: ${JSON.stringify(shape)}`); assert.equal(new Set(shape.edges).size, 1, `${width}: ${JSON.stringify(shape)}`);
      assert.equal(await home.evaluate(() => document.documentElement.scrollWidth), width);
      if (shots) await home.screenshot({path: path.join(shots, `${name}.png`)});
    }
    await home.setViewportSize({width: 1440, height: 820});

    // AniKoto: opening the saved episode follows the 301 and takes the records and speed along.
    await home.locator('.shows a').filter({hasText: 'Naruto'}).click();
    await home.waitForURL(`http://anikototv.bz:${port}/watch/naruto/ep-12`);
    await home.waitForFunction(() => document.querySelector('video')?.playbackRate === 1.5);
    await home.waitForTimeout(500);
    const moved = (await store('history')).naruto;
    assert.equal(moved.host, 'anikototv.bz'); assert.match(moved.url, /^https:\/\/anikototv\.bz\/watch\/naruto\/ep-12$/);
    assert.equal((await store('site:anikototv.bz')).speed, 1.5);
    const pending = await worker.evaluate(async () => Object.values(await chrome.storage.session.get(null)).find(v => v?.entry));
    assert.equal(pending.host, 'anikototv.bz'); assert.equal(pending.applied, true, 'the saved episode resumes without confirmation');
    await home.waitForSelector('#anibrave-memory-card', {state: 'attached'});

    // Press-and-hold 2x on the picture is respected, then the saved speed returns.
    await home.evaluate(() => { const v = document.querySelector('video'); let timer; v.addEventListener('pointerdown', () => { timer = setTimeout(() => { v.playbackRate = 2; }, 500); }); v.addEventListener('pointerup', () => { clearTimeout(timer); v.playbackRate = 1.5; }); });
    await home.locator('video').hover(); await home.mouse.down(); await home.waitForTimeout(2800);
    assert.equal(await home.evaluate(() => document.querySelector('video').playbackRate), 2);
    await home.mouse.up(); await home.waitForTimeout(500);
    assert.equal(await home.evaluate(() => document.querySelector('video').playbackRate), 1.5);

    // Badge and shortcuts.
    const tabId = await worker.evaluate(async () => (await chrome.tabs.query({})).find(t => t.url.includes('anikototv.bz')).id);
    assert.equal(await worker.evaluate(id => chrome.action.getBadgeText({tabId: id}), tabId), '1.5');
    await worker.evaluate(async id => chrome.commands.onCommand.dispatch('speed-up', await chrome.tabs.get(id)), tabId);
    await home.waitForFunction(() => document.querySelector('video').playbackRate === 1.75);

    const popup = await context.newPage(); await popup.setViewportSize({width: 280, height: 560});
    await popup.addInitScript(id => { chrome.tabs.query = async () => [{id}]; }, tabId);
    await popup.goto(root + 'popup.html'); await popup.locator('#now').waitFor();
    assert.match(await popup.locator('#now-text').textContent(), /Remembering Naruto · Episode 12/);
    await popup.locator('#memory > details').evaluate(el => { el.open = true; });
    if (shots) await popup.screenshot({path: path.join(shots, 'popup.png')});
    await popup.locator('.presets button').filter({hasText: '2×'}).click(); await home.waitForFunction(() => document.querySelector('video').playbackRate === 2);

    // A backup survives losing everything.
    const library = await context.newPage(); await library.goto(root + 'library.html'); await library.locator('#shows details').first().waitFor();
    await library.locator('#shows summary').first().click();
    if (shots) await library.screenshot({path: path.join(shots, 'library.png')});
    const [download] = await Promise.all([library.waitForEvent('download'), library.locator('#export').click()]);
    const file = path.join(profile, 'backup.json'); await download.saveAs(file);
    const before = await store('history');
    await worker.evaluate(() => chrome.storage.local.clear()); await library.locator('.empty').waitFor();
    await library.locator('#file').setInputFiles(file); await library.getByText(/^Restored 4 shows/).waitFor();
    const after = await store('history');
    assert.deepEqual(Object.keys(after).sort(), Object.keys(before).sort()); assert.equal(after.frieren.position, 700);
    assert.equal((await store('site:anikototv.bz')).speed, 2);
    await library.locator('#shows details').filter({hasText: 'Frieren'}).locator('summary').click();
    await library.locator('#shows details').filter({hasText: 'Frieren'}).getByRole('button', {name: 'Forget this show'}).click();
    await library.getByRole('button', {name: 'Undo'}).click(); await library.getByText('Restored.', {exact: true}).waitFor();
    assert.equal((await store('history')).frieren.episode, 9);
    await library.locator('#file').setInputFiles({name: 'x.json', mimeType: 'application/json', buffer: Buffer.from('{}')}); await library.getByText('isn’t an AniBrave backup').waitFor();
    assert.deepEqual(errors, []);
    console.log('PASS: continue row, suggestions, tile menu, drag order, live updates, kept wallpaper, moved AniKoto with resume, hold gesture, badge, shortcuts, popup status and backup round trip.');
  } finally { await context.close(); server.close(); fs.rmSync(profile, {recursive: true, force: true}); }
})().catch(error => { console.error(error); process.exitCode = 1; });
