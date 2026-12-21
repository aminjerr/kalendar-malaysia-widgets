// Copy native widget modules into Capacitor-generated android/ and ios/.
// Run AFTER: npm install && npx cap add android (and/or ios on a Mac).
// Android: copies Kotlin/res, replaces MainActivity, patches manifest,
// variables.gradle (minSdk 26) and app/build.gradle (Kotlin + Compose +
// Glance/DataStore/WorkManager). Idempotent: safe to run more than once.
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';

function read(f) { return readFileSync(f, 'utf8'); }
function write(f, s) { mkdirSync(dirname(f), { recursive: true }); writeFileSync(f, s); }
function patchOnce(file, marker, fn, label) {
  let s = read(file);
  if (s.includes(marker)) { console.log('already patched:', label); return; }
  s = fn(s);
  write(file, s);
  console.log('patched:', label);
}

if (existsSync('android')) {
  const srcJava = 'native/android/app/src/main/java';
  const dstJava = 'android/app/src/main/java';
  cpSync(srcJava, dstJava, { recursive: true });
  cpSync('native/android/app/src/main/res', 'android/app/src/main/res', { recursive: true });

  // MainActivity: replace generated Java/Kotlin file with widget version.
  const pkgDir = join(dstJava, 'my/kalendarmalaysia/app');
  const snippet = read('native/android/MainActivity.kt.snippet');
  write(join(pkgDir, 'MainActivity.kt'), snippet);
  const javaMain = join(pkgDir, 'MainActivity.java');
  if (existsSync(javaMain)) rmSync(javaMain);
  console.log('MainActivity.kt installed');

  // Manifest: widget & notification receivers inside <application>.
  const manifest = 'android/app/src/main/AndroidManifest.xml';
  const permissions = [
    '<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />',
    '<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />',
    '<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" />',
    '<uses-permission android:name="android.permission.WAKE_LOCK" />',
    '<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />',
    '<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />',
  ];
  for (const perm of permissions) {
    const nameMatch = perm.match(/android:name="([^"]+)"/)[1];
    patchOnce(manifest, nameMatch,
      s => s.replace('<application', `    ${perm}\n    <application`),
      `AndroidManifest permission ${nameMatch}`);
  }
  const receivers = read('native/android/AndroidManifest.snippet.xml')
    .replace(/<!--[\s\S]*?-->/g, '').trim();
  patchOnce(manifest, 'DailyWidgetReceiver',
    s => s.replace('</application>', receivers + '\n    </application>'),
    'AndroidManifest receivers');
  // Deep link kalendar:// inside MainActivity (first </activity>).
  patchOnce(manifest, 'android:scheme="kalendar"',
    s => s.replace('</activity>', `            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="kalendar" />
            </intent-filter>
        </activity>`),
    'AndroidManifest kalendar:// deep link');

  // Launcher icon (legacy + adaptive foreground) from KALENDAR MALAYSIA branding.
  const iconSrc = existsSync('pwa-source/icon-512.png') ? 'pwa-source/icon-512.png'
    : (existsSync('native/android/app/src/main/res/drawable-nodpi/ic_launcher_kalendar.png')
      ? 'native/android/app/src/main/res/drawable-nodpi/ic_launcher_kalendar.png'
      : (existsSync('www/icon-512.png') ? 'www/icon-512.png' : null));
  if (iconSrc) {
    for (const density of ['mipmap-mdpi','mipmap-hdpi','mipmap-xhdpi','mipmap-xxhdpi','mipmap-xxxhdpi']) {
      const dir = join('android/app/src/main/res', density);
      mkdirSync(dir, { recursive: true });
      cpSync(iconSrc, join(dir, 'ic_launcher.png'));
      cpSync(iconSrc, j
