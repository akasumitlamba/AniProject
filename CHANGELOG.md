# Release history

## Unreleased

Nothing yet.

## 1.2.0 — Simpler panel, faster stores and a newer Brave engine

See [the 1.2.0 release notes](docs/releases/1.2.0.md) for every change.

- **AniHome** (versionCode 67): one fixed notification panel layout with controls that fit their space (replacing free resizing), a compact media player, blur beside the side panel, cleaner Wi-Fi and Bluetooth pages, panel controls in the dock, a Stay awake timer and optional on-device notification history. Banner store and wallpapers open from packed previews, with a new look shared by the editors and menus. Pinned websites have their own icon and Site info. New app icon.
- **AniBrave Android** (versionCode 430106805): Brave 1.101.68 / Chromium 159, and a playback speed slider with 0.05 steps.
- **AniBrave desktop extension** (revision 17, 1 Jan 2027): redesigned new tab with Continue watching (which can be hidden), complete even rows, suggestions, a menu on every tile, drag ordering and wallpaper choice; a full watch history with backup and restore; speed presets, keyboard shortcuts, intro skip and the speed on the toolbar icon; films and half episodes; opt-in memory on other sites; and history that follows a site to its new address. Addresses containing a login are never sent to the search engine.
- **Wallpapers**: 50 more, covering future cities, world cities, historic sites and scenic places.
- The AniProject website has product pages and a searchable banner catalogue.

## 1.1.0 — Control Center, volume panel and AniHome Settings

See [the full 1.1.0 release notes](docs/releases/1.1.0.md) for every change.

- **AniHome (update, 18 Nov)**: Control Center keeps its previous look with free resizing (select a control, drag its corner handle to any size up to 4x4), animated hold-to-move with live reflow, × only on the selected control, + and ✓ in the header while editing; brightness and volume sliders as movable, resizable grid controls (bar or upright); one grid across the full-screen panel; one live preview per layout setting with segmented buttons or chips; inline long-press options; Morse code messages on the torch and screen light; the rotation lock is held by AniHome controls when Android's buttons are used; fit-to-screen Home; swappable Back and Recent apps; fixes for faded first and last banner rows and the edit-mode white flash.
- **AniHome (update, 17 Nov evening)**: flexible Home grid (banner and icon counts per row, Automatic or Free arrangement, animated banner/icon changes, icon notification dots, no frame on fading banners), clearer tile menu, wide 2x1 panel controls with live details, AniHome settings control with its own icon, flashlight hold menu (brightness where supported, SOS, colour screen light), screen recording, per-orientation wallpapers via Home on single-framing Androids, category-wide wallpaper loading, instant banner store, untick to remove apps from Home, website manager with JSON export/import, left-aligned dock message, new app icon, and the issue #3 fixes (tap area, tile feedback, dock clock accessibility, add/refresh/uninstall feedback, removable broken widgets, silent mode and volume errors, invalid address and expired shortcut messages).
- **AniHome (update, 17 Nov)**: Material You settings (one row style, value under each title, single-choice dialogs, Material switches, group labels, tonal cards) and Material banner and wallpaper screens; a distinct AniHome Settings icon; wallpaper thumbnails at their real shape and an editor with portrait and landscape frames on one picture; apps as a list (with a matching dock button icon); dock options for time, date, battery and the messages indicator, an LED-style sliding dock message (also along the side dock), and a status-bar option for Home; dock search off by default. Fixes: icon-to-banner switch fetches or restores the banner, swipe down/up expands and collapses the panel controls (reset on every open) before closing, a top-edge pull while AniHome's panel is open no longer opens Android's shade, and the first-launch setup survives the home-role change.
- **Security (update, 16 Nov)**: AniBrave opens a site in its fullscreen shortcut window only for its own pinned shortcuts (a per-install signed token) or a signature-verified AniHome; anything else opens a normal tab with the address bar. AniHome's link hand-off is no longer reachable by websites or other apps, and the fullscreen mode can no longer be requested through intent extras.
- **AniBrave (update, 16 Nov)**: the new-tab homepage (clock, date, default-engine search, weather) loads again instead of "127.0.0.1 refused to connect" (ERR_CONNECTION_REFUSED); its local server now listens on 127.0.0.1 rather than Android's IPv6 loopback, and serves several requests at once so an idle preconnect can't stall it.
- **AniHome (update, 16 Nov)**: wallpaper picker (AniHome collections from `banners/wallpapers`, by category, gallery and other apps, per-orientation framing with drag and pinch), option to use Android's notification shade and status bar, banners fetched online instead of bundled (3 MB app), a banner on Home is kept until the user asks for the latest, one panel at a time with consistent and readable styling, swipe-up or handle to close, single-column panel on phones, stable dock and banner insets, dock apps centred on the dock, scroll scale/fade for banners, regrouped settings, banner or icon for new apps, an explained path to AniHome controls (Shizuku or Accessibility, including Android 13 restricted settings), and a first-launch setup for the home role and notification access. Release attachments are now the two APKs and checksums.
- **AniHome (update, 15 Nov)**: built-in gesture navigation replacing Edge Navigation (thin handle, no navigation bar, live Home/Recents animation, stable left/right app switching, double-tap Back, rotation lock that follows the Auto-rotate tile), redesigned vertical volume panel that closes on outside tap or timeout, per-app sound detection on Android 10 with per-app mute, banner prefetch for installed apps with a loading spinner and a no-banner notice, a real battery icon in the dock, gentler Shizuku setup, and a fix for the crash when the swipe-down panel closed as an app opened.
- **AniHome**: Control Center in the notification panel (20 one-tap controls including night light, sound mode, mobile data, hotspot and stay awake, app actions as controls, sliders, now playing, edit, side or full-screen layout, blurred glass), a swipe-down panel in every app, AniHome's own volume panel with per-app volume, a separate AniHome Settings app, Bluetooth device icons and per-device menu (connect/disconnect, forget, auto-connect), Wi-Fi auto-connect, a weather widget, recent-file previews, iOS-style hold/drag on Home, a Home menu with wallpaper, a new dock clock, pinned or recent dock apps, smooth icon edges, store banners for websites and shortcuts, and Shizuku guidance.
- **AniBrave Android**: Brave 1.99.57 / Chromium 157, current Chrome identity for site views, fewer false page-control warnings, and first-swipe Back in fullscreen shortcuts.
- **AniBrave desktop extension**: the mobile site view reports the browser's real Chrome version.
- **Banners**: AniHome Settings banner (178 total).

## 1.0.0 — launch release

AniHome, AniBrave Android and the desktop extension launch together at 1.0.0, retaining the completed navigation, playback, history, launcher, widget and artwork features. See [the full launch feature guide](docs/releases/1.0.0.md). Android upgrade codes are 45 and 429705625; the existing signing identities are retained. This is version alignment of the validated feature baseline, not a new Brave engine update. Pre-launch release records are removed after verified delivery; their technical history and Git tags are retained.

## 0.9.0 — unified product release

### Revision 2 — navigation and animation maintenance

- Browser and extension Back/Forward traversal no longer immediately auto-route back into an episode. BFCache/history restoration pauses automatic continuation while explicit new requests remain available.
- Explicit resume resets retained-player seek state; a newer saved timestamp for the same episode is honored.
- Home entrance animations complete once on replacement, cancel or detach, reset opacity/translation, and release pending drawer loads. Reduced-motion entry restores resting geometry.
- Opening Notifications after Settings starts in Notifications; returning from external settings/configuration restoration preserves the selected section.
- Rebuilds all products together at 0.9.0: AniHome upgrade code 44 and AniBrave Android upgrade code 429705624. The extension ZIP is rebuilt from the same revision.
- Validation: 124 JavaScript tests, 11 real-browser navigation checks, extension Back/Forward integration, 121 Home unit tests and release lint. QA passed 26 Android navigation/animation assertions in each of tablet, phone and reduced-motion phone emulator configurations, plus the existing 43 Android checks. Physical ARM64 browser UI/DRM acceptance remains separate.

All active products now share version 0.9.0. This release combines AniHome 0.8.29 maintenance, AniBrave Android 0.2.2 and desktop extension continuation work, with 177 banners. Android package IDs, signing identities and user storage are preserved.

AniHome includes opaque tile rendering, unclipped floating remove controls, deletion compaction, bounded drag scrolling, an unobstructed empty wallpaper, system-only rotation, pinned shortcuts, responsive drawer/files, notification controls, widgets and configurable gestures.

AniBrave Android retains Brave 1.98.60, vertical tabs, immersive shortcuts in Recents, local episode history/continuation, timestamp and speed restoration, two-way playback speed control, and controller/discovery performance fixes. QA fixes preserve partial episode metadata and learned cross-site links during transactional identity corrections, and reject empty normalized identities. The upstream engine and native libraries are unchanged from the preceding verified browser build.

The desktop extension includes two-way speed synchronization with explicit above-menu speed precedence, per-site device views, local editable episode memory, conservative cross-site continuation/search, timestamp/speed restoration, persistent dismissal and private-window history guards.

Older combined releases remain available for rollback. The standalone release records below are superseded by the unified release; their Git tags remain. Historical test counts below describe those earlier builds, not new acceptance claims.

## Consolidated standalone release notes

### AniBrave 0.1.1 — vertical tabs

Historical tag: `anibrave-v0.1.1-vertical-tabs-fix`.

AniBrave Android browser customization, Android 10+, ARM64, version code 429705612. Includes vertical tabs, immersive shortcuts, saved playback preferences and local watch history.

This is the unchanged, audited signed binary for the included browser source. It is not a new engine build. Install over an existing matching-signature installation to preserve its browser profile. Protected streaming and device-specific behavior require hardware acceptance. Checksums and the independent public source snapshot are attached; no private development history is included.


### AniHome 0.8.14 — public banners

Historical tag: `launcher-v0.8.14`.

AniHome 0.8.14, Android 8+. Banner Store updates now load anonymously from AniProject. No account or token is required; obsolete banner-store access is discarded while existing tiles, artwork and app data are retained. Offline banners remain bundled.

Validation: 90 unit tests, release lint and signed assembly passed. APK signing identity is preserved for compatible in-place updates. Install the release APK over an existing matching-signature installation; do not uninstall or clear data.


### AniBrave desktop extension 0.1.3 — speed precedence

Historical tag: `anibrave-extension-v0.1.3`.

AniBrave desktop extension 0.1.3 supports 0.25×–5×. An explicit extension speed takes precedence over a restricted site speed menu, using HTML media playback when the native player API refuses the requested rate. Scripted rate resets are filtered without repeated competing media writes; real site-control selections still synchronize. Ad playback and detached media release the override.

Validation: 29 JavaScript tests, two packaging tests, and an isolated real Brave regression suite including 5× playback, native menu limits, repeated scripted resets, trusted site controls, ads, embedded/shadow players and website views. Protected players can still impose engine restrictions; signed-in DRM streams are not covered by fixture tests.

Extract to the existing unpacked-extension folder, press Reload on the AniBrave card at brave://extensions, then reload open player tabs. Existing local settings are retained. SHA-256 is included alongside the ZIP.


### AniHome 0.8.16 — pinned shortcuts and Home controls

Historical tag: `launcher-v0.8.16`.

AniHome 0.8.16 adds Android pinned shortcuts with explicit Add/Cancel confirmation. Browser fullscreen shortcuts retain their original destination and extras; removal allows re-pinning, and existing Home data upgrades in place.

Also includes the notification sidebar dismissal fixes, outside-tap closing, double-tap screen lock, empty-space long-press editing, banner/widget drag ordering, and inset remove buttons. Screen lock uses the optional AniHome Accessibility control.

Validation: 96 unit tests, release lint, debug/signed release builds, notification/gesture checks in both orientations, and Android pin-provider integration checks. Browser engine and protected-streaming acceptance are separate from synthetic shortcut validation.

Install the APK over the existing AniHome installation. The signing identity is unchanged; do not uninstall or clear data. SHA-256 is included alongside the APK.


### AniHome 0.8.29 — Home layout maintenance

Historical tag: `anihome-v0.8.29`.

# AniHome 0.8.29 — maintenance update (build 42)

Updates the existing 0.8.29 release; install the APK as an update to preserve Home data. The signing identity is unchanged.

- Added tiles stay fully opaque across artwork refreshes, edit changes and view recycling.
- Floating remove controls fit the banner and widget corners without ancestor clipping; labels receive sufficient layout height.
- Removing Home items compacts remaining tiles, compact icons and widgets in visual order, bringing lower rows forward.
- Dragging stays inside the visible scrolling area and follows the pointer while the board scrolls.
- An empty Home displays the wallpaper without an add prompt.
- Rotation settings are written only by an explicit Auto/Fixed toggle. Rejected changes roll back instead of leaving a partial setting. Opening Home or the app drawer does not change Android's rotation lock.
- Includes the expanded 177-entry banner catalog, with corrected brand artwork.

This release retains the earlier 0.8.29 system-rotation recovery and Home editing/settings improvements. Forced-display rotation and the local rotation guard are not included.

Validation for build 42: 121 JVM tests, release lint, signed assembly, 43 Android integration checks, an empty-Home UI check, and emulator checks that both Auto and Fixed settings survive Home launches unchanged. All bundled banner hashes, signing identity, staged-source privacy and secret scans were verified.

Limitations: Android owns rotation and individual apps retain Android-supported orientation behavior. A deliberately selected system Fixed lock may remain after uninstall; restore Auto-rotate in Android quick settings. This update cannot diagnose a disconnected device or a separate firmware/sensor problem. Physical-device drag, radio and every third-party widget combination have not been exhaustively tested for this build. AniBrave and the desktop extension are unchanged.


## Additional consolidated maintenance history

Earlier standalone AniHome releases established native-app and website tiles, wallpaper Home, local data persistence, widgets, notification controls and configurable Home gestures. Earlier standalone AniBrave patches added local history, auto-hiding reminders, stable vertical-tab rendering, shortcut resume, two-way speed synchronization and shortcut task recovery. These features are retained in the current products; obsolete browser previews do not define current acceptance. Retired Firefox/Lite product archives are not part of this consolidation.

### Browser maintenance consolidated from earlier standalone builds

- `anibrave-v0.1.1-local-history`: on-device episode summaries and watch logs for supported anime adapters, qualified video progress before recording, profile privacy guards and editable local history.
- `anibrave-v0.1.1-reminder-timeout`: reminder auto-hide after eight seconds, accessibility-adjusted reading time, and suppression of repeated presentation for the same page/episode.
- `anibrave-v0.1.1-vertical-tabs`, `anibrave-v0.1.1-sidebar-polish`, and `anibrave-v0.1.1-vertical-tabs-fix`: selectable horizontal/vertical native tab layouts, compact tab counts and rows, Regular/Private switching, persistent hiding of the horizontal compositor strip in vertical mode, scroll/toolbar behavior, restored tab selection and layout insets.
- `anibrave-v0.1.1-resume-speed` and `anibrave-v0.1.1-resume-speed-r2`: foreground normal-profile shortcut destination restoration, site/native playback-speed synchronization, delayed native menu acknowledgement and numeric-only rate labels such as 1.5. The r2 build superseded the earlier speed build.

These historical records describe feature lineage. Current acceptance is limited to the validation listed in the 0.9.0 release; old native UI test counts do not imply complete present-day site compatibility.
