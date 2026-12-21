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
      cpSync(iconSrc, join(dir, 'ic_launcher_round.png'));
      cpSync(iconSrc, join(dir, 'ic_launcher_foreground.png'));
    }
    // Remove default Capacitor drawable background if present so adaptive icon uses @color/ic_launcher_background.
    const capBg = 'android/app/src/main/res/drawable/ic_launcher_background.xml';
    if (existsSync(capBg)) rmSync(capBg);
    console.log(`Copied app icon (legacy + adaptive) from ${iconSrc} to mipmap-*`);
  }

  // minSdk 26 for java.time.
  const vars = 'android/variables.gradle';
  if (existsSync(vars)) {
    let v = read(vars);
    v = v.replace(/minSdkVersion\s*=\s*\d+/, 'minSdkVersion = 26');
    write(vars, v);
    console.log('variables.gradle minSdkVersion = 26');
  }

  // Capacitor template has no Kotlin plugin classpath; register it or
  // "apply plugin: 'kotlin-android'" fails with plugin not found.
  const rootGradle = 'android/build.gradle';
  if (existsSync(rootGradle)) {
    patchOnce(rootGradle, 'kotlin-gradle-plugin', s => s.replace(
      /(classpath\s+['"]com\.android\.tools\.build:gradle:[^'"]+['"])/,
      "$1\n        classpath 'org.jetbrains.kotlin:kotlin-gradle-plugin:1.9.24'"),
      'root build.gradle Kotlin plugin classpath');
  }
  // app/build.gradle: Kotlin Android + Compose compiler (Glance) + deps + version management.
  const gradle = 'android/app/build.gradle';
  const pkg = JSON.parse(read('package.json'));
  const verName = process.env.APP_VERSION_NAME || pkg.version || '1.2.1';
  const verCode = process.env.APP_VERSION_CODE || String(Math.max(1, parseInt(verName.split('.')[0], 10) * 10000 + parseInt(verName.split('.')[1] || '0', 10) * 100 + parseInt(verName.split('.')[2] || '0', 10)));
  patchOnce(gradle, 'kalendar-widgets-gradle', s => {
    s = s.replace(/versionName\s+"[^"]*"/, `versionName "${verName}"`);
    s = s.replace(/versionCode\s+\d+/, `versionCode ${verCode}`);
    if (!s.includes('kotlin-android')) {
      s = s.replace("apply plugin: 'com.android.application'",
        "apply plugin: 'com.android.application'\napply plugin: 'kotlin-android'");
    }
    s += `

// kalendar-widgets-gradle: Jetpack Glance needs the Compose compiler.
android {
    buildFeatures { compose true }
    composeOptions { kotlinCompilerExtensionVersion '1.5.14' }
    kotlinOptions { jvmTarget = '17' }
}
dependencies {
    implementation "androidx.glance:glance-appwidget:1.1.1"
    implementation "androidx.datastore:datastore-preferences:1.1.1"
    implementation "androidx.work:work-runtime-ktx:2.9.0"
    implementation "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1"
}
`;
    return s;
  }, `app/build.gradle Kotlin/Compose/Glance (${verName} / ${verCode})`);
} else {
  console.log('android/ not found. Run: npx cap add android');
}

if (existsSync('ios')) {
  cpSync('native/ios/App/App/KalendarWidgetPlugin.swift',
         'ios/App/App/KalendarWidgetPlugin.swift');
  console.log([
    'iOS manual steps in Xcode (cannot be scripted reliably):',
    '1. File > New > Target > Widget Extension, name: KalendarWidgets,',
    '   bundle id: my.kalendarmalaysia.app.widgets, uncheck Live Activity',
    '   and Configuration App Intent.',
    '2. Replace generated Swift files with native/ios/KalendarWidgets/*.swift',
    '   (KalendarWidgets target only, none in the App target).',
    '3. Signing & Capabilities: add App Groups',
    '   group.my.kalendarmalaysia.app to BOTH App and KalendarWidgets.',
    '4. App target Info: add URL scheme "kalendar"',
    '   (native/ios/Info.plist.snippet.xml).',
    '5. Deployment target iOS 17+ for both targets.',
  ].join('\n'));
} else {
  console.log('ios/ not found. Run on a Mac: npx cap add ios');
}
