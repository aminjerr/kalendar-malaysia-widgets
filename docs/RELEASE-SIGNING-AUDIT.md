# Audit Report: Android APK Signing & GitHub Release

**Repo:** `aminjerr/kalendar-malaysia-widgets`  
**Tarikh audit:** 1 Januari 2027  
**Skop:** `.github/workflows/build-android.yml`, `.gitignore`, `package.json` (`1.3.2`) — tiada perubahan pada kod app atau widget.

---

## 1. Dapatan Audit Asal

| Item | Keadaan Asal | Risiko / Kesan |
| --- | --- | --- |
| Fail keystore dalam repo (`*.jks`, `*.keystore`, `*.p12`, `*.pfx`) | Tiada | — |
| Fail `.gitignore` di root repo | Tiada | Risiko fail keystore/secret ter-commit tanpa sengaja |
| Cache keystore dalam workflow | Tiada | — |
| Sumber `debug.keystore` | Dijana baharu oleh Android Gradle Plugin (`~/.android/debug.keystore`) pada setiap runner `ubuntu-latest` GitHub Actions | Setiap run menghasilkan certificate SHA-256 yang berbeza |
| Signing fallback pada Release `v1.3.1` | Jika 4 secret kosong, workflow lama fallback ke `app-debug.apk` | Release `v1.3.1` gagal install atas app lama (`App not installed as package conflicts with an existing package.`) |
| `minifyEnabled` / `shrinkResources` | Tidak dihidupkan dalam `scripts/install-native.mjs` atau workflow | Kekal dimatikan supaya tiada risiko regresi baharu |
| `versionName` / `versionCode` | `package.json` pada `1.3.1`; `APP_VERSION_CODE` guna `github.run_number` | Perlu dinaikkan ke `1.3.2` dan `versionCode > 48` |
| Fingerprint `v1.3.1` & artifact lama | **Tidak dapat disemak dari persekitaran ini** (`apksigner`, `keytool`, dan APK Release `v1.3.1` / artifact lama tiada secara tempatan) | Workflow baharu kini jalankan `apksigner verify --print-certs` dan papar SHA-256 pada summary setiap run |

### Punca Sebenar Konflik Pemasangan
Release `v1.3.1` memaparkan aset `Kalendar-Malaysia.apk` sebagai **debug (default Android debug keystore)** kerana 4 GitHub Secrets signing belum dikonfigurasi dan workflow lama membenarkan fallback ke `assembleDebug`. Apabila runner GitHub Actions bertukar, kunci debug baharu dijana dan tidak lagi sepadan dengan tandatangan APK sedia ada pada peranti.

---

## 2. Perubahan Yang Telah Dilaksanakan

### A. `.github/workflows/build-android.yml`
1. **Trigger & release manual**
   - `push` ke branch `main`: bina dan sahkan APK `release` bertandatangan, simpan sebagai artifact — **tidak** membuat GitHub Release.
   - `workflow_dispatch`: menerima input `version` (default `1.3.2`, format tanpa prefix `v`), menyemak awal supaya tag `v<version>` atau Release sedia ada **tidak** di-overwrite.
   - Job `release` berasingan dengan `permissions: contents: write` (job `build` hanya `contents: read`).
2. **Tiada fallback ke debug keystore**
   - Step `Verify required release signing secrets` menyemak ke-4 secret (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) sebelum build.
   - Jika mana-mana kosong, workflow **gagal dengan mesej jelas** dan menyenaraikan secret yang hilang.
   - Step `assembleDebug` dan laluan release debug legasi (`android-v*`) telah dibuang.
3. **Pengendalian keystore sementara yang selamat**
   - `KEYSTORE_BASE64` di-decode ke `${RUNNER_TEMP}/kalendar-release.jks` (di luar repo) dengan `chmod 600`.
   - Password dan alias dihantar melalui `env:` ke Gradle properties (`-Pandroid.injected.signing.*`) tanpa hardcode dalam kod/workflow.
   - Fail keystore sementara sentiasa dipadam semula melalui `trap` dan step `Cleanup temporary keystore` (`if: always()`).
4. **Pengesahan tandatangan APK**
   - Menjalankan `apksigner verify --verbose --print-certs` ke atas `android/app/build/outputs/apk/release/app-release.apk`.
   - Menolak build serta-merta jika mengesan `CN=Android Debug`.
   - Memaparkan `Certificate DN` dan **`Certificate SHA-256`** dalam `$GITHUB_STEP_SUMMARY` bagi job `build` dan `release`.
5. **Pengurusan versi & aset**
   - Input default dinaikkan ke **`1.3.2`** (`v1.3.1` tidak disentuh).
   - `APP_VERSION_CODE=$((48 + GITHUB_RUN_NUMBER))` memastikan `versionCode` sentiasa `> 48` dan menaik secara monotonik setiap run.
   - `minifyEnabled` dan `shrinkResources` tidak dihidupkan.
   - Semakan ikon launcher dan GPS (`scripts/verify-apk-gps.mjs`) dijalankan terus ke atas `app-release.apk`.
   - Aset Release kekal satu fail bernama **`Kalendar-Malaysia.apk`**, turut dimuat naik sebagai artifact backup.
   - Summary `release` memaparkan pautan tetap:  
     `https://github.com/aminjerr/kalendar-malaysia-widgets/releases/latest/download/Kalendar-Malaysia.apk`

### B. `.gitignore`
Dicipta di root repo untuk menghalang commit fail sensitif dan output sementara (dengan leading slash `/` supaya `native/android/` dan `native/ios/` **tidak** di-ignore):
- `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.b64`
- `kalendar-release.jks`, `keystore-base64.txt`
- `key.properties`, `keystore.properties`
- `/node_modules/`, `/android/`, `/ios/`
- `/release-assets/`, `/build.log`, `/build-release.log`, `/apksigner.log`

### C. `package.json`
- Medan `"version"` dinaikkan dari `"1.3.1"` kepada **`"1.3.2"`**.

---

## 3. Semakan Yang Lulus Dalam Persekitaran Ini
- Carian keystore dalam repo: tiada fail `*.jks`, `*.keystore`, `*.p12`, `*.pfx` ditemui.
- Semakan YAML workflow (`.github/workflows/build-android.yml`): tiada tab, tiada `assembleDebug`, tiada `minifyEnabled`/`shrinkResources`, semua blok skrip `bash -n` lulus (`9` blok).
- `compile_applet`: lulus.
- `lint_applet` (`validate:sample`, `validate:gps`, `validate:theme`, `validate:planner`): semua lulus.

---

## 4. Tindakan Seterusnya Oleh Pemilik Repo

### Langkah 1 — Jana Keystore Release & Simpan Backup (Di Komputer Sendiri)
Simpan fail **di luar folder repo** dan jangan commit fail `.jks` atau `.b64`.

**macOS:**
```bash
keytool -genkeypair -v \
  -keystore ~/kalendar-release.jks \
  -storetype JKS -keyalg RSA -keysize 2048 -validity 10000 \
  -alias kalendar-malaysia
base64 -i ~/kalendar-release.jks | tr -d '\n' > ~/kalendar-release.b64
```

**Linux:**
```bash
keytool -genkeypair -v \
  -keystore ~/kalendar-release.jks \
  -storetype JKS -keyalg RSA -keysize 2048 -validity 10000 \
  -alias kalendar-malaysia
base64 ~/kalendar-release.jks | tr -d '\n' > ~/kalendar-release.b64
```

**Windows (PowerShell):**
```powershell
keytool -genkeypair -v `
  -keystore "$HOME\kalendar-release.jks" `
  -storetype JKS -keyalg RSA -keysize 2048 -validity 10000 `
  -alias kalendar-malaysia
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\kalendar-release.jks")) | Set-Content "$HOME\kalendar-release.b64"
```

Backup fail **`kalendar-release.jks`** bersama passwordnya secara offline (password manager / storan peribadi). Padam `kalendar-release.b64` selepas siap dimasukkan ke GitHub Secrets.

### Langkah 2 — Tambah 4 GitHub Secrets
Lokasi: **`aminjerr/kalendar-malaysia-widgets` → Settings → Secrets and variables → Actions → New repository secret**

| Nama Secret | Nilai |
| --- | --- |
| `KEYSTORE_BASE64` | Kandungan satu baris fail `kalendar-release.b64` |
| `KEYSTORE_PASSWORD` | Password keystore yang ditetapkan semasa `keytool` |
| `KEY_ALIAS` | `kalendar-malaysia` (atau alias yang dipilih) |
| `KEY_PASSWORD` | Password key |

### Langkah 3 — Push Perubahan & Jalankan Release `v1.3.2`
1. Push perubahan (`.github/workflows/build-android.yml`, `.gitignore`, `package.json`, `docs/RELEASE-SIGNING-AUDIT.md`) ke GitHub.
2. Pastikan ke-4 secret sudah ditambah **sebelum** menjalankan workflow.
3. Buka **Actions → `Build Android APK` → Run workflow**, isi version **`1.3.2`**.
4. Selepas siap, semak **Certificate SHA-256** dalam summary workflow dan simpan untuk rujukan masa hadapan.

### Langkah 4 — Semak Fingerprint APK Lama Secara Manual (Pilihan)
Jika anda masih mempunyai APK Release `v1.3.1` atau artifact lama di komputer:
```bash
apksigner verify --print-certs Kalendar-Malaysia.apk
```
Bandingkan baris `Signer #1 certificate SHA-256 digest:` dengan fingerprint pada summary `v1.3.2`.

---

## 5. Amaran Pemasangan Kali Pertama
- Kerana app sedia ada di telefon ditandatangani dengan default debug keystore sementara yang berbeza, **uninstall app lama sekali sahaja** sebelum memasang **`v1.3.2`**.
- Pastikan anda backup sebarang data penting dalam app terlebih dahulu sebelum uninstall.
- Mulai **`v1.3.2`** dan ke atas, selagi 4 GitHub Secrets guna keystore yang sama, setiap Release baharu (`v1.3.3`, `v1.4.0`, ...) boleh terus dipasang atas versi lama tanpa uninstall dan widget serta data akan kekal.

---

## 6. Kemas Kini Semakan Keystore, Alias & Persekitaran

| Perkara | Keputusan Semakan |
| --- | --- |
| Alias yang betul dalam repo & dokumen | **`kalendar-malaysia`** (bukan `kalendar`) |
| Rujukan alias `kalendar` dalam `docs/` atau `.github/workflows/` | Tiada |
| Fail `kalendar-release.jks` dalam projek | Tidak wujud |
| Fail `kalendar-release.b64` / `keystore-base64.txt` dalam projek | Tidak wujud |
| `keytool` / `java` dalam persekitaran ini | Tidak dipasang (hanya `openssl` tersedia) |
| Nilai password / base64 direka | Tiada |
| Pengesahan `git check-ignore` bagi `.gitignore` | `native/android/` (72 fail) & `native/ios/` (6 fail) **TRACKED (OK)**; `/android/`, `/ios/`, `kalendar-release.jks`, `keystore-base64.txt` **IGNORED** |

### Perintah Jana, Encode & Verify Secara Tempatan (`PKCS12` + `keytool -list`)

**macOS / Linux:**
```bash
PASS=$(openssl rand -base64 24)
echo "SIMPAN PASSWORD INI: $PASS"
keytool -genkeypair -v -keystore ~/kalendar-release.jks -storetype PKCS12 \
  -keyalg RSA -keysize 2048 -validity 10000 -alias kalendar-malaysia \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=Kalendar Malaysia, O=Kalendar Malaysia, C=MY"
base64 < ~/kalendar-release.jks | tr -d '\r\n ' > ~/kalendar-release.b64
# Verify decode & alias (guna base64 -D pada macOS)
base64 -d < ~/kalendar-release.b64 > /tmp/check.jks
cmp -s ~/kalendar-release.jks /tmp/check.jks && echo "B64 MATCH OK"
keytool -list -keystore /tmp/check.jks -storepass "$PASS" -alias kalendar-malaysia
rm -f /tmp/check.jks
```

**Windows (PowerShell):**
```powershell
$bytes = New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$pass = [Convert]::ToBase64String($bytes)
Write-Host "SIMPAN PASSWORD INI: $pass"
keytool -genkeypair -v -keystore "$HOME\kalendar-release.jks" -storetype PKCS12 `
  -keyalg RSA -keysize 2048 -validity 10000 -alias kalendar-malaysia `
  -storepass $pass -keypass $pass `
  -dname "CN=Kalendar Malaysia, O=Kalendar Malaysia, C=MY"
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\kalendar-release.jks")) | Set-Content -NoNewline "$HOME\kalendar-release.b64"
$tmp = "$env:TEMP\check.jks"
[IO.File]::WriteAllBytes($tmp, [Convert]::FromBase64String((Get-Content -Raw "$HOME\kalendar-release.b64")))
keytool -list -keystore $tmp -storepass $pass -alias kalendar-malaysia
Remove-Item $tmp
```

### Ringkasan Nilai Untuk GitHub Secrets
- `KEY_ALIAS` = **`kalendar-malaysia`**
- `KEYSTORE_PASSWORD` = password rawak yang dicetak oleh perintah di atas
- `KEY_PASSWORD` = sama dengan `KEYSTORE_PASSWORD` (standard `PKCS12`)
- `KEYSTORE_BASE64` = keseluruhan kandungan fail `kalendar-release.b64` (**1 baris**; padam `.b64` selepas siap dan simpan backup `kalendar-release.jks` + password secara offline)

---

## 7. Status Akhir Penyediaan Keystore (Tiada Password Disimpan)

| Perkara | Status |
| --- | --- |
| `keytool` / JDK dalam persekitaran build ini | Tidak dipasang (carian `/usr` dan `/opt` kosong) |
| Fail `kalendar-release.jks` & `kalendar-release.b64` dalam repo | Tiada (tidak dijana di sini dan tidak pernah di-commit) |
| Semakan `.gitignore` (`git check-ignore`) | `kalendar-release.jks` **IGNORED**, `kalendar-release.b64` **IGNORED** |
| Bilangan changed files signing | **4 fail sahaja**: `.github/workflows/build-android.yml`, `package.json`, `.gitignore`, `docs/RELEASE-SIGNING-AUDIT.md` |
| Keselamatan password | Password **tidak** disimpan dalam mana-mana fail, kod, workflow, atau laporan ini |

### Sebab Keystore Perlu Dijana Secara Tempatan
1. `keytool` tidak wujud dalam persekitaran ini untuk menjana dan mengesahkan `keytool -list`.
2. Password yang pernah ditaip dalam chat dianggap terdedah dalam sejarah perbualan — guna **password baharu** terus di terminal komputer sendiri (jangan letak kurungan `[...]` kecuali memang sebahagian daripada password).

### Perintah Interaktif Yang Disyorkan (`RSA 2048`, `SHA256withRSA`, `10000` hari)

**macOS / Linux:**
```bash
keytool -genkeypair -v \
  -keystore ~/kalendar-release.jks \
  -storetype PKCS12 -keyalg RSA -keysize 2048 -sigalg SHA256withRSA \
  -validity 10000 -alias kalendar-malaysia \
  -dname "CN=Kalendar Malaysia, O=Kalendar Malaysia, C=MY"
base64 < ~/kalendar-release.jks | tr -d '\r\n ' > ~/kalendar-release.b64
keytool -list -v -keystore ~/kalendar-release.jks -alias kalendar-malaysia | grep -E "Alias name:|SHA256:"
wc -l -c ~/kalendar-release.b64
```

**Windows (PowerShell):**
```powershell
keytool -genkeypair -v `
  -keystore "$HOME\kalendar-release.jks" `
  -storetype PKCS12 -keyalg RSA -keysize 2048 -sigalg SHA256withRSA `
  -validity 10000 -alias kalendar-malaysia `
  -dname "CN=Kalendar Malaysia, O=Kalendar Malaysia, C=MY"
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\kalendar-release.jks")) | Set-Content -NoNewline "$HOME\kalendar-release.b64"
keytool -list -v -keystore "$HOME\kalendar-release.jks" -alias kalendar-malaysia | Select-String "Alias name:|SHA256:"
(Get-Content -Raw "$HOME\kalendar-release.b64").Length
```


