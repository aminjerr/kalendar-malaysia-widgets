#!/usr/bin/env node
// Verifies location permissions, @capacitor/geolocation registration, compiled plugin classes,
// and GPS WebView bridge inside the built Android APK.
// Prints [PASS] or [FAIL] for every individual check and exits non-zero if any fails.
import { execFileSync } from 'node:child_process';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

const apkPath = process.argv[2] || 'android/app/build/outputs/apk/debug/app-debug.apk';
const manifestPath = process.argv[3] || 'android/app/src/main/AndroidManifest.xml';

let passed = 0;
let failed = 0;

function pass(name, detail) {
  passed++;
  console.log(`[PASS] ${name}${detail ? ' — ' + detail : ''}`);
}

function fail(name, detail) {
  failed++;
  console.error(`[FAIL] ${name}${detail ? ' — ' + detail : ''}`);
}

function findBuildTool(toolNames) {
  const androidHome = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT || '';
  const btDir = androidHome ? join(androidHome, 'build-tools') : '';
  if (btDir && existsSync(btDir)) {
    const versions = readdirSync(btDir).sort((a, b) =>
      a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' })
    );
    for (let i = versions.length - 1; i >= 0; i--) {
      for (const name of toolNames) {
        const candidate = join(btDir, versions[i], name);
        if (existsSync(candidate)) return candidate;
      }
    }
  }
  for (const name of toolNames) {
    try {
      const resolved = execFileSync('which', [name], { encoding: 'utf8' }).trim();
      if (resolved) return resolved;
    } catch {}
  }
  return null;
}

if (!existsSync(apkPath)) {
  fail('APK exists', `Built APK not found at ${apkPath}`);
  process.exit(1);
}
pass('APK exists', apkPath);

// 1. Source AndroidManifest.xml checks (single occurrence / idempotent)
if (!existsSync(manifestPath)) {
  fail('Source AndroidManifest.xml', `File not found at ${manifestPath}`);
} else {
  const manifest = readFileSync(manifestPath, 'utf8');
  for (const perm of [
    'android.permission.ACCESS_COARSE_LOCATION',
    'android.permission.ACCESS_FINE_LOCATION',
  ]) {
    const matches = manifest.match(new RegExp(perm.replace(/\./g, '\\.'), 'g')) || [];
    if (matches.length === 1) {
      pass(`Manifest ${perm}`, 'present once (idempotent)');
    } else if (matches.length === 0) {
      fail(`Manifest ${perm}`, `missing from ${manifestPath}`);
    } else {
      fail(`Manifest ${perm}`, `duplicated ${matches.length} times in ${manifestPath}`);
    }
  }
}

// 2. Real compiled APK permissions via aapt2 (fallback aapt)
const aaptTool = findBuildTool(['aapt2', 'aapt']);
if (!aaptTool) {
  fail('APK permissions tool', 'Neither aapt2 nor aapt found in ANDROID_HOME/build-tools or PATH');
} else {
  try {
    const permsOut = execFileSync(aaptTool, ['dump', 'permissions', apkPath], { encoding: 'utf8' });
    console.log(`=== ${aaptTool} dump permissions ===`);
    console.log(permsOut.trim());
    for (const perm of [
      'android.permission.ACCESS_COARSE_LOCATION',
      'android.permission.ACCESS_FINE_LOCATION',
    ]) {
      if (permsOut.includes(perm)) {
        pass(`APK permission ${perm}`, 'verified via aapt2/aapt');
      } else {
        fail(`APK permission ${perm}`, 'missing from compiled APK manifest');
      }
    }
  } catch (err) {
    fail('APK permissions dump', `${aaptTool} failed: ${err.message}`);
  }
}

// 3. Registered Capacitor npm plugins inside assets/capacitor.plugins.json
let pluginsJsonRaw = '';
try {
  pluginsJsonRaw = execFileSync('unzip', ['-p', apkPath, 'assets/capacitor.plugins.json'], { encoding: 'utf8' });
  console.log('=== assets/capacitor.plugins.json ===');
  console.log(pluginsJsonRaw.trim());
  const plugins = JSON.parse(pluginsJsonRaw);
  const geoPlugin = Array.isArray(plugins)
    ? plugins.find(p => p && (p.pkg === '@capacitor/geolocation' || /GeolocationPlugin/.test(p.classpath || '')))
    : null;
  if (geoPlugin && geoPlugin.classpath === 'com.capacitorjs.plugins.geolocation.GeolocationPlugin') {
    pass('capacitor.plugins.json @capacitor/geolocation', geoPlugin.classpath);
  } else {
    fail('capacitor.plugins.json @capacitor/geolocation', 'missing @capacitor/geolocation entry in assets/capacitor.plugins.json');
  }
  const appPlugin = Array.isArray(plugins)
    ? plugins.find(p => p && (p.pkg === '@capacitor/app' || /AppPlugin/.test(p.classpath || '')))
    : null;
  if (appPlugin) {
    pass('capacitor.plugins.json @capacitor/app', appPlugin.classpath);
  } else {
    fail('capacitor.plugins.json @capacitor/app', 'missing @capacitor/app entry in assets/capacitor.plugins.json');
  }
} catch (err) {
  fail('assets/capacitor.plugins.json', `Could not read or parse inside ${apkPath}: ${err.message}`);
}

// 4. Compiled plugin class descriptors inside APK classes*.dex
try {
  const zipEntries = execFileSync('unzip', ['-Z1', apkPath], { encoding: 'utf8' }).split(/\r?\n/).filter(Boolean);
  const dexEntries = zipEntries.filter(name => /^classes\d*\.dex$/.test(name));
  if (!dexEntries.length) {
    fail('APK classes*.dex present', 'No classes*.dex found inside APK');
  } else {
    const dexBuffers = dexEntries.map(entry => execFileSync('unzip', ['-p', apkPath, entry], { maxBuffer: 64 * 1024 * 1024 }));
    const checkDexClass = (descriptor, label) => {
      const needle = Buffer.from(descriptor, 'utf8');
      const found = dexBuffers.some(buf => buf.includes(needle));
      if (found) pass(`APK DEX class ${label}`, descriptor);
      else fail(`APK DEX class ${label}`, `${descriptor} not found in ${dexEntries.join(', ')}`);
    };
    checkDexClass('Lcom/capacitorjs/plugins/geolocation/GeolocationPlugin;', 'GeolocationPlugin');
    checkDexClass('Lmy/kalendarmalaysia/app/KalendarWidgetPlugin;', 'KalendarWidgetPlugin (local bridge)');
  }
} catch (err) {
  fail('APK DEX class inspection', err.message);
}

// 5. Bundled WebView HTML contains GPS bridge & zone matcher
try {
  const apkHtml = execFileSync('unzip', ['-p', apkPath, 'assets/public/index.html'], {
    encoding: 'utf8',
    maxBuffer: 20 * 1024 * 1024,
  });
  for (const sym of ['_kmDetectNativeGps', 'kmMatchNearestZone', 'Plugins.Geolocation']) {
    if (apkHtml.includes(sym)) {
      pass(`APK WebView asset ${sym}`, 'present in assets/public/index.html');
    } else {
      fail(`APK WebView asset ${sym}`, 'missing from assets/public/index.html');
    }
  }
} catch (err) {
  fail('APK assets/public/index.html', err.message);
}

console.log(`=== APK GPS Verification Summary: ${passed} passed, ${failed} failed ===`);
if (failed > 0) process.exit(1);
