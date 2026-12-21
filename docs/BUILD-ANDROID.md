# Build Android

Keperluan: Node 18+, JDK 17, Android Studio (SDK 34+), akaun Google Play
untuk penerbitan. Widget berfungsi pada Android 8+ (minSdk 26, java.time);
preview layout penuh pada Android 12+.

```bash
cd kalendar-native-widgets
npm install
node scripts/sync-pwa.mjs /path/ke/folder-pwa   # folder index.html sedia ada
npx cap add android
node scripts/install-native.mjs                # salin Kotlin/res, patch manifest+gradle
# Ganti android/app/src/main/java/my/kalendarmalaysia/app/MainActivity.kt
# dengan kandungan native/android/MainActivity.kt.snippet
# Sahkan intent-filter kalendar:// berada dalam MainActivity (lihat snippet manifest)
npx cap sync android
npx cap open android                            # Run pada peranti/emulator
```

Semakan dalam Android Studio:
- `compileSdk 34` atau lebih, `minSdk 26` atau lebih dalam
  `native/android/app/build.gradle`.
- Dependencies Glance/DataStore/WorkManager telah ditambah oleh skrip.
- Long-press Home Screen > Widgets > cari "Kalendar Harian",
  "Waktu Solat", "Kalendar Bulanan", "Cuti Akan Datang".
- Buka app sekali, pilih negeri/zon, kemudian semak widget terisi.
  Sebelum app dibuka, widget papar empty state (bukan data dummy).

Nota: `updatePeriodMillis=1800000` (30 minit) ialah lantai sistem Android;
refresh sebenar digerakkan oleh sync app dan WorkManager 6 jam. Countdown
ialah baki masa pada masa render, bukan jam bergerak setiap saat.
