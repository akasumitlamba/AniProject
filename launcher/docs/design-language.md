# AniHome design language

One set of rules for every AniHome surface, so screens feel like one product.

## Colour
- **One accent**: `#A8C7FA` (Material 3 dark primary) with `#062E6F` on it. Used for "on" controls, selected choices, primary buttons, links and dialog buttons. No other blues.
- **Surfaces** (dark): base `#111318`, raised `#1D2027` (cards, pop-ups, sheets), high `#282A31` (inputs, inner boxes). On the panel's glass, use translucent white instead: `0x1F` / `0x2B` white.
- **Text**: `#E3E2E9` primary, `#C4C6D0` secondary.

## Shape
- Home banners and anything that previews them: **12 dp** corners (`tile_radius`), whatever their size.
- Panel controls: **20 dp** on every size (one radius, as in iOS); cards and rows: 20–24 dp. Pop-ups and sheets: **28 dp**. Buttons and chips: fully rounded. The notification panel itself has **square corners**, side or full screen.

## Layout
- **Nothing in a panel scrolls unless it is a list.** Grids fit the space they're given and page extra items (vertical swipe, dots at the side).
- Panel grids use modules of about 60 dp. A single-cell control is a circle (icon only); larger ones are rounded rectangles with the shared corner. Icons sit straight on the control, never in a second shape.
- Grids use one tile style everywhere; a control looks the same folded, unfolded, side panel or full screen. Default sizes share one rhythm (controls two cells wide; sliders a full-width bar or a slim upright pill).
- Automatic column counts are even, so two-wide items fill rows edge to edge.
- Spacing steps: 4, 8, 12, 16, 24 dp. 8 dp between grid items.

## Stores and menus
The banner store, wallpapers, banner editor and every long-press or ⋮ menu share one look (`Marquee.kt`), taken from the app icon: evening ink `#14162F`, dusk `#1E2146`, one ember accent `#FF9A62`, cream text `#FFF6E6`.
- **Artwork leads**: walls of pictures 4 dp apart, square corners, no cards around them. A banner shown "as on Home" keeps Home's corners.
- **Lettering**: condensed bold for screen titles, sections, views and menu names; no chips or pills.
- **One recurring shape, the lean** (the angle of the banners in the icon): the mark beside the chosen view and the ends of the main button. Nowhere else.
- **Menus**: a 48 dp header with the name on the left and the normal app icon on the right, on that icon's own colour; a pinned website shows its own saved icon. Common actions are an icon row, the rest a list. Destructive actions are coral. No artwork in the header: banners already spell the name.

## Icons
- One 1.5 dp line on a 24 dp grid, round ends, soft corners, at most one small filled dot. No solid shapes, no second tone. An arrow into a tray means download or share, never "dock".
- The × of an item in edit mode is centred on the item's corner curve, half outside.

## Motion
- Anything that changes place or size glides (300 ms, emphasised ease, `PathInterpolator(.2, 0, 0, 1)`); new items fade in. Respect Android's animator scale (`MotionUi.duration`).

## Pop-ups and choices
- Material 3 dialogs in the shared `Theme.AniHome.Dialog` style: raised surface, 28 dp corners, sentence-case accent buttons.
- One choice among ≤ 4: segmented buttons; more: chips. A setting that changes how something looks gets **one live preview** that updates as you choose.
- Actions offered once, in one place: a row of equal choices (icon above label) rather than mixed buttons.

## Words
- Plain sentences, sentence case, no jargon. Say what happens and where it's stored.
