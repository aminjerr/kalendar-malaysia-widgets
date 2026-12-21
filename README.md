# KALENDAR MALAYSIA, Native Home Screen Widgets

Companion native (Capacitor) untuk PWA KALENDAR MALAYSIA sedia ada.
PWA kekal aplikasi utama dan deployment GitHub Pages tidak diubah.
Widget hanya tersedia selepas companion app ini dipasang.

Empat widget, Android (Kotlin + Jetpack Glance) dan iOS/iPadOS
(SwiftUI + WidgetKit): Kalendar Harian, Waktu Solat, Kalendar Bulanan,
Cuti Akan Datang. Satu snapshot JSON (`src/widget-data.schema.json`)
dibina oleh bridge web dari data app sebenar, disimpan dalam DataStore
(Android) / App Group (iOS). Widget tidak membaca localStorage dan
tidak menggunakan data dummy; sebelum app dibuka sekali, empty state
dipaparkan.

## Status jujur
Pakej v2: bridge diselaraskan dengan app v1.2.0 (field titleMs/titleEn),
skrip install dibaiki (path native, MainActivity automatik, manifest,
minSdk 26, Kotlin + Compose untuk Glance), dan workflow GitHub Actions
disediakan untuk build APK Android debug tanpa Android Studio.
Hari Gaji sengaja TIDAK dimasukkan dalam widget.
Build native masih BELUM disahkan pada peranti: jalankan workflow,
pasang APK, kemudian ikut senarai ujian dalam `docs/TESTING.md`.
iOS masih memerlukan Mac, Xcode dan Apple Developer Program.

## Mula pantas
Cara paling senang, tanpa Android Studio:
1. Push folder ini ke repo GitHub baharu (repo berasingan dari PWA).
   Pindahkan `docs/github-workflow-build-android.yml` ke
   `.github/workflows/build-android.yml` dalam repo tersebut.
2. Tab Actions > "Build Android Widget APK" > Run workflow.
3. Bila hijau, muat turun artifact APK, pasang dalam telefon Android.
4. Buka app sekali, pilih negeri/zon, kemudian tambah widget dari
   long-press Home Screen > Widgets.

Cara manual:
```bash
npm install
node scripts/sync-pwa.mjs pwa-source
npx cap add android   # dan/atau, pada Mac: npx cap add ios
node scripts/install-native.mjs
npx cap sync
```
`pwa-source/` ialah salinan app v1.2.0 untuk build standalone. Bila app
PWA dikemas kini, ganti `pwa-source/index.html` dengan versi baharu.

## Struktur
- `docs/` audit, pelan fail, kontrak data, build, ujian
- `pwa/widget-bridge.js` snapshot + deep link, disuntik ke salinan native
- `src/` jenis TypeScript, JSON Schema, contoh snapshot
- `native/android/` modul Glance, repository DataStore, WorkManager JAKIM refresh
- `native/ios/` plugin Capacitor, WidgetKit extension, entitlements
- `scripts/` sync PWA, pasang modul native, sahkan snapshot

ONE APP. ONE DATA SOURCE. FOUR WIDGETS. TWO ECOSYSTEMS.
