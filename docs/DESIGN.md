# Sailer design guide

The single reference for how Sailer looks, in the app and on
[sailer.erz.cl](https://sailer.erz.cl). A browsable version with live swatches
is at [sailer.erz.cl/design](https://sailer.erz.cl/design/)
(`site/design/index.html` in the `sailer-web` repo). When a value changes,
change it here, in `app/src/main/res/values*/colors.xml`, and in sailer-web's
`site/assets/site.css`
(`:root`) together. Paths are relative to the repo root.

## Personality

Calm, clear, nautical — without being a theme park. Sea green on near-black
carries the UI; a single rose ("the sail") is the only loud color, reserved for
the one thing you want tapped. Backgrounds are flat: no gradients. Minimal chrome, generous spacing, rounded shapes.

## Logo

A boat with two sails: a convex rose **mainsail**, a smaller **jib**, and a
curved hull. The gap between the sails is the mast — it's never drawn.
64×64 grid:

```
mainsail  M34 5C44 16 50 30 51 43H34Z
jib       M30 14C27 24 22 35 14 43H30Z
hull      M7 48H57C54 54 48 58 40 58H20C14 58 9 54 7 48Z
```

| Variant | Mainsail | Jib | Hull | Use |
|---|---|---|---|---|
| `logo.svg` (light bg) | Rose | Lagoon | Reef | Light surfaces, docs |
| `logo-on-dark.svg` | Rose | White | Lagoon | Dark surfaces, launcher icon (not over green: Rose disappears on it) |
| `logo-mono.svg` | currentColor | currentColor | currentColor | Notification icon, themed (Material You) icon, one-color print |

App: `drawable/ic_launcher_foreground.xml` (on-dark, over `#121212`
`ic_launcher_background.xml`), `drawable/ic_launcher_monochrome.xml`,
`drawable/loading_boat.xml` and `ui/theme/SeaView` (`sailerMainsail`, `sailerJib`,
`sailerHull`, so they follow the theme and day/night).

The launcher icon, and the boat inside the app, take the colors of the chosen
theme. The logo itself (website, store, docs) is always Ralsei's.

| Launcher icon | Background | Mainsail | Jib | Hull |
|---|---|---|---|---|
| Ralsei (the logo) | `#121212` | Rose | White | Lagoon |
| UCursos+ | `#222222` | `#E82C37` | White | `#73ADE8` |
| Classic | `#200908` | `#649DE8` | White | `#C62828` |
| Cobalt2 | `#193549` | `#FFC600` | White | `#0088FF` |

Rules: keep clear space of at least ¼ of the logo's width around it; never
recolor the mainsail to anything but Rose (except mono, and the themed icons above); don't add a mast
line, outline, or shadow; minimum size 16 px.

## Color

### Brand palette

| Token | Hex | Role |
|---|---|---|
| **Reef** | `#288075` | Status bar over Lagoon (dark), logo hull on light. `infoText` (light). |
| **Lagoon** | `#369E80` | The app's top bar in dark, with white text; the web's buttons and wave; logo hull on dark. `colorPrimary` (night). White on it is 3.3:1: fine for titles, not for small text. |
| **Foam** | `#A9D3DD` | `infoText` (night). |
| **Rose** | `#E36F9A` | The accent in dark, and the logo's mainsail. One primary action per screen (FAB, main CTA), highlights, tab indicator. Text on it is black. `colorAccent`. |
| **Berry** | `#A8325F` | Rose for *text* on light backgrounds (6.4:1 on white). Not used by the app now: Ralsei Light has its own accentText. |
| **Sunsail** | `#F2A63A` | The scanner's "pending" (`scannerPending`). |

### Signals

| Token | Hex | Role |
|---|---|---|
| **Beacon** | `#D31E17` | "Now" line in calendars, destructive emphasis. `now`. |
| **Error** | `#C62828` / night `#EF9A9A` | Error text. `errorText`. |
| **Kelp** | `#2BB673` | Success / confirmed (scanner OK, checkmarks). `scannerOk`. |
| **Coral** | `#E5484D` | Failure over dark (scanner wrong). `scannerWrong`. |
| **Warn container** | `#FFF9D5` on `#8A6D00` / night `#484417` on `#D8C766` | Holidays, soft warnings, the expired session notice. |

### Semantic roles (what code should use)

These are the values of the app's default theme, **Ralsei**; see "Themes" below.
The website always uses the dark column, the app's default, whatever the system's mode.

| Role | Light | Dark | Android attr / color | CSS var |
|---|---|---|---|---|
| primary | `#1B9878` | Lagoon | `colorPrimary` | `--primary` |
| toolbar | `#42B379` | Lagoon | `sailerToolbar` | `--lagoon` |
| onToolbar | `#FFFFFF` | `#FFFFFF` | `sailerOnToolbar` | — |
| primaryDark, status bar | `#219C6D` | Reef | `colorPrimaryDark` (`statusBar`) | `--reef` |
| accent | `#FB9DA2` | Rose | `colorAccent` | `--accent` |
| accentText | `#E2556A` | Rose | `sailerAccentText` (`accentText`) | `--accent-text` |
| onAccent | `#FFFFFF` | `#000000` | `sailerOnAccent` | `--on-accent` |
| background | `#FFFFFF` | `#121212` | `windowBackground` | `--bg` |
| surface | `#FFFFFF` | `#1E1E1E` | `sailerSurface` | `--surface` |
| surfaceAlt | — | `#181818` | — (web only for now) | `--surface-alt` |
| onSurface | `#000` @ 87% | `#FFF` | `sailerOnSurface` | `--on-surface` |
| onSurfaceMuted | `#000` @ 54–60% | `#FFF` @ 70% | `sailerOnSurfaceMuted` | `--on-surface-muted` |
| divider | `#E3E3E3` | `#333333` | `sailerDivider` | `--divider` |
| stripe | `#000` @ 3% | `#FFF` @ 5% | `sailerStripe` | — |

In Kotlin, read colors through `ui/theme/Palette`, never hardcode hex values.
In layouts, use the attribute (`?attr/...`), never `@color/...`: a color
resource doesn't follow the chosen theme.

### Themes

The app has four sets of colors, each light and dark. In Ajustes, Tema opens a
picker to swipe through them, with the mode (light, dark, as the system) below:

- **Ralsei**, the default (in dark): the roles above.
- **Classic**: u-cursos.cl's own colors, taken from its `focus` and
  `focus-dark` stylesheets (`classic_*` in `colors.xml`).
- **UCursos+**: our own version of Classic: a brighter red, with green on cream
  in light and blue in dark (`ucursos_*`).
- **Cobalt2**: Wes Bos's [editor theme](https://github.com/wesbos/cobalt2-vscode):
  yellow on deep blue.

| Role | Classic Light | Classic Dark | On the site |
|---|---|---|---|
| toolbar | `#C62828` | `#200908` | `#header` |
| status bar | `#9B1F1F` | `#140605` | — |
| primary | `#C62828` | `#649DE8` | the bar; links (its dark bar can't color controls) |
| accent, white text | `#2F8484` | `#375A7F` | `.boton` |
| accentText | `#8F6916` | `#649DE8` | links; on light, its darker gold (`#BB8A1D` is 3.1:1 on white) |
| background / surface | `#FFFFFF` / `#F7F7F7` | `#222222` / `#2A2A2A` | `body` / `#menu` |
| onSurface | `#333333` | `#EBEBEB` | `body` |
| divider | `#D5D5D5` | `#333333` | borders |
| ok / wrong / info | `#3C763D` / `#A94442` / `#31708F` | `#7CB67D` / `#E96462` / `#61A0BF` | `.ok` / `.wrong` / `.info` |

What UCursos+ changes:

| Role | UCursos+ Light | UCursos+ Dark |
|---|---|---|
| toolbar | `#E8512C` | `#E82C37` |
| status bar | `#CF2C20` | `#D02032` |
| accent, black text | `#C2E269` | `#73ADE8` |
| background / surface | `#FFFBEB` / `#FDF6DD` | as Classic |
| primary | `#72C247`, white text | `#73ADE8`, black text |
| accentText | `#7DBB3E` | `#70AEFF` |

Cobalt2 (`cobalt2_*`), dark from its `theme/cobalt2.json`; the light one is ours:

| Role | Cobalt2 Light | Cobalt2 Dark | In the editor |
|---|---|---|---|
| toolbar | `#193549` | `#122738` | activity bar, tabs |
| status bar | `#122738` | `#15232D` | title bar |
| primary, white text | `#0050A4` | `#0088FF` | buttons, links |
| accent, black text | `#FFC600` | `#FFC600` | badges, active tab |
| accentText | `#8A6500` | `#FFC600` | active tab |
| background | `#FFFFFF` | `#193549` | editor |
| surface | `#F1F6FA` | `#15232D` | side bar, widgets |
| onSurface | `#122738` | `#FFFFFF` | text |
| onSurfaceMuted | `#52687A` | `#AAAAAA` | muted text |
| divider | `#D3DFE8` | `#234E6D` | current line border |
| ok | `#1E7D00` | `#3AD900` | green |
| wrong | `#A22929` | `#FF628C` | red |
| info | `#0050A4` | `#9EFFFF` | cyan |
| now | `#FF0088` | `#FF628C` | red |

The status bar is a darker shade of the toolbar.

### Course / event colors

Calendar events use the site's "rainbow" formula, hue from a CRC32 of the
course (or event type): light `hsl(h 65% 90%)` background, `hsl(h 30% 36%)`
text; dark `hsl(h 25% 20%)` / `hsl(h 35% 62%)`. See `calendar/EventColors.kt`.

### Contrast checks

Lagoon on `#121212` 5.7:1 · Rose on `#121212` 6.3:1 ·
black on Rose 7.0:1 · Berry on white 6.4:1.

Ralsei Light's own colors were picked by eye and are under 4.5:1: white on its
toolbar 2.6:1, on its accent 2.0:1, on its status bar 3.5:1, on its primary
3.6:1; its accentText on white 3.7:1. The same goes for UCursos+ Light: white on its toolbar
3.7:1, on its primary 2.2:1; its accentText on its background 2.2:1.

## Typography

| Use | Face | Weight | Notes |
|---|---|---|---|
| Display (headings, brand wordmark, big numbers) | **Bricolage Grotesque** | 700–800 | Tight tracking (−2%). Never for body text. |
| Body & UI | **Inter** (web) / **Roboto** (app, system) | 400 / 500 / 600 | App keeps the system face for UI text. |
| Code / URLs | system monospace | 500 | |

Both faces are OFL-licensed and self-hosted on the site
(sailer-web `site/assets/fonts/`); no Google Fonts requests. For the app, Bricolage
Grotesque can be bundled as `res/font/` for titles (login screen, About,
empty states).

Web scale: h1 `clamp(2.5rem, 7vw, 4.5rem)`, h2 `clamp(1.75rem, 4vw, 2.5rem)`,
h3 1.2rem, body 1rem/1.6, small .875rem. Eyebrow labels: 0.8rem, 600,
uppercase, +12% tracking, Rose.

## Shape & space

- Radius: 8 (small: inputs, chips' inner parts), 16 (cards, sheets), 28 (hero
  blocks, dialogs), full pill for buttons and toggles.
- Spacing on a 4 px grid; screen gutter 16 px on phones, 32 px from 720 px.
- Buttons at least 48 px tall.
- Elevation: soft shadows; on dark, surfaces are told apart by their color and a
  divider border.

## Motion

- Waves: the loading animation (`loading_waves.xml`) and the site's hero
  footer drift horizontally — slow (14–22 s per cycle), linear.
- The boat bobs (±6–8 px, 3–6 s ease-in-out).
- Respect reduced motion (`prefers-reduced-motion`, Android "Remove
  animations") — stop both.

## Voice

Spanish first (Chilean, informal *tú*), English second. Short, friendly,
concrete. Sailing puns are allowed in headings only ("Súbete al bote",
"viento en popa"), never in buttons or errors. Always say Sailer is
independent and not affiliated with Universidad de Chile / U-Cursos.
