# KALENDAR MALAYSIA — Standalone Android App & Native Widgets

Standalone Android application (`my.kalendarmalaysia.app`, **APK v1.3.0**) built with **Capacitor 6**, **Kotlin**, **Jetpack Glance**, **DataStore**, **WorkManager**, and **AlarmManager**, bundling **KALENDAR MALAYSIA v1.2.1** for offline-first use.

The original web app (`Calendar`) remains the primary source of truth for UI, Malaysian public/state/school holidays, Hijri date, and JAKIM e-Solat prayer times.

## What Is Included

- **Bundled Web App (v1.2.1)** in `pwa-source/` with branding icons; external analytics beacon and service worker are stripped/disabled in the native APK copy only.
- **iOS Modern Glass App Theme (`data-style="ios"`)**:
  - Default **iOS (Kaca Moden)** theme supporting both **Light** and **Dark OLED** modes with frosted translucent navigation bar, floating glass bottom tab bar, elevated rounded cards, segmented controls, and bottom sheets with grabber handles.
  - Switchable anytime between **iOS (Kaca Moden)** and **Klasik** in **Settings → Paparan → Gaya antara muka**.
- **Fullscreen Native-Feel Mobile Layout**:
  - Fixed viewport (`100dvh × 100vw`) with no outer vertical/horizontal page scrolling, internal panel tab switching, smooth hidden-scrollbar internal scrolling where needed, and disabled unnecessary text selection (form inputs remain editable).
- **In-App Live 4-Widget Preview (`Widget` view)**:
  - Interactive live preview of all 4 Android home screen widgets using real calendar and JAKIM zone data, with **Auto / Cerah / Gelap** glass modes, **Luas / Padat (2×2 phone grid)** sizing (defaults to **Padat** on phones), 4 test wallpapers, and wallpaper-aware contrast.
- **4 Native Jetpack Glance Widgets — Ultra-Clear Liquid Glass** (supporting Light & Dark themes, compact scaling, and resizable down to **110×110dp**):
  1. **Kalendar Harian (Daily Calendar)** — Gregorian & Hijri date, holiday/school badge, today's events.
  2. **Waktu Solat (Prayer Times)** — Current prayer, next prayer highlight, all 5 daily prayers, countdown, and sync timestamp.
  3. **Kalendar Bulanan (Monthly Calendar)** — Full month grid, today highlight, holiday/event markers, and monthly holiday count.
  4. **Cuti Akan Datang (Upcoming Holidays)** — Next public/state holiday, remaining days, and additional upcoming holidays.
  - *Note:* Android launchers do not support real-time backdrop blur behind `Glance AppWidget` / `RemoteViews`, so native widgets use layered translucent XML drawables with diagonal specular sheen and hairline rims matching the in-app preview.
- **Native Prayer-Time Notifications (`AlarmManager`)**:
  - Uses the shared `DataStore` 14-day JAKIM prayer snapshot (consistent with app and widgets).
  - Individual toggles for Subuh, Zohor, Asar, Maghrib, and Isyak driven directly from the app's Settings screen.
  - Bounded 7-day scheduling with deterministic request codes (no duplicate alarms).
  - Reschedules automatically on app sync, JAKIM refresh, device reboot, app update, clock change, and timezone change (`BootReceiver`).
  - Uses exact alarms when permitted on Android 12+, with safe inexact fallback.
- **Offline-First & Background Sync**:
  - App launches directly from bundled `www/` with no browser required.
  - `WorkManager` refreshes JAKIM e-Solat every 6 hours when connected, updates all 4 widgets, and reschedules prayer alarms without overwriting valid cached data on failure.
- **Native Shell Polish**:
  - System bars matching KALENDAR MALAYSIA branding, `kalendar://` deep links from widgets and notifications, hardware back button handling, and external URL opening in the system browser.

## Versioning

- **Android APK (`package.json` → `versionName`)**: **`1.3.0`**
- **Bundled Web App (`pwa-source/index.html` → `KM_META.version`)**: **`1.2.1`** (data updated `2026-12-21`)
- **Android `versionCode`**: incremented automatically on each GitHub Actions build via `APP_VERSION_CODE: ${{ github.run_number }}`.

## Web Preview

```bash
npm install
npm run build
npm run dev
```

Runs the Express static server (`server.js`) serving synced `www/` on port `3000`.

## Automated Build (GitHub Actions)

The workflow `.github/workflows/build-android.yml` builds the Android APK without needing Android Studio locally:

1. Push to `main` (or run **Actions → Build Android APK → Run workflow**).
2. The workflow validates the sample widget snapshot, syncs `pwa-source/` into `www/`, adds the Android platform, installs native widgets/notifications/icons, runs `npx cap sync android`, and compiles:
   - **Debug APK**: always uploaded as artifact `kalendar-malaysia-debug-apk`.
   - **Signed Release APK**: built and uploaded as `kalendar-malaysia-release-apk` when all signing secrets are configured.
3. Tagging `android-v*` (e.g., `android-v1.3.0`) creates/updates a GitHub Release with the built APK(s) attached.

### Release Signing Secrets (Optional)

Add these in **GitHub → Settings → Secrets and variables → Actions** to produce a signed release APK (never commit keystores or passwords):

| Secret | Description |
| :--- | :--- |
| `KEYSTORE_BASE64` | Base64-encoded `.jks` / `.keystore` file |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Private key password |

## Local Build Instructions

Requires **Node.js 22+**, **JDK 17**, and **Android SDK (API 26+)**.

```bash
npm install
npm run validate:sample
node scripts/sync-pwa.mjs pwa-source
npx cap add android
node scripts/install-native.mjs
npx cap sync android
cd android && ./gradlew assembleDebug
```

Debug APK output: `android/app/build/outputs/apk/debug/app-debug.apk`.

To update the bundled web app later, copy the latest files from `aminjerr/Calendar` (`index.html`, `manifest.json`, `sw.js`, and `*.png`) into `pwa-source/` and re-run `node scripts/sync-pwa.mjs pwa-source`.

## Installation on Android

1. Download the APK artifact from GitHub Actions (or GitHub Releases).
2. Open the APK on your Android device (Android 8.0 / API 26 or newer) and allow installation from unknown sources if prompted.
3. Open **KALENDAR MALAYSIA** once, choose your state and JAKIM zone, and optionally enable prayer reminders.
4. Long-press your Home Screen → **Widgets** → add any of the 4 KALENDAR MALAYSIA widgets (resizable down to **110×110dp**).

## Verification Status & Known Limits

- Web build (`npm run build`), Express server syntax (`node --check server.js`), inline JS syntax, widget snapshot validation (`validate:sample`), and Android XML resource parsing all pass.
- Run the **Build Android APK** GitHub Actions workflow and test on a physical Android device (see `docs/TESTING.md`) before distributing a release.
- Holiday and school calendar data currently covers **2026–2027** (from `aminjerr/Calendar` v1.2.1).
- Exact alarm timing on Android 12+ depends on the system "Alarms & reminders" permission; otherwise reminders use approximate Doze-friendly alarms.
- iOS (`native/ios/`) still requires a Mac, Xcode, and Apple Developer Program.
