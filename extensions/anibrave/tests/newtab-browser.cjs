const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {createHash} = require('node:crypto');

(async () => {
  const extension = path.resolve(__dirname, '..');
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'anibrave-newtab-test-'));
  const context = await chromium.launchPersistentContext(profile, {
    executablePath: process.env.BRAVE_BINARY || '/usr/bin/brave-browser',
    headless: true,
    viewport: {width: 1600, height: 1000},
    args: ['--no-sandbox', `--disable-extensions-except=${extension}`, `--load-extension=${extension}`]
  });
  try {
    const worker = context.serviceWorkers()[0] || await context.waitForEvent('serviceworker');
    const id = new URL(worker.url()).host;
    const url = `chrome-extension://${id}/newtab.html`;
    await worker.evaluate(async () => {
      for (const [title, url] of [
        ['GitHub', 'https://github.com/'],
        ['web.whatsapp.com', 'https://web.whatsapp.com/'],
        ['ChatGPT', 'https://chatgpt.com/'],
        ['Gemini', 'https://gemini.google.com/'],
        ['AniKoto - Watch Anime Online', 'https://anikototv.to/'],
        ['(1) YouTube', 'https://www.youtube.com/'],
        ['Inbox (38) - person@example.test - Gmail', 'https://mail.google.com/'],
        ['Online Shopping site in India - Amazon', 'https://amazon.in/']
      ]) await chrome.bookmarks.create({title, url});
    });
    await context.route('https://raw.githubusercontent.com/**', route => route.abort());
    const page = await context.newPage();
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const ready = () => page.waitForFunction(() => document.querySelector('.sites').getAttribute('aria-busy') === 'false');
    await page.goto(url);
    await ready();
    assert.equal(await page.locator('.grid img').count(), 8);
    assert.equal(await page.locator('.name').filter({hasText: 'Inbox'}).count(), 0);
    assert((await page.locator('#search').evaluate(el => el.clientWidth)) > 780);
    const firstWallpaper = await page.locator('html').getAttribute('data-wallpaper-source');
    await page.reload();
    await ready();
    assert.notEqual(await page.locator('html').getAttribute('data-wallpaper-source'), firstWallpaper);
    assert.equal(await page.locator('.grid img').count(), 8);
    assert.equal(await page.locator('.grid img').first().evaluate(img => getComputedStyle(img).opacity), '1');
    assert((await page.locator('#wallpaper-link').getAttribute('href')).includes('/banners/wallpapers/'));

    await page.locator('#customise').click(); await page.locator('#edit-banners').click();
    await page.locator('#edit-site').selectOption('https://github.com/');
    await page.locator('#banner-search').fill('Spotify');
    await page.locator('#banner-results button').getByText('Spotify', {exact: true}).click();
    await page.getByText('Banner saved.', {exact: true}).waitFor();
    assert((await page.locator('.grid a[href="https://github.com/"] img').getAttribute('src')).includes('spotify'));
    await page.locator('#banner-file').setInputFiles(path.join(extension, 'assets/images/youtube.webp'));
    await page.waitForFunction(() => document.querySelector('.grid a[href="https://github.com/"] img').src.startsWith('data:image/webp'));
    await page.keyboard.press('Escape');
    await page.reload();
    await ready();
    assert((await page.locator('.grid a[href="https://github.com/"] img').getAttribute('src')).startsWith('data:image/webp'));
    await page.locator('#customise').click(); await page.locator('#edit-banners').click();
    await page.locator('#reset-banner').click();
    await page.getByText('Banner saved.', {exact: true}).waitFor();
    assert((await page.locator('.grid a[href="https://github.com/"] img').getAttribute('src')).includes('github'));
    await page.locator('#copy-prompt').click();
    await page.getByText('Image prompt copied.', {exact: false}).waitFor();
    await page.keyboard.press('Escape');

    const probeBytes = fs.readFileSync(path.join(extension, 'assets/images/youtube.webp'));
    const hash = createHash('sha256').update(probeBytes).digest('hex');
    const catalog = JSON.parse(fs.readFileSync(path.join(extension, 'assets/banner-catalog.json'))).entries;
    catalog.push({id: 'cache-probe', name: 'Cache probe', file: 'images/cache-probe.webp', sha256: hash, packages: [], aliases: [], webHosts: ['cache-probe.example']});
    await worker.evaluate(async entries => {
      await chrome.storage.local.set({bannerStoreCatalog: {at: Date.now(), entries}});
      await chrome.bookmarks.create({title: 'Cache probe', url: 'https://cache-probe.example/'});
    }, catalog);
    await context.unroute('https://raw.githubusercontent.com/**');
    let imageRequests = 0;
    await context.route('https://raw.githubusercontent.com/**', route => {
      if (route.request().url().includes('/images/cache-probe.webp')) {
        imageRequests++;
        return route.fulfill({body: probeBytes, contentType: 'image/webp', headers: {'access-control-allow-origin': '*'}});
      }
      return route.abort();
    });
    await page.reload();
    await ready();
    await page.waitForFunction(() => document.querySelector('.grid a[href="https://cache-probe.example/"] img')?.src.startsWith('data:image/webp'));
    await page.waitForFunction(async () => !!(await chrome.storage.local.get('newtabArtwork')).newtabArtwork);
    assert.equal(imageRequests, 1);
    await context.unroute('https://raw.githubusercontent.com/**');
    await context.route('https://raw.githubusercontent.com/**', route => route.abort());
    await page.reload();
    await ready();
    assert((await page.locator('.grid a[href="https://cache-probe.example/"] img').getAttribute('src')).startsWith('data:image/webp'));
    // Adding at the start of the bookmarks bar keeps new sites visible past the initial limit.
    await worker.evaluate(async () => {
      for (let n = 0; n < 5; n++) await chrome.bookmarks.create({title: `Extra ${n}`, url: `https://extra${n}.example/`});
    });
    await page.locator('#add-site').click();
    await page.locator('#site-name').fill('Spotify');
    await page.locator('#site-address').fill('javascript:alert(1)');
    await page.locator('#save-site').click();
    await page.getByText('Enter a name and a valid website address', {exact: false}).waitFor();
    await page.locator('#site-address').fill('open.spotify.com');
    await page.locator('#save-site').click();
    await page.getByText('Spotify added to bookmarks.', {exact: true}).waitFor();
    assert.equal(await page.locator('#bookmarks .grid a').first().getAttribute('href'), 'https://open.spotify.com/');
    assert.equal(await worker.evaluate(async () => (await chrome.bookmarks.search({url: 'https://open.spotify.com/'})).length), 1);
    await page.locator('#customise').click(); await page.locator('#edit-banners').click();
    assert.equal(await page.locator('#edit-site option[value="https://open.spotify.com/"]').count(), 1);
    await page.keyboard.press('Escape');
    await page.reload();
    await ready();
    assert.equal(await page.locator('#bookmarks .grid a').first().getAttribute('href'), 'https://open.spotify.com/');
    await page.locator('#add-site').click();
    await page.locator('#site-name').fill('Spotify again');
    await page.locator('#site-address').fill('https://open.spotify.com/');
    await page.locator('#save-site').click();
    await page.getByText('That address is already bookmarked.', {exact: true}).waitFor();
    assert.equal(await worker.evaluate(async () => (await chrome.bookmarks.search({url: 'https://open.spotify.com/'})).length), 1);
    await page.keyboard.press('Escape');
    for (const width of [1280, 390, 360]) {
      await page.setViewportSize({width, height: 900});
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    }
    assert.deepEqual(errors, []);
    console.log('PASS: offline banners, cached downloads, clean names, wallpaper cycling, wider search, editor persistence, prompt copy, add-bookmark persistence, duplicate handling and mobile layout.');
  } finally {
    await context.close();
    fs.rmSync(profile, {recursive: true, force: true});
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
