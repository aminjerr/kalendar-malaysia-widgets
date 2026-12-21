# Build iOS / iPadOS

Keperluan WAJIB: Mac dengan Xcode 15+, Apple Developer Program (App Groups
dan Widget Extension memerlukan provisioning sebenar; akaun percuma tidak
menyokong App Groups untuk pengedaran). Deployment target iOS 17+.

```bash
cd kalendar-native-widgets
npm install
node scripts/sync-pwa.mjs /path/ke/folder-pwa
npx cap add ios
node scripts/install-native.mjs     # salin plugin, cetak langkah Xcode
npx cap sync ios
npx cap open ios
```

Dalam Xcode:
1. File > New > Target > Widget Extension. Nama `KalendarWidgets`,
   bundle id `my.kalendarmalaysia.app.widgets`, nyahpilih Live Activity
   dan Configuration App Intent (widget ikut tetapan app, bukan tetapan
   berasingan setiap widget).
2. Padam fail Swift yang dijana dalam target baharu, tambah
   `native/ios/KalendarWidgets/WidgetData.swift` dan
   `native/ios/KalendarWidgets/KalendarWidgets.swift` ke target
   `KalendarWidgets` sahaja.
3. `native/ios/App/App/KalendarWidgetPlugin.swift` mesti dalam target `App`
   sahaja (skrip telah menyalinnya).
4. Signing & Capabilities kedua-dua target: tambah App Groups
   `group.my.kalendarmalaysia.app` (fail entitlements contoh dalam
   `native/ios/App.entitlements` dan `native/ios/KalendarWidgets.entitlements`).
   Daftarkan App Group yang sama dalam Apple Developer portal.
5. Target App > Info: tambah URL scheme `kalendar`
   (`native/ios/Info.plist.snippet.xml`).
6. Run pada iPhone/iPad sebenar. Long-press Home Screen > + > cari
   KALENDAR MALAYSIA. iPad menyokong family yang sama; systemLarge
   tersedia pada iPad dan iPhone model besar.

Refresh: timeline entries pada sempadan solat dan tengah malam, policy
`.atEnd`, reload diminta setiap kali app sync. Countdown guna
`Text(date, style: .relative)` yang dikemas kini sistem tanpa membakar
refresh budget. Jangan tambah timer setiap saat.
