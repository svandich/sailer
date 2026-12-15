<p align="center">
  <img src="docs/icon.svg" width="96" alt="Sailer logo">
</p>

# Sailer

An Android app for [U-Cursos](https://www.u-cursos.cl), Universidad de
Chile's course platform. Sailer shows the real U-Cursos site, so nothing is
missing, and adds what a phone needs on top.

**Website:** [sailer.erz.cl](https://sailer.erz.cl)

## Features

- **Sign in once.** A native sign-in form. If your session expires or the
  network drops, Sailer signs back in on its own.
- **Encrypted credentials.** Your password is stored with AES-256 and an
  Android Keystore key that never leaves your phone. It isn't included in
  backups.
- **Native calendar.** Your schedule (Horario) and every course's calendar
  as Summary, Agenda, Day, Week and Month views sized for a phone, with
  holidays.
- **QR attendance.** For whoever takes the roll: a full-screen scanner that
  checks students in instantly.
- **Your courses one tap away.** A side menu with your favorites, this
  semester's courses, communities and institutions.
- **Your theme and language.** Light or dark, Spanish or English, kept even
  after you sign out.

## Install

Requires Android 7.0 or newer.

- **F-Droid (recommended, updates automatically):** in F-Droid, go to
  Settings → Repositories, tap **+** and add
  `https://sailer.erz.cl/fdroid/repo`.
- **APK:** download the latest release from
  [sailer.erz.cl/apk](https://sailer.erz.cl/apk/) or the
  [releases page](https://github.com/svandich/sailer/releases). You'll need
  to allow installing unknown apps, and update by hand.

## Privacy

- Your password is only ever sent to u-cursos.cl, over HTTPS, through the
  site's own sign-in form.
- No analytics, ads or trackers. Sailer has no servers of its own.
- Certificate errors are never ignored.
- Signing out from the menu (Salir) deletes your saved credentials. Your
  theme and language settings stay on the phone.

## Help

Found a bug or have an idea? [Open an issue](https://github.com/svandich/sailer/issues).

Working on the code? See [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

---

Sailer is an independent project and is not affiliated with Universidad de
Chile or U-Cursos.
