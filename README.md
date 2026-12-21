# KALENDAR MALAYSIA — Standalone Android App & Native Widgets

Standalone Android application (`my.kalendarmalaysia.app`) built with **Capacitor 6**, **Kotlin**, **Jetpack Glance**, **DataStore**, **WorkManager**, and **AlarmManager**, bundling **KALENDAR MALAYSIA v1.2.1** for offline-first use.

The original web app (`Calendar`) remains the primary source of truth for UI, Malaysian public/state/school holidays, Hijri date, and JAKIM e-Solat prayer times.

## What Is Included

- **Bundled Web App (v1.2.1)** in `pwa-source/` with branding icons; external analytics beacon and service worker are stripped/disabled in the native APK copy only.
- **4 Native Jetpack Glance Widgets** (supporting Light & Dark themes and responsive sizes):
  1. **Kalendar Harian (Daily Calendar)** — Gregorian & Hijri date, holiday/school badge, today's events.
  2. **Waktu Solat (Prayer Times)** — Current prayer, next prayer highlight, all 5 daily prayers, countdown, and sync timestamp.
  3. **Kalendar Bulanan (Monthly Calendar)** — Full month grid, today highlight, holiday/event markers, and monthly holiday count.
  4. **Cuti Akan Datang (Upcoming Holidays)** — Next public/state holiday, remaining days, and additional upcoming holidays.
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
  - Navy system bars matching KALENDAR MALAYSIA branding, `kalendar://` deep links from widgets and notifications, hardware back button handling, and external URL opening in the system browser.

## Automated Build (GitHub Actions)

The workflow `.github/workflows/build-android.yml` builds the Android APK without needing Android Studio locally:

1. Push to `main` (or run **Actions → Build Android APK → Run workflow**).
2. The workflow validates the sample widget snapshot, syncs `pwa-source/` into `www/`, adds the Android platform, installs native widgets/notifications/icons, runs `npx cap sync android`, and compiles:
   - **Debug APK**: always uploaded as artifact `kalendar-malaysia-debug-apk`.
   - **Signed Release APK**: built and uploaded as `kalendar-malaysia-release-apk` when all signing secrets are configured.
3. Tagging `android-v*` creates/updates a GitHub Release with the built APK(s) attached.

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
4. Long-press your Home Screen → **Widgets** → add any of the 4 KALENDAR MALAYSIA widgets.

## Verification Status & Known Limits

- Local XML/JSON validation was performed during integration, but the local Windows environment used for integration did not have Node.js or the Android SDK installed.
- Run the **Build Android APK** GitHub Actions workflow and test on a physical Android device (see `docs/TESTING.md`) before distributing a release.
- Holiday and school calendar data currently covers **2026–2027** (from `aminjerr/Calendar` v1.2.1).
- Exact alarm timing on Android 12+ depends on the system "Alarms & reminders" permission; otherwise reminders use approximate Doze-friendly alarms.
- iOS (`native/ios/`) still requires a Mac, Xcode, and Apple Developer Program.
