# Kontrak data widget v1

Satu snapshot JSON ialah satu-satunya antara muka antara aplikasi web,
Android dan iOS. Widget tidak membaca localStorage dan tidak mengira cuti
sendiri; semua pengiraan kalendar dibuat oleh kod app sedia ada
(`kmAllOfficial`, `kmHijri`, `kmPersonalOccurrences`) supaya widget dan app
tidak pernah bercanggah.

## Aliran
1. `pwa/widget-bridge.js` membina snapshot dari keadaan app sebenar
   (tetapan, acara peribadi, cache solat JAKIM) setiap kali `store.set`
   dipanggil untuk settings/events/prayer, semasa app dibuka, kembali
   aktif, dan apabila sambungan pulih.
2. Snapshot dihantar ke plugin `KalendarWidget.syncData({json})`.
3. Android menulis ke DataStore (`widget_json`), iOS menulis ke App Group
   `group.my.kalendarmalaysia.app` kunci `widget_json`.
4. Widget membaca snapshot, mengira solat seterusnya/countdown pada masa
   render dari `prayerDays` (sehingga 14 hari), jadi pertukaran hari dan
   solat seterusnya tepat walaupun app tidak dibuka.
5. Android: WorkManager menyegar `prayerDays` terus dari JAKIM e-Solat
   setiap 6 jam (zon dari snapshot). iOS: timeline entries pada setiap
   sempadan solat dan tengah malam; reload diminta semula oleh app dan
   oleh policy `.atEnd`. Tiada countdown setiap saat di mana-mana platform;
   countdown dipaparkan sebagai baki masa pada masa render/timeline entry
   (Android: minit; iOS: teks relatif sistem `Text(date, style:.relative)`
   yang dikemas kini oleh sistem tanpa membakar refresh budget).

## Peraturan kejujuran data
- `status.prayerUpdatedAt` dan `status.prayerSource` (`live`/`cache`/`none`)
  wajib dipaparkan atau tersedia; data cache dilabel dengan masa fetch asal.
- Jika `prayerDays` kosong, widget papar empty state, bukan waktu anggaran.
- `generatedAt` menunjukkan umur snapshot; widget kalendar/cuti tetap sah
  offline kerana data cuti statik 2026-2027.

## Medan utama
Lihat `src/widget-data.schema.json` (normatif) dan
`src/widget-data.sample.json` (contoh SGR01, Shah Alam).
