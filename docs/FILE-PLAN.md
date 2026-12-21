# Pelan perubahan fail

## Tidak diubah langsung
- Folder PWA sedia ada (`index.html`, `manifest.json`, `sw.js`, ikon) dan
  deployment GitHub Pages. Pengguna PWA tidak terjejas.

## Baharu dalam pakej ini (`kalendar-native-widgets/`)
| Fail | Tujuan |
|---|---|
| `package.json`, `capacitor.config.ts` | Projek Capacitor (appId `my.kalendarmalaysia.app`) |
| `scripts/sync-pwa.mjs` | Salin PWA ke `www/`, suntik bridge, matikan SW dalam native |
| `scripts/install-native.mjs` | Salin modul Kotlin/Swift ke projek `native/android/`/`native/ios/` yang dijana Capacitor |
| `scripts/validate-snapshot.mjs` | Semak snapshot ikut kontrak data |
| `pwa/widget-bridge.js` | Bina snapshot dari data app sebenar, hantar ke plugin, terima deep link |
| `src/widget-data.ts` | Jenis TypeScript + antara muka plugin |
| `src/widget-data.schema.json` | JSON Schema kontrak data v1 |
| `src/widget-data.sample.json` | Contoh snapshot (SGR01) untuk preview/ujian |
| `native/android/.../widget/*.kt` | 4 widget Glance, repository DataStore, WorkManager refresh, plugin Capacitor |
| `native/android/app/src/main/res/xml/widget_*_info.xml` | Metadata widget picker |
| `native/android/app/src/main/res/layout/widget_preview_*.xml` | Preview dalam widget picker |
| `native/ios/App/App/KalendarWidgetPlugin.swift/.m` | Plugin Capacitor iOS, tulis App Group |
| `native/ios/KalendarWidgets/*.swift` | WidgetKit extension: 4 widget, timeline, views |
| `native/ios/*.entitlements`, snippet plist/manifest/gradle | App Groups, URL scheme, dependencies |

## Diubah dalam projek yang dijana Capacitor (oleh skrip + langkah manual)
- Android: `AndroidManifest.xml` (receiver widget, intent-filter
  `kalendar://`), `app/build.gradle` (Glance, DataStore, WorkManager),
  `MainActivity.kt` (daftar plugin).
- iOS: tambah target Widget Extension dalam Xcode, App Groups pada kedua-dua
  target, URL scheme dalam Info.plist. Bahagian ini mesti dibuat dalam
  Xcode; skrip menyalin fail Swift dan mencetak langkah tepat.
