# Icon rules

This app uses a single icon family everywhere: **Material Icons (Rounded)** from
`androidx.compose.material:material-icons-extended` (Apache-2.0). Custom-drawn SVGs are
not mixed in; if the whole set is ever replaced, replace it everywhere at once.

## Rules

- **Grid & stroke:** draw on the standard 24dp icon grid with a uniform outline weight
  (the Rounded set's default ~2dp at 24dp), rounded caps and joins. No filled/duotone
  glyphs except for explicit selected states.
- **Color:** single-color glyphs tinted by the caller (`tint`), never multi-color.
  State (selected/disabled/active) is expressed by tint/fill changes, not by swapping
  to a different glyph.
- **Corners:** follow the Rounded family's corner treatment; do not mix sharp-corner
  or outlined-sharp variants (`Icons.Outlined.*`) with Rounded in the same surface.
- **Sizes (optical):**
  - inline/meta icons: 20dp
  - section headers: 22dp
  - icon buttons: 21dp glyph inside a 44–48dp touch target (`GlassIconButton`)
  - navigation: 24dp glyphs inside the bottom-nav item layout
- **Meaning first:** pick the glyph whose silhouette alone reads correctly at small
  sizes (e.g. tabs use labeled icons, section headers use category icons). No emoji,
  no illustration-style or pixel/duotone variants.
- **RTL:** prefer AutoMirrored variants for directional icons (e.g.
  `Icons.AutoMirrored.Rounded.ArrowBack`).

## Evaluation note (draw-icons)

The `draw-icons` Agent Skill (https://icons.ronykax.com/, Apache-2.0, Node-based SVG
generation from product rules + `ICONS.md`) was evaluated for a fully custom set.
It was not adopted: the app already has a consistent Rounded outline set in place, and
replacing only some surfaces with generated SVGs would break uniformity. Revisit only
as an app-wide icon replacement. The rules above follow the same philosophy
(product rules first, uniform weight/corners, render-and-check at small sizes).
