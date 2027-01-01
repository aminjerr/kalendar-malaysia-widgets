// Regression check for GPS permissions, Capacitor Geolocation plugin wiring,
// Android manifest/bridge presence, and Shah Alam / zone matching correctness.
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
import vm from 'node:vm';

const errs = [];
const check = (cond, msg) => { if (!cond) errs.push(msg); };

const pkg = JSON.parse(readFileSync('package.json', 'utf8'));
check(Boolean(pkg.dependencies?.['@capacitor/geolocation']), 'package.json missing @capacitor/geolocation');

const installNative = readFileSync('scripts/install-native.mjs', 'utf8');
check(installNative.includes('ACCESS_COARSE_LOCATION'), 'install-native.mjs missing ACCESS_COARSE_LOCATION');
check(installNative.includes('ACCESS_FINE_LOCATION'), 'install-native.mjs missing ACCESS_FINE_LOCATION');

const pluginKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/KalendarWidgetPlugin.kt', 'utf8');
for (const sym of [
  'getLocationDiagnostics',
  'markLocationPermissionAsked',
  'getNativeLocationFallback',
  'openAppSettings',
  'openLocationSettings',
  'hasExplicitLocation',
]) {
  check(pluginKt.includes(sym), `KalendarWidgetPlugin.kt missing ${sym}`);
}

const bridgeJs = readFileSync('pwa/widget-bridge.js', 'utf8');
for (const sym of [
  'Plugins.Geolocation',
  'checkPermissions',
  'requestPermissions',
  'getCurrentPosition',
  'getLocationDiagnostics',
  'getNativeLocationFallback',
  'openAppSettings',
  'openLocationSettings',
  'hasExplicitLocation',
]) {
  check(bridgeJs.includes(sym), `pwa/widget-bridge.js missing ${sym}`);
}
execFileSync('node', ['--check', 'pwa/widget-bridge.js']);

for (const file of ['pwa-source/index.html', 'www/index.html']) {
  const html = readFileSync(file, 'utf8');
  for (const sym of [
    'kmMatchNearestZone',
    'kmApplyDetectedZone',
    'runGpsZoneDetection',
    'permission_denied',
    'permission_permanently_denied',
    'location_services_disabled',
    'gpsConfirmOverlay',
    'gpsFeedback',
  ]) {
    check(html.includes(sym), `${file} missing ${sym}`);
  }
}

// Functional VM test of KM_STATES + KM_ZONES + kmMatchNearestZone extracted from pwa-source/index.html
const srcHtml = readFileSync('pwa-source/index.html', 'utf8');
const statesMatch = srcHtml.match(/const KM_STATES = \[\s*[\s\S]*?\n\];/);
const zonesMatch = srcHtml.match(/const KM_ZONES = \[\s*[\s\S]*?\n\];/);
const kmStateMatch = srcHtml.match(/function kmState\(code\) \{[^\n]+\}/);
const havMatch = srcHtml.match(/function kmHaversineKm\(lat1, lon1, lat2, lon2\) \{[\s\S]*?\n  \}/);
const zoneMatcherMatch = srcHtml.match(/function kmMatchNearestZone\(lat, lng\) \{[\s\S]*?\n  \}/);

check(Boolean(statesMatch && zonesMatch && kmStateMatch && havMatch && zoneMatcherMatch),
  'Could not extract zone-matching functions from pwa-source/index.html');

if (!errs.length) {
  const sandbox = { Math, Number, Infinity };
  vm.runInNewContext([
    statesMatch[0],
    zonesMatch[0],
    kmStateMatch[0],
    havMatch[0],
    zoneMatcherMatch[0],
    'this.kmMatchNearestZone = kmMatchNearestZone;'
  ].join('\n'), sandbox);

  const matchZone = sandbox.kmMatchNearestZone;

  const shahAlam = matchZone(3.0738, 101.5183);
  assert.equal(shahAlam.ok, true);
  assert.equal(shahAlam.stateCode, 'SGR');
  assert.equal(shahAlam.stateNameMs, 'Selangor');
  assert.equal(shahAlam.zoneCode, 'SGR01');
  assert.equal(shahAlam.schoolGroup, 'B');

  const kl = matchZone(3.1390, 101.6869);
  assert.equal(kl.ok, true);
  assert.equal(kl.stateCode, 'KUL');
  assert.equal(kl.zoneCode, 'WLY01');

  const kb = matchZone(6.1254, 102.2381);
  assert.equal(kb.ok, true);
  assert.equal(kb.stateCode, 'KTN');
  assert.equal(kb.zoneCode, 'KTN01');
  assert.equal(kb.schoolGroup, 'A');

  const kuching = matchZone(1.5533, 110.3592);
  assert.equal(kuching.ok, true);
  assert.equal(kuching.stateCode, 'SWK');
  assert.equal(kuching.zoneCode, 'SWK08');

  const london = matchZone(51.5074, -0.1278);
  assert.equal(london.ok, false);
  assert.equal(london.reason, 'unmatched');

  const invalid = matchZone(NaN, 101.5);
  assert.equal(invalid.ok, false);
  assert.equal(invalid.reason, 'unmatched');

  const zero = matchZone(0, 0);
  assert.equal(zero.ok, false);
  assert.equal(zero.reason, 'unmatched');
}

if (errs.length) {
  console.error('GPS Regression Check FAILED:\n- ' + errs.join('\n- '));
  process.exit(1);
}
console.log('GPS Regression OK: permissions, Capacitor Geolocation, diagnostics/fallback & Shah Alam -> SGR01 verified.');
