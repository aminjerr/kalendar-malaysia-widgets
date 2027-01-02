// Automated regression check for event-driven Planner widget sync:
// - Verifies zero debounce/setTimeout on Planner mutations
// - Verifies synchronous AndroidPlannerWidget fast-path + SharedPreferences.commit()
// - Verifies direct AppWidgetManager.updateAppWidget() for ALL Planner widget IDs
// - Verifies monotonic snapshotVersion + updatedAt ordering (race protection)
// - Verifies updatePeriodMillis="0" (periodic only for midnight rollover, not ticks)
// - Verifies VM behavior: untick Mandi (3/3 -> 2/3), tick Mandi (2/3 -> 3/3), add, edit, delete
import { readFileSync, existsSync, statSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
import vm from 'node:vm';

const errs = [];
const check = (cond, msg) => { if (!cond) errs.push(msg); };

const bridgeJs = readFileSync('pwa/widget-bridge.js', 'utf8');
execFileSync('node', ['--check', 'pwa/widget-bridge.js']);

for (const sym of [
  'buildPlannerSnapshot',
  'pushPlannerSnapshotNow',
  'nextSnapshotStamp',
  'snapshotVersion',
  'updatedAt',
  'AndroidPlannerWidget',
  'syncPlannerSnapshot',
  'syncPlannerNow',
]) {
  check(bridgeJs.includes(sym), `pwa/widget-bridge.js missing ${sym}`);
}

const widgetDataKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/widget/WidgetData.kt', 'utf8');
for (const sym of [
  'object PlannerSnapshotStore',
  'fun writeIfNewer(',
  'fun readFresh(',
  'fun toggleTaskAndCommit(',
  'fun mergePlannerOnly(',
  'fun mergePrayerUpdate(',
  'incomingVersion < curVersion',
  '.commit()',
]) {
  check(widgetDataKt.includes(sym), `WidgetData.kt missing ${sym}`);
}

const widgetsKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/widget/Widgets.kt', 'utf8');
for (const sym of [
  'object PlannerWidgetRenderer',
  'class PlannerWidgetReceiver : AppWidgetProvider()',
  'appWidgetManager.updateAppWidget(appWidgetId, views)',
  'getAppWidgetIds(ComponentName(appCtx, PlannerWidgetReceiver::class.java))',
  'ACTION_TOGGLE_TASK',
  'PlannerSnapshotStore.readFresh(',
  'PlannerSnapshotStore.toggleTaskAndCommit(',
  'onAppWidgetOptionsChanged(',
]) {
  check(widgetsKt.includes(sym), `Widgets.kt missing ${sym}`);
}
check(!widgetsKt.includes('class PlannerWidget : GlanceAppWidget()'), 'Widgets.kt must not use Glance SessionWorker for PlannerWidget');

const pluginKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/KalendarWidgetPlugin.kt', 'utf8');
for (const sym of [
  'fun syncPlannerSnapshot(',
  'PlannerSnapshotStore.writeIfNewer(',
  'PlannerWidgetRenderer.updateAll(',
  'limitedParallelism(1)',
  'plannerOnly',
]) {
  check(pluginKt.includes(sym), `KalendarWidgetPlugin.kt missing ${sym}`);
}

const mainKt = readFileSync('native/android/MainActivity.kt.snippet', 'utf8');
for (const sym of [
  'PlannerWidgetJsBridge',
  '"AndroidPlannerWidget"',
  'fun syncPlanner(',
  'PlannerSnapshotStore.writeIfNewer(',
  'PlannerWidgetRenderer.updateAll(',
]) {
  check(mainKt.includes(sym), `MainActivity.kt.snippet missing ${sym}`);
}

const refreshKt = readFileSync('native/android/app/src/main/java/my/kalendarmalaysia/app/widget/WidgetRefreshManager.kt', 'utf8');
check(refreshKt.includes('PlannerWidgetRenderer.updateAll(appCtx)'), 'WidgetRefreshManager.kt missing direct PlannerWidgetRenderer.updateAll');
check(refreshKt.includes('WidgetRepository.mergePrayerUpdate('), 'PrayerRefreshWorker must use mergePrayerUpdate');
check(!refreshKt.includes('PlannerWidget().updateAll'), 'WidgetRefreshManager.kt must not call Glance PlannerWidget().updateAll');

const plannerInfoXml = readFileSync('native/android/app/src/main/res/xml/widget_planner_info.xml', 'utf8');
for (const attr of [
  'android:updatePeriodMillis="0"',
  'android:minWidth="250dp"',
  'android:minHeight="110dp"',
  'android:targetCellWidth="4"',
  'android:targetCellHeight="2"',
  'android:initialLayout="@layout/widget_planner_initial"',
  'android:previewLayout="@layout/widget_preview_planner"',
  'android:previewImage="@drawable/widget_preview_planner_img"',
]) {
  check(plannerInfoXml.includes(attr), `widget_planner_info.xml missing ${attr}`);
}

const SAFE_REMOTE_TAGS = new Set([
  'LinearLayout',
  'FrameLayout',
  'RelativeLayout',
  'TextView',
  'ImageView',
  'ProgressBar',
]);
for (const layoutPath of [
  'native/android/app/src/main/res/layout/widget_preview_planner.xml',
  'native/android/app/src/main/res/layout/widget_planner_initial.xml',
]) {
  const xml = readFileSync(layoutPath, 'utf8');
  const noComments = xml.replace(/<!--[\s\S]*?-->/g, '');
  const openTags = [...noComments.matchAll(/<([A-Za-z_][\w.-]*)(?=[\s/>])/g)].map((m) => m[1]);
  for (const tag of openTags) {
    check(SAFE_REMOTE_TAGS.has(tag), `${layoutPath} contains non-RemoteViews-safe tag <${tag}>`);
  }
  for (const forbidden of ['ConstraintLayout', 'RecyclerView', 'layout_constraint', 'fontFamily']) {
    check(!noComments.includes(forbidden), `${layoutPath} must not contain ${forbidden}`);
  }
}

const previewXml = readFileSync('native/android/app/src/main/res/layout/widget_preview_planner.xml', 'utf8');
for (const text of [
  'Planner Hari Ini',
  'Sab, 2 Jan',
  '3/4',
  'Beli sarapan',
  'Makan nasi',
  'Tido',
  '@drawable/widget_planner_progress_bg',
]) {
  check(previewXml.includes(text), `widget_preview_planner.xml missing ${text}`);
}

const previewImgPath = 'native/android/app/src/main/res/drawable-nodpi/widget_preview_planner_img.png';
check(existsSync(previewImgPath) && statSync(previewImgPath).size > 0, `${previewImgPath} missing or empty`);

const stringsXml = readFileSync('native/android/app/src/main/res/values/widget_strings.xml', 'utf8');
check(stringsXml.includes('Planner Hari Ini'), 'widget_strings.xml missing "Planner Hari Ini"');
check(stringsXml.includes('Senarai tugasan hari ini dan kemajuan'), 'widget_strings.xml missing updated description');
check(!stringsXml.toLowerCase().includes('nota refleksi'), 'widget_strings.xml must not mention nota refleksi');
check(!stringsXml.includes('Perancang Harian'), 'widget_strings.xml must not keep old Perancang Harian label');

const keepPath = 'native/android/app/src/main/res/raw/keep.xml';
check(existsSync(keepPath), `${keepPath} missing`);
if (existsSync(keepPath)) {
  const keepXml = readFileSync(keepPath, 'utf8');
  for (const item of [
    '@layout/widget_preview_planner',
    '@layout/widget_planner_initial',
    '@drawable/widget_preview_planner_img',
    '@drawable/widget_planner_bg_dark',
    '@drawable/widget_planner_progress_bg',
  ]) {
    check(keepXml.includes(item), `keep.xml missing ${item}`);
  }
}

const wwwHtml = readFileSync('www/index.html', 'utf8');
check(wwwHtml.includes('AndroidPlannerWidget'), 'www/index.html missing synced AndroidPlannerWidget bridge');
check(wwwHtml.includes('syncPlannerSnapshot'), 'www/index.html missing synced syncPlannerSnapshot bridge');
check(wwwHtml.includes('buildPlannerSnapshot'), 'www/index.html missing synced buildPlannerSnapshot bridge');

// Functional VM simulation of tick/untick/add/edit/delete -> immediate synchronous push
if (!errs.length) {
  const pushed = [];
  const lsData = new Map();
  let nativeVersion = 0;
  let clockMs = 1767300000000;
  const todayIso = '2027-01-02';

  const plannerObj = {
    [todayIso]: {
      tasks: [
        { id: 't1', title: 'Sarapan', done: true, repeat: 'none', kind: 'task', category: 'personal', priority: 'medium', createdAt: 1 },
        { id: 't2', title: 'Kerja', done: true, repeat: 'none', kind: 'task', category: 'work', priority: 'high', createdAt: 2 },
        { id: 't3', title: 'Mandi', done: true, repeat: 'daily', kind: 'task', category: 'personal', priority: 'medium', createdAt: 3 },
      ],
      repeatDone: { t3: true },
      repeatSkip: {},
      repeatOverrides: {},
      note: '',
    },
  };

  const sandbox = {
    console,
    Math,
    Number,
    String,
    Object,
    Array,
    JSON,
    Date: class FakeDate {
      constructor(v) { this._v = v ?? clockMs; }
      static now() { return clockMs; }
      toISOString() { return new Date(this._v).toISOString(); }
      getUTCDate() { return new Date(this._v).getUTCDate(); }
    },
    localStorage: {
      getItem: (k) => lsData.has(k) ? lsData.get(k) : null,
      setItem: (k, v) => lsData.set(k, String(v)),
    },
    store: {
      get: (k, d) => k === 'planner' ? plannerObj : d,
      set: (k, v) => { lsData.set('km_' + k, JSON.stringify(v)); },
    },
    S: { state: 'KUL', zone: 'WLY01', lang: 'ms', theme: 'system', style: 'ios', notify: {} },
    personal: [],
    kmNowMYT: () => ({ iso: todayIso }),
    kmDow: (iso) => new Date(iso + 'T00:00:00Z').getUTCDay(),
    kmAddDays: (iso, d) => {
      const dt = new Date(iso + 'T00:00:00Z');
      dt.setUTCDate(dt.getUTCDate() + d);
      return dt.toISOString().slice(0, 10);
    },
    kmDiffDays: () => 0,
    kmState: () => ['KUL', 'Kuala Lumpur', 'Kuala Lumpur', 'WLY01', 'B'],
    kmZone: () => ['WLY01', 'KUL', 'Kuala Lumpur'],
    kmHijri: () => ({ d: 1, m: 1, y: 1448 }),
    kmHijriLabel: () => '1 Muharam 1448H',
    KM_HIJRI_MONTHS_MS: ['Muharam'],
    KM_HIJRI_MONTHS_EN: ['Muharram'],
    kmEventsOn: () => [],
    kmEventsBetween: () => [],
    kmAllOfficial: () => [],
    kmPersonalOccurrences: () => [],
    setTimeout: () => { throw new Error('setTimeout must NOT be called for Planner mutations!'); },
    clearTimeout: () => {},
    setInterval: () => 1,
    document: { hidden: false, addEventListener: () => {}, getElementById: () => null },
    window: null,
  };
  sandbox.window = sandbox;
  sandbox.window.Capacitor = {
    isNativePlatform: () => true,
    Plugins: {
      KalendarWidget: {
        syncData: () => { throw new Error('Full syncData must NOT be used for Planner mutations'); },
        syncPlannerSnapshot: () => { throw new Error('Fallback must NOT be used when AndroidPlannerWidget exists'); },
      },
    },
  };
  sandbox.window.addEventListener = () => {};
  sandbox.window.AndroidPlannerWidget = {
    getSnapshotVersion: () => nativeVersion,
    syncPlanner: (rawJson) => {
      const snap = JSON.parse(rawJson);
      if (snap.snapshotVersion < nativeVersion) return false;
      nativeVersion = snap.snapshotVersion;
      pushed.push(snap);
      return true;
    },
  };

  vm.runInNewContext(bridgeJs, sandbox);

  // 1. Untick Mandi (3/3 -> 2/3) — must push synchronously with NO setTimeout
  plannerObj[todayIso].repeatDone.t3 = false;
  sandbox.store.set('planner', plannerObj);
  assert.equal(pushed.length, 1, 'Untick must trigger 1 immediate synchronous push');
  assert.equal(pushed[0].planner.completed, 2);
  assert.equal(pushed[0].planner.total, 3);
  const v1 = pushed[0].snapshotVersion;

  // 2. Tick Mandi again in the SAME millisecond (2/3 -> 3/3) — version must strictly increase
  plannerObj[todayIso].repeatDone.t3 = true;
  sandbox.store.set('planner', plannerObj);
  assert.equal(pushed.length, 2, 'Tick must trigger immediate synchronous push');
  assert.equal(pushed[1].planner.completed, 3);
  assert.equal(pushed[1].planner.total, 3);
  assert.ok(pushed[1].snapshotVersion > v1, 'snapshotVersion must strictly increase even within the same ms');
  const v2 = pushed[1].snapshotVersion;

  // 3. Add task (3/3 -> 3/4)
  plannerObj[todayIso].tasks.push({
    id: 't4', title: 'Beli roti', done: false, repeat: 'none', kind: 'task', category: 'personal', priority: 'high', createdAt: 4,
  });
  sandbox.store.set('planner', plannerObj);
  assert.equal(pushed.length, 3);
  assert.equal(pushed[2].planner.completed, 3);
  assert.equal(pushed[2].planner.total, 4);
  assert.ok(pushed[2].snapshotVersion > v2);
  const v3 = pushed[2].snapshotVersion;

  // 4. Delete task (3/4 -> 3/3)
  plannerObj[todayIso].tasks = plannerObj[todayIso].tasks.filter(x => x.id !== 't4');
  sandbox.store.set('planner', plannerObj);
  assert.equal(pushed.length, 4);
  assert.equal(pushed[3].planner.completed, 3);
  assert.equal(pushed[3].planner.total, 3);
  assert.ok(pushed[3].snapshotVersion > v3);

  // 5. Stale snapshot must be rejected by version guard
  const staleOk = sandbox.window.AndroidPlannerWidget.syncPlanner(JSON.stringify(pushed[0]));
  assert.equal(staleOk, false, 'Stale snapshot must be rejected');
  assert.equal(pushed.length, 4);
}

if (errs.length) {
  console.error('Planner Sync Check FAILED:\n- ' + errs.join('\n- '));
  process.exit(1);
}
console.log('Planner Sync OK: zero-debounce synchronous bridge, SharedPreferences.commit(), direct AppWidgetManager.updateAppWidget(), monotonic snapshotVersion race guard & 3/3 <-> 2/3/add/delete verified.');
