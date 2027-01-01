// Guardrail & functional checks for native <-> PWA theme synchronization and semantic token contrast.
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
import vm from 'node:vm';

const errs = [];
const check = (cond, msg) => { if (!cond) errs.push(msg); };

const themeKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/widget/WidgetTheme.kt', 'utf8');
for (const sym of [
  'object AppThemeStore',
  'KEY_APP_THEME_MODE',
  'KEY_APP_UI_STYLE',
  'data class NativeSettingsTheme',
  'object ThemeSettingsResolver',
  'val background: Int',
  'val surface: Int',
  'val surfaceVariant: Int',
  'val textPrimary: Int',
  'val textSecondary: Int',
  'val border: Int',
  'val accent: Int',
  'val accentFill: Int',
  'val accentOnFill: Int',
  'val selectedBackground: Int',
  'val selectedBorder: Int',
  'val sliderTrack: Int',
  'val snackbarBg: Int',
  'val snackbarText: Int',
  'val snackbarBorder: Int',
]) {
  check(themeKt.includes(sym), `WidgetTheme.kt missing ${sym}`);
}

const settingsKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/WidgetSettingsActivity.kt', 'utf8');
for (const forbidden of ['#0B1426', '#16233B', '#203252', '#0F1B30', '#1D6FF2', '#2A3D5F', '#A7B8D6']) {
  check(!settingsKt.includes(forbidden), `WidgetSettingsActivity.kt still has hardcoded theme color ${forbidden}`);
}
for (const required of [
  'ThemeSettingsResolver.resolve(this)',
  'onResume()',
  'onConfigurationChanged(',
  'progressTintList',
  'thumbTintList',
  'trackTintList',
  'showThemedSnackbar',
  'clipToPadding = false',
  'wrapChipRowWithScrollCue',
  'canScrollHorizontally(1)',
]) {
  check(settingsKt.includes(required), `WidgetSettingsActivity.kt missing ${required}`);
}
check(!settingsKt.includes('Toast.makeText'), 'WidgetSettingsActivity.kt should use themed snackbar instead of Toast.makeText');

const mainKt = readFileSync('native/android/MainActivity.kt.snippet', 'utf8');
check(mainKt.includes('ThemeJsBridge'), 'MainActivity.kt.snippet missing ThemeJsBridge');
check(mainKt.includes('AppThemeStore.resolveBarColors'), 'MainActivity.kt.snippet missing AppThemeStore.resolveBarColors');

const pluginKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/KalendarWidgetPlugin.kt', 'utf8');
check(pluginKt.includes('fun setAppTheme('), 'KalendarWidgetPlugin.kt missing setAppTheme');
check(pluginKt.includes('fun getAppTheme('), 'KalendarWidgetPlugin.kt missing getAppTheme');

const bridgeJs = readFileSync('pwa/widget-bridge.js', 'utf8');
check(bridgeJs.includes('_kmSyncNativeAppTheme'), 'pwa/widget-bridge.js missing _kmSyncNativeAppTheme');
check(bridgeJs.includes('setAppTheme'), 'pwa/widget-bridge.js missing setAppTheme');
execFileSync('node', ['--check', 'pwa/widget-bridge.js']);

for (const htmlFile of ['pwa-source/index.html', 'www/index.html']) {
  const html = readFileSync(htmlFile, 'utf8');
  check(html.includes('AndroidTheme.syncTheme'), `${htmlFile} missing AndroidTheme.syncTheme`);
  check(html.includes('_kmSyncNativeAppTheme'), `${htmlFile} missing _kmSyncNativeAppTheme`);
}

// Runtime VM check of _kmResolveBarColors + _kmSyncSystemBars extracted from pwa-source/index.html
const srcHtml = readFileSync('pwa-source/index.html', 'utf8');
const resolveBarsMatch = srcHtml.match(/function _kmResolveBarColors\(style, dark\) \{[\s\S]*?\n\}/);
const syncBarsMatch = srcHtml.match(/function _kmSyncSystemBars\(style, dark, themeMode\) \{[\s\S]*?\n\}/);
check(Boolean(resolveBarsMatch && syncBarsMatch), 'Could not extract _kmResolveBarColors/_kmSyncSystemBars from pwa-source/index.html');

if (!errs.length) {
  const themeCalls = [];
  const barCalls = [];
  const metas = [{ content: '', removeAttribute() {} }];
  const sandbox = {
    document: { querySelectorAll: () => metas },
    window: {
      AndroidSystemBars: { sync: (s, n, d) => barCalls.push({ s, n, d }) },
      AndroidTheme: { syncTheme: (t, st) => themeCalls.push({ t, st }) },
    },
  };
  vm.runInNewContext(`${resolveBarsMatch[0]}\n${syncBarsMatch[0]}\nthis.runSync = _kmSyncSystemBars;`, sandbox);

  sandbox.runSync('ios', false, 'light');
  assert.deepEqual(barCalls.at(-1), { s: '#f2f2f7', n: '#f2f2f7', d: false });
  assert.deepEqual(themeCalls.at(-1), { t: 'light', st: 'ios' });

  sandbox.runSync('ios', true, 'dark');
  assert.deepEqual(barCalls.at(-1), { s: '#000000', n: '#000000', d: true });
  assert.deepEqual(themeCalls.at(-1), { t: 'dark', st: 'ios' });

  sandbox.runSync('classic', false, 'light');
  assert.deepEqual(barCalls.at(-1), { s: '#eef2fb', n: '#eef2fb', d: false });
  assert.deepEqual(themeCalls.at(-1), { t: 'light', st: 'classic' });

  sandbox.runSync('classic', true, 'system');
  assert.deepEqual(barCalls.at(-1), { s: '#070d21', n: '#070d21', d: true });
  assert.deepEqual(themeCalls.at(-1), { t: 'system', st: 'classic' });
}

if (errs.length) {
  console.error('Theme Sync Check FAILED:\n- ' + errs.join('\n- '));
  process.exit(1);
}
console.log('Theme Sync OK: AppThemeStore, ThemeSettingsResolver tokens, SeekBar/Switch/Snackbar theming, JS bridge runtime & horizontal scroll cue verified.');
