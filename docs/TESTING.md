# Ujian

## Telah diuji dalam persekitaran pembangunan ini (20 Dis 2026)
- Bridge snapshot terhadap app v1.1.0 sebenar (Chromium headless,
  negeri SGR, zon SGR01, acara peribadi, cache solat 14 hari):
  lokasi, Hijri 10 Rejab 1448H, acara hari ini, grid 42 sel dengan
  penanda federal+school pada 25 Dis, cuti seterusnya Hari Krismas
  (5 hari), cuti sekolah Kumpulan B, status live. Tiada page error.
- `scripts/validate-snapshot.mjs` terhadap snapshot contoh.
- `scripts/sync-pwa.mjs`: www terhasil, bridge disuntik, pendaftaran
  service worker dinyahaktifkan dalam salinan native sahaja.
- Sintaks JS semua skrip dan bridge (`node --check`).

## Belum diuji (memerlukan peranti/SDK sebenar, jangan dakwa lulus)
Android: tambah/buang/resize 4 widget, restart telefon, offline dan
online recovery, tukar zon JAKIM, tukar bahasa/tema, deep link setiap
widget, WorkManager refresh selepas 6 jam, widget picker preview.
iOS: tambah/buang widget, semua family (small/medium/large), timeline
refresh merentas Maghrib dan tengah malam, App Group read/write, offline,
deep link, dark mode, iPad layout.

## Senarai semak manual penerimaan
1. Pasang native app, buka sekali, pilih Selangor + SGR01.
2. Tambah 4 widget; sahkan zon dan negeri sama dengan app.
3. Tukar zon dalam app; widget solat mesti ikut tanpa konfigurasi semula.
4. Mod kapal terbang: widget kekal papar data terakhir dengan tarikh
   kemas kini; tiada waktu anggaran muncul.
5. Tekan setiap widget: Daily>Dashboard, Prayer>Waktu Solat,
   Month>Kalendar, Holiday>Cuti. Tiada halaman kosong.
6. Selepas waktu solat berlalu, solat seterusnya mesti beralih
   (Android <=30 minit atau sync app; iOS pada timeline entry).
7. PWA GitHub Pages masih berfungsi seperti sebelum ini.

## Senarai semak regresi GPS & Kebenaran Lokasi (wajib sebelum release APK)
1. Pastikan `npm run validate:gps` lulus dan `@capacitor/geolocation` tersenarai dalam `assets/capacitor.plugins.json` APK.
2. Fresh install: buka **Tetapan > Lokasi > Kesan zon terdekat (GPS)** dan benarkan **Lokasi Tepat (Precise)** → zon padan disahkan, Negeri/Zon/Sekolah/Waktu Solat/Widget/Azan dikemas kini.
3. Fresh install: benarkan **Lokasi Anggaran (Approximate)** sahaja → fungsi masih berjaya menggunakan coarse/last-known location.
4. Tolak permission sekali → mesej khusus *"Kebenaran lokasi ditolak"* dipaparkan (bukan toast umum).
5. Tolak permission kekal (*Don't ask again*) → mesej khusus + butang **Buka Tetapan App** berfungsi.
6. Matikan Location Services (GPS) → mesej khusus *"GPS / Perkhidmatan Lokasi dimatikan"* + butang **Buka Tetapan Lokasi** berfungsi.
7. Koordinat ujian Shah Alam `(3.0738, 101.5183)` mencadangkan **Selangor, SGR01**.
8. Naik taraf APK tanpa uninstall → tetapan lokasi lama kekal dan tidak ditindih kembali ke lalai.
9. Uji butang **Kesan zon terdekat (GPS)** dalam pelayar PWA web → aliran PWA kekal berfungsi.

