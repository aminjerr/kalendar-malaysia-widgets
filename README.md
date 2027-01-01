# KALENDAR MALAYSIA — Companion Widget Android

![Versi](https://img.shields.io/badge/versi-v1.3.1-0B2A6B)
![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-34A853)
![Release Terkini](https://img.shields.io/github/v/release/aminjerr/kalendar-malaysia-widgets?label=release%20terkini)

**PWA KALENDAR MALAYSIA** ialah aplikasi utama. **APK Android (`my.kalendarmalaysia.app`, v1.3.1)** pula ialah **aplikasi companion khas untuk widget skrin utama Android** — pasang APK ini hanya jika anda mahu menggunakan widget pada home screen.

[Muat Turun Release Terkini](https://github.com/aminjerr/kalendar-malaysia-widgets/releases/latest)

## Senibina Aplikasi

- **PWA (Aplikasi Utama):** Paparan penuh kalendar Malaysia (cuti persekutuan, negeri, sekolah, Islam, budaya & peribadi), tarikh Hijri, agenda, dan waktu solat JAKIM e-Solat.
- **APK Companion (Widget Android):** Menyediakan 5 widget **Jetpack Glance** bergaya *Liquid Glass*, skrin **Tetapan Widget** native (`kalendarwidget://settings`), pilihan **Negeri & Zon JAKIM** kendiri, kemas kini latar belakang (`WorkManager` setiap 6 jam), serta notifikasi waktu solat (`AlarmManager`).

## 5 Widget Skrin Utama

1. **Kalendar Harian** — Tarikh Masihi & Hijri, status cuti/sekolah, dan acara hari ini.
2. **Waktu Solat** — Waktu semasa, waktu seterusnya, 5 waktu fardu harian, dan baki masa.
3. **Kalendar Bulanan** — Grid bulanan ringkas, penanda hari ini, cuti, dan bilangan cuti bulan semasa.
4. **Cuti Akan Datang** — Cuti umum/negeri seterusnya, kiraan hari, dan senarai ringkas cuti berikutnya.
5. **Perancang Harian** — Ringkasan acara dan perancangan harian terus di skrin utama.

## Cara Muat Turun & Pasang APK

1. Buka halaman **[Release Terkini](https://github.com/aminjerr/kalendar-malaysia-widgets/releases/latest)**.
2. Muat turun fail APK terkini (`KALENDAR-MALAYSIA-android-v*-debug.apk`, atau `-release.apk` jika tersedia).
3. Buka fail APK pada telefon Android (Android 8.0 / API 26 ke atas) dan benarkan pemasangan daripada sumber tidak dikenali jika diminta.
4. Semak icon dalam dialog pemasangan — ia sepatutnya memaparkan **icon kalendar biru gelap (#0B2A6B)** yang sama seperti PWA.

## Cara Tambah Widget pada Home Screen

- **Melalui aplikasi companion:** Buka **KALENDAR MALAYSIA → Tetapan Widget**, kemudian tekan **Tambah Widget** (menggunakan `requestPinAppWidget` jika disokong oleh launcher).
- **Secara manual:** Tekan lama ruang kosong pada skrin utama → **Widgets** → cari **KALENDAR MALAYSIA** → seret widget pilihan ke skrin utama. Semua widget boleh diubah saiz sehingga **110×110dp**.

## Cara Tukar Mod Kaca & Lokasi Widget

Mod kaca sebenar untuk widget skrin utama dikawal terus dalam **Tetapan Widget** aplikasi companion (bukan dari pratonton PWA):

1. Buka aplikasi companion **KALENDAR MALAYSIA** (atau tekan **Buka tetapan widget** dari halaman Widget dalam PWA).
2. Di bawah **Mod kaca**, pilih:
   - **Auto** *(default)* — mengikut mod gelap/cerah telefon secara automatik.
   - **Cerah** — latar kaca cerah dengan teks gelap.
   - **Gelap** — latar kaca gelap dengan teks cerah.
3. Pilih **Negeri** dan **Zon JAKIM** yang anda mahu untuk waktu solat dan cuti negeri.
4. Semua widget yang sudah dipasang akan dikemas kini serta-merta tanpa perlu memasang semula.

> **Nota:** Tetapan `Mod kaca` disimpan dalam `SharedPreferences` (`glass_mode`: `auto`, `cerah`, `gelap`).

## Changelog

### v1.3.1
- **Icon APK sepadan dengan PWA:** Menukar master icon APK (`native/android/assets/icon-source.png`) daripada icon PWA `icon-512.png` (`#0B2A6B`), membuang vector default template Capacitor (**X biru** dengan latar putih), dan menjana semula semua `ic_launcher`, `ic_launcher_round`, dan `ic_launcher_foreground` adaptive icon mengikut *safe zone* semua density mipmap.
- **Pengesahan icon dalam CI:** Menambah semakan automatik dalam `.github/workflows/build-android.yml` yang menggagalkan build jika XML icon default template wujud dalam APK.
- **Companion Tetapan Widget & Mod kaca:** Menambah skrin native `WidgetSettingsActivity` (`kalendarwidget://settings`) dengan pilihan **Auto / Cerah / Gelap** (`glass_mode`), pemilih **Negeri / Zon JAKIM** kendiri, butang **Tambah Widget**, dan kemas kini serentak semua 5 widget Glance.

### v1.3.0
- Keluaran asas Android `my.kalendarmalaysia.app` dengan integrasi Capacitor 6, widget Jetpack Glance, `DataStore`, `WorkManager`, dan notifikasi solat `AlarmManager`.

## Troubleshooting

- **Dialog install masih tunjuk icon X biru:** Fail yang dibuka berkemungkinan APK lama. Padam fail APK lama dalam folder **Downloads**, muat turun semula daripada **[Release Terkini](https://github.com/aminjerr/kalendar-malaysia-widgets/releases/latest)**, kemudian pasang semula.
- **Home screen masih tunjuk icon lama selepas kemas kini:** Nyahpasang (uninstall) aplikasi companion sedia ada, kemudian lakukan pemasangan baharu (fresh install) menggunakan APK terkini.
- **Widget tidak bertukar mod selepas tukar tetapan:** Pastikan anda menukar **Mod kaca** dalam skrin **Tetapan Widget** aplikasi companion (bukan hanya pada pratonton mod dalam PWA).

## Versi

- **Android APK (`package.json` → `versionName`):** `1.3.1`
- **Data Web Bundled (`pwa-source/index.html` → `KM_META.version`):** `1.2.1`
- **Android `versionCode`:** Dinaikkan secara automatik oleh GitHub Actions (`APP_VERSION_CODE: ${{ github.run_number }}`), atau dijana secara tempatan oleh `scripts/install-native.mjs`.

## Build & Release Automatik (GitHub Actions)

Workflow `.github/workflows/build-android.yml` berjalan apabila:
- Push ke branch `main` (menghasilkan artifact `kalendar-malaysia-debug-apk`, dan `kalendar-malaysia-release-apk` jika secrets signing dikonfigurasi).
- Push tag berformat `android-v*` (contoh: `android-v1.3.1`) — membina APK, mengesahkan icon launcher di dalam APK, dan melampirkan asset `KALENDAR-MALAYSIA-${TAG}-debug.apk` (serta `-release.apk` jika ada) pada GitHub Release.
- Jalan manual melalui **Actions → Build Android APK → Run workflow**.

### Build Tempatan

Memerlukan **Node.js 22+**, **JDK 17**, dan **Android SDK (API 26+)**.

```bash
npm install
npm run validate:sample
node scripts/sync-pwa.mjs pwa-source
npx cap add android
node scripts/install-native.mjs
npx cap sync android
cd android && ./gradlew assembleDebug
```

Output debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`.
