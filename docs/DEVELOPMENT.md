# Sailer — development

Technical notes for working on Sailer. For what the app is and how to
install it, see the [README](../README.md); for colors, logo and type, see
[DESIGN.md](DESIGN.md).

Sailer is a from-scratch Android client for [u-cursos.cl](https://www.u-cursos.cl).

## Scope

Sailer draws u-cursos.cl's pages natively, reading the site's own HTML with
the session of its `WebView`; whatever has no native version opens in that
`WebView`. The parts:

- **Its own native login screen** instead of showing u-cursos.cl's login
  page directly.
- **Securely saved credentials**, so a network failure or an expired session
  can be recovered from automatically, without the user re-typing their
  password every time they open the app.
- **A native calendar** (`ui/CalendarActivity`) for the site's Horario
  (`/usuario/<id>/horario/`) and every course's Calendario tab: Resumen,
  Agenda, Día, 3 Días, Semana and Mes sized to the phone (the site's week table is
  wider than the screen), built from the calendar's own iCal export plus its
  month page for holidays (`calendar/CalendarRepository.kt`). Configuración
  and Coordinador still open in the WebView.
- **Native pages** (`page/`, `ui/page/`) for every other section, see below.

## Native pages

1. `page/SiteRoutes.kt` decides by URL whether a page is native, a download,
   or left to the WebView (answering surveys and tests, joining a community,
   tagging photos, taking attendance).
2. `page/SiteClient.kt` fetches it with the WebView's cookies.
3. `page/PageParser.kt` turns the HTML into a `SitePage`: a list of `Block`s
   (rows, posts, fields, bars, photos, forms...). It goes by the site's shared
   markup, not by section, so a new section usually needs nothing new.
   A page where it recognises nothing opens in the WebView.
   `page/ChartReader.kt` gets the data of the site's charts out of its scripts.
4. `ui/page/PageFragment.kt` shows it, inside `HomeActivity` or
   `PageActivity`; `PageAdapter` draws the blocks.

Forms: `FormReader` reads them into a `SiteForm`, `FormState` holds what's
filled in, the site's rules (what shows when, what's required) and what gets
sent, and `ui/page/FormView` draws them. Dates are sent as the epoch seconds of
midnight in Chile. A form with an input that isn't understood, or a rich text
with formatting the app would lose, opens in the WebView instead. So does any
form in a test or a coevaluación: there is only one chance to answer them.

On/off switches are only native in Mis Canales. Elsewhere they publish or hide
things for everyone, so they're left to the site.

Tests (`./gradlew testDebugUnitTest`) use the site's markup with made-up
content. Never add real pages: they carry people's data.

## How login works

u-cursos.cl has no public login API — authentication is a normal HTML form
at `https://www.u-cursos.cl/login`. Sailer uses that same form (so it
doesn't depend on an undocumented API) but drives it programmatically:

1. The user enters their username/password in Sailer's own form
   (`LoginActivity`).
2. `auth/UCursosAuthenticator.kt` loads the real `/login` page in a `WebView`
   (hidden, in `LoginActivity`; the visible one, in `HomeActivity`), fills in
   the page's own form fields via JavaScript, and submits that real form —
   Sailer never talks to a login endpoint directly.
3. On success, the username/password are saved with
   `auth/SecureCredentialStore.kt`, and the site's session cookie (set by
   u-cursos.cl itself) takes over for normal browsing in `HomeActivity`.
4. On a later launch, `HomeActivity` loads u-cursos.cl directly using the
   persisted session cookie. If that fails — network error, HTTP 5xx, a
   redirect back to `/login`, or u-cursos.cl rendering its public logged-out
   frontpage (both mean an expired session) — it automatically retries by
   replaying the saved credentials through step 2, with a few backed-off
   attempts. If that still doesn't get past `/login`, the saved credentials
   are treated as no longer valid and the user is sent back to the native
   login screen (pre-filled with their username) rather than looping forever.
   If it's a pure network problem (all retries also fail to load anything),
   an offline screen with a manual retry button is shown instead.

## Credential storage

`auth/SecureCredentialStore.kt` stores the username/password in
[`EncryptedSharedPreferences`](https://developer.android.com/topic/security/data)
(`androidx.security.crypto`), which:

- Encrypts both keys and values with AES-256, using a master key generated
  and held in the **Android Keystore** — the key material itself never
  leaves secure OS/hardware-backed storage and is not extractable.
- Is excluded from Android Auto Backup (`android:allowBackup="false"` in the
  manifest), so credentials never leave the device via a cloud/ADB backup.
- Only decrypts on-device, by this app, while unlocked — not recoverable
  from a copy of the raw file alone.

Credentials are only ever sent to `https://www.u-cursos.cl/login` itself (via
the real login form, over HTTPS), never to any third party. SSL errors are
never bypassed (`WebViewClient.onReceivedSslError` is deliberately left at
its default, connection-cancelling behavior).

## Building

Requires Android Studio, or just the Android SDK on the command line — no
particular JDK version is required beyond what Gradle 9.7.1/AGP 9.3.1 already
need (this has been verified: the project builds a real debug APK end to end
with `./gradlew assembleDebug`, including on a JDK as new as 26; Android
Studio also just uses its own bundled JDK for Gradle by default regardless of
what's on your system).

0. On Arch Linux, `./scripts/install-android-studio.sh` installs Android
   Studio and the SDK components this project needs (`platform-tools`,
   `platforms;android-34`, `build-tools;34.0.0`) — run it yourself in a real
   terminal (sudo/AUR confirmation required), then open a new terminal before
   continuing.
1. Open the `sailer/` folder in Android Studio, or run `./gradlew
   assembleDebug` directly (the wrapper here is a real, working Gradle 9.7.1
   wrapper).
2. Run on a device or emulator with network access to `www.u-cursos.cl`.

Release builds (`./gradlew assembleRelease`) are signed only when a
git-ignored `keystore.properties` exists; publishing to GitHub and the F-Droid
repo is described in `docs/FDROID.md` of the `sailer-web` repo.

Note: AGP 9+ has Kotlin support built in, so there's no separate
`org.jetbrains.kotlin.android` plugin in these build files (it now errors if
present) — see the comments in `build.gradle.kts` / `app/build.gradle.kts` if
you're used to the older two-plugin setup.

## Project layout

```
app/src/main/java/cl/erz/sailer/
  SailerApplication.kt        - enables WebView debugging in debug builds
  auth/
    SecureCredentialStore.kt  - Keystore-backed encrypted credential storage
    UCursosAuthenticator.kt   - drives the real login page through a WebView
    LoginResult.kt            - Success / InvalidCredentials / NetworkError / Unexpected
  calendar/                   - iCal + month-page loading, event model, event colors
  page/                       - the site's pages and forms: fetching, reading, routes, downloads
  settings/
    AppSettings.kt            - language/theme choices, applied natively and to the site
    AppTheme.kt               - the themes and modes to choose from
  site/
    SiteMenu.kt               - reads the site's side menu into the native drawer
    SiteIcons.kt              - loads and caches icons, avatars and photos
    SitePlace.kt              - a course's name and sections
    SvgText.kt                - text in the site's SVGs, for AndroidSVG
    Trackers.kt               - what the site's pages aren't allowed to load
  ui/
    WelcomeActivity.kt        - first launch: language, then theme, then LoginActivity
    LoginActivity.kt          - native login form
    HomeActivity.kt           - hosts u-cursos.cl in a left-drawer shell, auto-recovers on failure
    SailerActivity.kt         - base of every screen but the scanner: applies the theme
    SettingsActivity.kt       - language/theme preferences (opened from the drawer)
    ThemePickerActivity.kt    - swipe through the themes, seen on small phones
    AboutActivity.kt          - version and the site's legal links
    SectionSelector.kt        - the section menu in the top bar
    page/                     - native pages, forms, charts, the photo and PDF viewers
    CalendarActivity.kt       - native Horario / course Calendario (+ ui/calendar/ views)
    AttendanceScannerActivity.kt - QR attendance scanner
    theme/Palette.kt          - every color native drawing uses (see DESIGN.md)
    theme/ThemePreview.kt     - the small phone that shows a theme
    theme/ThemePicker.kt      - the swipe through them, for ThemePickerActivity and WelcomeActivity
    theme/SeaView.kt          - the boat sailing behind WelcomeActivity and LoginActivity
```

## Language and theme

u-cursos.cl's own footer "Tema"/"Idioma" pickers are
hidden (injected CSS on `#footer li.conf`) and replaced by a native
**Ajustes** screen in the drawer. The choices are stored on the device (theme
in the default SharedPreferences, language as AppCompat's per-app locale), so
they survive logouts and relogins. After every logged-in page load,
`HomeActivity` compares them against the site's `kernel.theme` / `kernel.lang`
and re-applies any mismatch through the site's own switch URLs
(`?theme=<focus|focus-dark|classic|classic-dark>`,
`?_hook=lang&lang=<es|en>`). This matters because each relogin wipes all
cookies and starts a new server session, which resets both on the site.

A theme (`AppTheme`) is a style (`Theme.Sailer` for Ralsei,
`Theme.Sailer.UCursos`, `Theme.Sailer.Classic`, `Theme.Sailer.Cobalt2`); `ThemeMode` is the night mode. `SailerActivity` sets the style and
recreates screens left open behind Ajustes when it changes; AppCompat handles
the mode. The site's own pages are shown in `focus` or `focus-dark`, whichever
matches the mode. To add a theme: its colors in `values/` and `values-night/colors.xml`,
a style, a launcher icon with its `activity-alias` in the manifest, and its
`AppTheme` entry.

The launcher icon follows the theme: `settings/LauncherIcon` enables that theme's
`activity-alias` once the app is out of sight. All open `HomeActivity`; the
default one is named `.ui.MainActivity`, as the activity was up to 1.1.0, to keep
existing home screen icons. Some launchers drop the icon from the home screen
when it changes (the app list always has it).

`WelcomeActivity` is shown once, to whoever has no saved login and hasn't been
through it (`AppSettings.isWelcomed`). To see it again without losing your login,
install a copy with another `applicationIdSuffix`.

The theme is picked in `ThemePickerActivity` (or `WelcomeActivity`), with
`ThemePicker`: one phone per theme, drawn by `ThemePreview` from the theme's `Palette`, on a screen that blends its own colors
between the two themes the swipe is at. A new theme shows up there by itself.

## Conversations and lists

- A forum's page always brings its whole list; with `id_mensaje` in the address,
  `PageParser.thread` keeps only that conversation. Each message's parent is in
  its `ul.menu a[href^=#mensaje_]`. `ui/page/ThreadLines` draws the tree,
  `PageAdapter.fold` hides a branch.
- `PageFragment.Spot` is where a list was: the row at the top and how many pages
  it took to get there. It's used when a list reloads and, through the saved
  state, when Android closes the app.

## Trackers

`site/Trackers.kt` answers the requests to the hosts it blocks with an empty
file, and replaces only the socket that counts who's online: live comments use
another one. The libraries' own telemetry (WebView metrics, ML Kit) is turned off
in the manifest.

## Drawer and site chrome

`HomeActivity` is a `DrawerLayout` + `MaterialToolbar` + `NavigationView`
whose menu is built in code (`renderDrawer`) from the site's own side menu:

- `site/SiteMenu.kt` holds `EXTRACT_JS`, which reads the page's `#menu` after
  every logged-in load and posts it as JSON through a
  `WebViewCompat.addWebMessageListener` bridge (`sailerBridge`, u-cursos
  origins only). Font Awesome glyph icons are drawn to PNG in the page (the
  font is licensed; never bundle it). `site/SiteIcons.kt` loads and caches
  the SVG icons (AndroidSVG, `cacheDir`). The last menu is cached in
  `cacheDir/site_menu.json`, so a cold start already shows it.
- Pulling the drawer down runs `SiteMenu.REFRESH_JS`: it fetches the home page
  and swaps its `#menu` and `#doodle` into the current one, without reloading it
  (something may be half written there), then reads them as usual.
- Order: header (avatar and name → profile; the site's `#doodle`, if there is
  one, beside them), Inicio, Mi Horario, the site's sections (Favoritos,
  the semester's courses, Comunidades, Instituciones; `li.sel` is
  highlighted, sub-lines via `itemMaxLines=2`), Contacto, Ajustes, Acerca
  (`AboutActivity`; footer links open through `HomeActivity.EXTRA_URL`),
  Salir.
- The site's header, menu, footer and blur overlay are hidden by
  `HIDE_SITE_CHROME_JS`, injected with `addDocumentStartJavaScript`.
- **Salir** is a real logout: confirm dialog → clear `SecureCredentialStore`
  and the menu/icon caches → load the site's logout URL → `isLoggingOut`
  sends the next page load to `LoginActivity` (no auto-relogin).
  `AppSettings` is kept.
- Not done yet: Ajustes from `LoginActivity`, editing Favoritos.

## u-cursos.cl quirks

- Every page defines a global `kernel` (`theme`, `lang`, `login`, `csrf`,
  `ruta_web`…). Logged-out pages have `body.deslogeado`.
- Theme: `?theme=<focus|focus-dark|classic|classic-dark>` on any page sets a
  one-year, non-HttpOnly `theme` cookie (so `CookieManager` can set it too).
  Default `focus`.
- Language: `?_hook=lang&lang=<es|en>` on any page → 302 back. It's stored
  in the server session, not a cookie, and **needs a Referer header** (400
  without one), so Sailer navigates with `location.href`. Default `es`.
- After a language switch the page shows `#maviso` offering to make it the
  account default (`?_hook=lang&lang=!`). That default does not make new
  sessions start in that language, and the offer comes back after every
  switch. Sailer accepts it once per language
  (`AppSettings.siteDefaultLanguage`) and hides it afterwards.
- Page chrome: `h1#header` + `a#toggler`; side menu `#menu` =
  `ul#contenedor_opciones` (Compartir/Recargar under `.pwa`,
  `#widget_buscador form`, `#widget_perfil a`, `li.contact a`,
  `li.logout a` = `/logout?csrf=…&accion=salir`) + `#modulos > div` sections
  (`#favoritos`, `#cursos`, `#comunidades`, `#instituciones`; rows
  `li > a > h1 > img + span`, optional `h2` sub-line, current row `li.sel`).
  Footer links: `/m/paginas/terms|privacy|a11y`.
- Menu icons are SVGs on static.u-cursos.cl, often `width/height=100` with no
  viewBox: AndroidSVG needs `setDocumentWidth("100%")` or it crops them.
- The site replaces `String.prototype.trim` with a broken one (keeps a
  trailing space). Use regexes in injected JS.

## Attendance scanner

The site's flow is `…/asistencias2/attendance_warning?id=…` → "Comenzar!" →
`attendance_take?id=…`. `HomeActivity` intercepts `attendance_take` and opens
`ui/AttendanceScannerActivity`: CameraX + bundled ML Kit barcode scanning,
full screen, a back button, a front/back camera switch
(`scanningCameras()` drops MONOCHROME/NIR sensors such as a face-unlock IR
camera, keeping one camera per side) and a bottom sheet of present students.

The real page runs in a hidden (INVISIBLE, full-size) WebView: scanned codes
go to its `attendance.check(id)` (its own ok/wrong feedback stubbed out) and
the list is read from `ul.integrantes > li` (visible = present, class
`enviado` = saved on the server). jQuery `:visible` works in the hidden
WebView.

**Testing:** loading `attendance_take` has server effects: it notifies
students and turns "Sin Información" into "Inasistente". Only test on an old
event that has already been started. The "new student" path is untested,
because it would mark a real student present.

`HomeActivity`'s camera permission grant for other pages is still there.
Missing: `onShowFileChooser` for uploads.

## Native calendar

`HomeActivity` intercepts `/usuario/<id>/horario/[mode]` and
`<course>/calendario/[mode]` (modes `resumen|agenda|dia|semana|mes`; not
`calendario/o/<id>`, `configuracion`, `evento` or `coordinador`) and opens
`ui/CalendarActivity`. A course's **Calendario** is the same module as the
personal Horario. `HomeActivity.EXTRA_IN_WEBVIEW` loads a calendar URL in
the WebView without interception ("Ver en el sitio", Agregar Evento,
Coordinador/Configuración).

Data (`calendar/CalendarRepository`, `HttpURLConnection` with the WebView's
cookies):

- `<base>ical` has every event of all time. Schedule blocks have an IMAGE
  under `/cargos/` and SUMMARY `Tipo - Curso\nSalas`; hand-added events are
  `Título - Fuente`. Times are UTC; commas come out as `$1`.
- Holidays only exist in HTML: `<base>mes?fecha=` cells
  `<li class="amost warn">`. That page is **ISO-8859-1** (the iCal is
  UTF-8). It also has the "Agregar Evento" link (missing for students in a
  course) and extra tabs.
- `/api/0/usuario/_/horario/persona?todos=1` only has the current semester's
  classes and no community events, so it isn't used.

Colors follow the site's `rainbow-<hue>` formulas (see DESIGN.md). The
site's hue algorithm is unknown, so Sailer hashes its own key: the course in
Horario, the event type in a course Calendario.

Site behavior worth knowing: "+" opens the site's `evento?fecha=` form (it
does not prefill the date, and its date picker ignores taps on days outside
the month). Guardar lands on `horario/detalle?id=` (stays in the WebView).
Borrar is on `evento?id=` behind a JS `confirm()` and redirects to
`horario/resumen`, which is intercepted back to the native view.

## Documentation

All documentation other than the READMEs lives in `docs/`:

```
docs/DEVELOPMENT.md   this file
docs/DESIGN.md        colors, logo, type, shape (app + website)
docs/icon.svg         app icon (used by README.md)
docs/plan.md          roadmap (git-ignored, local only)
docs/notifications.md notifications research (git-ignored, local only)
```

`README.md` is for people who use the app: what it does, how to install
it, privacy. Anything about the code, building or internals goes here.
The website (sailer.erz.cl) and the F-Droid repo live in a separate repo,
`sailer-web`, with its own README and deploy notes.
