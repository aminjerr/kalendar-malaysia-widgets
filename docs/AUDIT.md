# Audit projek KALENDAR MALAYSIA (v1.1.0)

Tarikh audit: 20 Disember 2026. Sumber diaudit: `index.html`, `manifest.json`,
`sw.js`, `README.md`, `DESIGN.md` versi 1.1.0.

## Framework dan struktur
- Tiada framework, tiada build step, tiada package.json. Satu `index.html`
  (~253 KB) mengandungi CSS dan 4 blok skrip inline: data, core, prayer, app.
- Deployment: folder statik (GitHub Pages). Ikon PNG berada di folder sama.
- Tiada autentikasi, tiada backend sendiri, tiada akaun pengguna.

## Data dan API
- Cuti umum, cuti sekolah KPM, perayaan: data statik 2026-2027 dalam kod
  (`KM_HOLIDAYS`, `KM_SCHOOL`, `KM_FESTIVALS`), dikembangkan oleh
  `kmExpandHolidays()`, `kmExpandSchool()`, `kmExpandFestivals()`,
  digabung dan di-cache oleh `kmAllOfficial()`.
- Waktu solat: JAKIM e-Solat rasmi, POST form-encoded
  `period=duration&zone=XXXXX` dengan `datestart`/`dateend`, dinormalisasi
  dan divalidasi oleh `kmNormalisePrayer()` (zon mesti sepadan).
- Hijri: kiraan anchored kepada tarikh rasmi Malaysia, diganti dengan medan
  `hijri` JAKIM apabila data solat dimuatkan.
- 16 negeri/wilayah (`KM_STATES`), 60 zon JAKIM (`KM_ZONES`). Negeri
  menentukan cuti dan kumpulan sekolah (A/B); zon menentukan waktu solat.
  Kedua-duanya boleh berbeza dan memang direka begitu.

## Penyimpanan (localStorage, prefix `km_`)
- `km_settings`: `{state, zone, lang, theme, notify, installDismissedAt, ...}`
- `km_events`: acara peribadi (termasuk repeat daily/weekly/monthly/yearly)
- `km_prayer_<ZONE>_<YYYY-MM>`: cache solat sebulan
  `{days, bearing, serverTime, fetchedAt, source, error}`
- `km_fired`: rekod peringatan solat yang telah berbunyi
- Objek `store.get/set` ialah satu-satunya laluan tulis; `store.set` boleh
  dibalut oleh bridge untuk mengesan perubahan tanpa mengubah kod app.

## PWA
- `manifest.json`: standalone, shortcuts `?view=calendar|prayer|agenda`,
  ikon 192/512/maskable/apple-touch.
- `sw.js` v1.1.0: precache shell, network-first navigasi, cache-first aset,
  tiada cache untuk e-Solat (data solat tidak pernah dihidang basi oleh SW).
- Deep link sedia ada: `index.html?view=home|calendar|agenda|holidays|
  school|prayer|ramadan|events`. Widget native guna skema `kalendar://`
  yang diterjemah oleh bridge kepada `go(view)` yang sama.

## Kesimpulan kesesuaian Capacitor
Sesuai tanpa menulis semula app, dengan syarat:
1. Projek native ialah folder berasingan; folder PWA/GitHub Pages tidak
   diubah langsung.
2. `www/` untuk Capacitor dihasilkan oleh skrip sync yang menyalin PWA dan
   menyuntik `widget-bridge.js`; service worker dinyahaktifkan dalam
   salinan native sahaja (elak shell basi dalam WebView).
3. localStorage kekal sumber dalam app; snapshot JSON dihantar melalui
   plugin native ke DataStore (Android) / App Group (iOS) untuk widget.
   Widget tidak membaca localStorage.
