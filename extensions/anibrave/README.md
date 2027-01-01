# AniBrave for Brave desktop

Version 1.2.0. An unpacked Manifest V3 extension for Brave on desktop. No Android build or web app is required.

## New tab

**Continue watching** lists up to three recent shows with the episode, time left and website. Click one to open the saved episode and resume. The × hides a show until its next episode; it stays in your history. Don’t want the row? Press **Hide** beside it, or use the switch under **Customise** at the top right. Episodes are still remembered.

The page keeps one even grid: two, four or six tiles across with every row complete. Open places at the end of the last row add a website. Every bookmarked page has a tile (twelve at first, then **Show all**), followed by a full row of top sites when there are enough. Right-click a tile, or use its ⋯ button, to open, rename, change its banner, or remove it with Undo. Drag tiles to reorder the real bookmarks. Open tabs update as bookmarks and history change. A site without a banner shows its own icon once Brave has seen it.

The search field uses Brave’s default engine and suggests your bookmarks and remembered shows while you type. Suggestions come only from this browser. Text with a colon, such as “Re:Zero”, is a search; `localhost:3000` and home-network addresses open directly.

Wallpapers change with every new tab by default. **Customise** lets you skip to the next one, pick one to keep, change it daily, or use your own picture. It also opens the banner editor.

The wallpaper, font and banner previews are packaged locally. The public catalogue refreshes in the background, and new artwork is checked against its SHA-256 and dimensions before use. Private windows omit top sites and watch history. Bookmarks, site lists and watch history stay in the browser.

Use **Add** to save a website to the bookmarks bar under the name you choose.

Reload the unpacked extension in Brave after updating its files, then open a new tab.

## Install

1. Keep the extension files together in a permanent folder.
2. Open `brave://extensions` in Brave and enable **Developer mode**.
3. Choose **Load unpacked**, then select the folder containing `manifest.json`.
4. Open Brave’s extensions menu (puzzle piece) and pin **AniBrave — Playback & Anime Memory**. The AniBrave lion appears in the toolbar.
5. Reload any websites already open before installation.

Keep that folder: Brave loads the extension from it. To update, replace its files and press Reload on the extension card. Local settings survive extension reloads and browser restarts; uninstalling removes extension storage. No store account, subscription, server, or build tool is required.

## Playback

Use the − and + buttons to adjust speed in 0.25× steps, from 0.25× through 5×. The same speed is shared with the site’s own playback control. Changing it on YouTube (or another HTML player) updates the extension, including the popup while it is open. Changing it in the extension updates the player and its on-screen control through the native player API where available. Native API acknowledgements are handled asynchronously; an old reply cannot overwrite a newer selection. Existing native selections are preserved even when a legacy API reports an incomplete speed list. An explicit extension choice takes precedence over a restricted site speed menu. If the native player API refuses it, the extension applies the requested speed to the HTML media element and filters scripted rate resets instead of repeatedly rewriting competing speeds. A deliberate speed-control click or speed key releases that filter and becomes the new saved choice. The site’s menu may lack the higher rate even while actual media playback uses it. Protected players or code that bypasses the media setter can still restrict playback. Repeated competing writes can cause visible speed oscillation and unnecessary player work.

The selection is remembered per hostname; `www` and the bare hostname share settings, while other subdomains remain separate. YouTube and Crunchyroll can have different speeds. New videos, episode transitions, frames, reloads, and later visits reapply the selected speed. A short, bounded startup window restores the saved speed over automatic player resets. A deliberate speed-control click or speed key on the site takes priority even during that window. YouTube ad playback is left alone when the player reports its ad state, and does not overwrite the saved speed. Rates outside 0.25×–5× are left to the site. Long HTML audio is supported; clips under 20 seconds are not sped up. Existing website media controls stay on the page.

The popup also has 1×, 1.25×, 1.5× and 2× presets, and the toolbar icon shows the speed when it isn’t 1×. Holding the picture or Space for a site’s temporary 2× works; the saved speed returns on release.

| Shortcut | Action |
|---|---|
| Alt + . | Faster by 0.25× |
| Alt + , | Slower by 0.25× |
| Alt + 0 | Back to 1× |
| Alt + Shift + → | Skip ahead 85 seconds (intro) |

Change them at `brave://extensions/shortcuts`.

Choose a website view from the single View dropdown. Episode memory is collapsed until opened.

## Website views

- **Desktop**: restore normal browser identity and layout (the default).
- **Mobile**: Android phone identity, touch emulation, and a 412 × 915 phone viewport.
- **Mobile identity**: Android phone identity while keeping the browser’s desktop viewport.

Changing view saves the choice for that site and reloads the current tab. Other tabs pick up the saved view on their next navigation/reload. Emulation is attached per tab and removed when navigating to a site using Desktop. A restored browser session applies saved modes when its pages load.

Brave displays a debugger notice while a mobile mode is active. Opening DevTools or cancelling that notice can disconnect emulation; select the mode again to resume. Some sites redirect, use account preferences, reject spoofing, or choose layouts independently. Device identity is emulation, not a physical phone. The initial request to a newly opened site may precede application of its saved mode; reload if its server-selected layout needs it.

## Episode memory and cross-site continuation (0.2.0)

Everything is saved locally. No MAL/AniList account or cloud service is required.

### When a website changes its address

- AniKoto and HiAnime are recognised by name, whatever their ending.
- If the old address redirects to the same name with a new ending (`anikototv.to` → `anikototv.bz`), speed, episodes, links and learned names move automatically, and a resume in progress carries on.
- If there is no redirect, open the new address and the popup offers **Use them here** for a matching name. For a completely different name, use **Did this site change its address?** under Episode memory.

### Corrections, other sites and backup

- The popup shows what is being remembered. **Wrong?** fixes the title, season or episode and applies the same correction to later episodes there.
- Editing keeps the timestamp and link. Forget can be undone, and also drops anything learned from a wrong confirmation.
- “Title 2nd Season” and “Title” season 2 are the same show. Films and half episodes (12.5) are remembered. A season the site doesn’t state is left out rather than shown as Season 1.
- On other sites, episodes are remembered when the page publishes standard episode data. Otherwise turn on **Remember episodes on this site**, which reads the page title and is less certain.
- **All history** opens every stored show and episode, with **Save backup** and **Restore backup**. A restore merges: newer progress in the browser is kept.

- After 15 seconds of actual advancing video, remember the anime, season, episode, timestamp and playback speed. Update about every 10 seconds and on pause/end where player access permits. Seek jumps, pauses, known ads and media shorter than a minute do not count as watched time.
- Episode and season archives are separate from the most recent series summary. An episode is completed after at least 85% of its unique playback intervals have been observed; earlier rewatches do not erase completed later episodes. There is no assumed episode total or automatic whole-season completion.
- On supported site homepages, show one recent anime with **Continue here** and **Open previous site**. On a series/watch page, show only matching series/season history. Other unrelated websites stay quiet. Episode memory in the toolbar can start a continuation for any stored title on the current site.
- A normal reminder hides after 12 seconds of being visible; a background tab doesn’t use that time up. Closing/hiding it persists dismissal for that site and episode across reloads/tabs; progress updates do not revive it. A different saved episode can show a new reminder.
- **Continue here** keeps a small card through searches and page navigation for 30 minutes in that tab/browser session. It opens a previously learned exact episode URL if available, otherwise the site's search. Crunchyroll and HiAnime have search URL adapters. Other sites use a same-origin GET search form when exposed; otherwise the card stays available while you search manually. Never submit login/payment forms.
- A unique exact-title search result can be opened automatically. A clearly labeled, unambiguous episode link in the identified series/season can then be followed. Ambiguous matches stay manual; the extension does not guess remote catalog IDs.
- On an exact title/season/episode match, request restoration of the saved speed and the timestamp, five seconds early. A finished episode starts from the beginning. A player must expose a sufficiently long, seekable HTML video. Later metadata is retried for up to a minute. Playback is not forced to start. Shorter editions, DRM, ads, different cuts and site playback restrictions can require manual positioning.
- On a watch page with different aliases or incomplete labels, use **Search here** and explicitly confirm **This is the right episode — resume**. A confirmed identity/episode-number offset is remembered locally for subsequent recording. Exact target URLs learned through continuation or watching can bypass search on a later switch.
- **Open previous site** opens the stored episode and sets up the same resume handoff. Website availability, subscriptions and login are controlled by the site. Each site's view mode stays independent; continuation transfers speed, not account preferences, subtitles or audio language.
- **Done** hides the continuation card and retains history. **+ Remember episode**, Edit and Forget remain in the collapsed toolbar library. Forget removes that title's summary and episode/season archive.

Automatic identity adapters cover Crunchyroll, HiAnime (`hianime.*` / `hianimez.*`) and AniKotoTV (`anikototv.*`). HiAnime internal `?ep=` IDs are never episode numbers. Site aliases, translations, numbering differences and changing markup can require correction. Unknown sites support manual memory and best-effort local search; universal automatic tracking is not claimed. Existing pre-0.2 summaries are retained, but discarded old seasons/episodes cannot be reconstructed retroactively.

## Privacy and permissions

All settings/history stay in `chrome.storage.local` on this browser profile. If enabled in a private window, episode memory is hidden and does not save or delete watch records; playback/view preferences remain shared with the regular profile. No analytics or remote code. The new tab downloads the public banner catalogue and any updated artwork anonymously, and keeps its previews and cache locally. Website access lets the content script control media and read episode headings across player frames. `tabs` resolves the active site; `webNavigation` restores site modes; `debugger` implements real viewport and user-agent/client-hint emulation; `storage` and `unlimitedStorage` save preferences, episode memory and your own pictures; `bookmarks` and `topSites` fill the new tab; `search` uses the browser’s default engine; `favicon` shows site icons Brave already has. Browser internal pages, extension store pages, inaccessible players, and DRM-controlled behavior may be restricted.

## Validation

- `node tests/features-browser.cjs`: home-screen features, a real 301 move with resume, the hold gesture, shortcuts and a backup round trip in real Brave.
- `node --test tests/*.test.js`: 71 checks covering speed ordering, validation, history edits, private-window history guards, message scope and debugger cancellation.
- `node tests/browser.cjs`: isolated real Brave profile; extension loading, popup speed changes, site-control sync in both directions, asynchronous native acknowledgements, rapid clicks, player speed limits, ad playback left intact, replacement videos, cross-origin embedded players, open shadow roots, reload persistence, history rename/deletion, persistent reminder dismissal/revisit, phone layout, identity-only view and desktop restoration. Requires Playwright and Brave; set `PLAYWRIGHT_MODULE` / `BRAVE_BINARY` if needed.

Two Python packaging tests verify manifest resources and the page-world bridge. The automated browser suite uses local HTML fixtures. An additional unsigned-in public YouTube check used its actual Playback speed menu and verified site-control-to-extension and extension-to-player synchronization. Signed-in YouTube/Crunchyroll streams, DRM playback, and future live-site markup changes still need acceptance testing. No claim of bug-free compatibility is made.

## 0.1.3 speed precedence

Extends the selectable range to 5× and retains explicit extension speeds above the native player menu limit. The media fallback releases on real site interaction, ad playback and detached players. Regression checks cover native menu rejection, scripted resets, trusted site changes and ads.

## 0.1.2 maintenance

Includes the page-world bridge in every ZIP; awaits native rate acknowledgements and confines them to the corresponding player; retains rapid popup changes; respects debugger cancellation; fixes renamed history edits and invalid history inputs; and removes stale episode reminders after history deletion/navigation. Mobile validation uses a responsive fixture and checks the actual layout viewport and touch emulation rather than mistaking fixed-width page overflow for an emulation failure.

## 0.1.4 reliability fixes

Only deliberate speed controls or the `<` / `>` keys can replace the stored speed. Play clicks, automatic startup resets and maintenance polls reapply it. Long audio still receives the selected speed, but cannot replace a visible video's saved speed. Generic open/closed shadow players are discovered on large pages and when their shadow roots attach later.

A CDN/quality change, title refinement or temporary metadata gap preserves the current episode's watch clock; navigation and episode/season changes reset it. HiAnime home/browse pages use the general memory card and cannot write featured/trailer episodes. Identified HiAnime series pages retain their single-series reminder while only watch pages can automatically save episodes.

## Continuation validation

`node tests/continuation-browser.cjs` uses an isolated Brave profile and intercepted streaming-site fixture pages plus a generated, seekable 10-minute WebM (requires ffmpeg). It verifies cross-site suggestion, search, exact-series selection, season/episode disambiguation, real media seeking to the saved timestamp, speed restoration, persistent dismissal, a different-episode reminder, silence on unrelated series, and the previous-site action. All site responses in this test are fixtures; this is not signed-in live Crunchyroll acceptance evidence.
