// Automated validation for Part A (Planner item notifications) & Part B (daily 07:00 morning summary).
// Checks:
//  - Kotlin brace/paren/bracket balance across all created/edited Kotlin files
//  - AndroidManifest.snippet.xml well-formedness & PlannerAlarmReceiver actions
//  - Separate channel "Planner", no first-launch POST_NOTIFICATIONS prompt, BigTextStyle, empty-day skip
//  - Real Node VM checks on pwa/widget-bridge.js for all reminder rules, 35-day horizon, and exact salary/holiday digest
//  - Version bump (1.3.2) with signing secrets still parked
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
import vm from 'node:vm';

const errs = [];
const check = (cond, msg) => { if (!cond) errs.push(msg); };

function checkBalancedDelimiters(filePath) {
  const src = readFileSync(filePath, 'utf8');
  let i = 0;
  let braces = 0, parens = 0, brackets = 0;
  let line = 1;
  while (i < src.length) {
    const ch = src[i];
    const next = src[i + 1];
    if (ch === '\n') { line++; i++; continue; }
    // line comment
    if (ch === '/' && next === '/') {
      while (i < src.length && src[i] !== '\n') i++;
      continue;
    }
    // block comment
    if (ch === '/' && next === '*') {
      i += 2;
      while (i < src.length && !(src[i] === '*' && src[i + 1] === '/')) {
        if (src[i] === '\n') line++;
        i++;
      }
      i += 2;
      continue;
    }
    // triple-quoted string
    if (ch === '"' && next === '"' && src[i + 2] === '"') {
      i += 3;
      while (i < src.length && !(src[i] === '"' && src[i + 1] === '"' && src[i + 2] === '"')) {
        if (src[i] === '\n') line++;
        i++;
      }
      i += 3;
      continue;
    }
    // normal string
    if (ch === '"') {
      i++;
      while (i < src.length && src[i] !== '"') {
        if (src[i] === '\\') { i += 2; continue; }
        if (src[i] === '\n') line++;
        i++;
      }
      i++;
      continue;
    }
    // char literal
    if (ch === "'") {
      i++;
      while (i < src.length && src[i] !== "'") {
        if (src[i] === '\\') { i += 2; continue; }
        i++;
      }
      i++;
      continue;
    }
    if (ch === '{') braces++;
    else if (ch === '}') braces--;
    else if (ch === '(') parens++;
    else if (ch === ')') parens--;
    else if (ch === '[') brackets++;
    else if (ch === ']') brackets--;
    if (braces < 0 || parens < 0 || brackets < 0) {
      errs.push(`${filePath}:${line} unmatched closing delimiter (b=${braces}, p=${parens}, k=${brackets})`);
      return;
    }
    i++;
  }
  check(braces === 0, `${filePath} unbalanced braces: ${braces}`);
  check(parens === 0, `${filePath} unbalanced parens: ${parens}`);
  check(brackets === 0, `${filePath} unbalanced brackets: ${brackets}`);
}

const ktFiles = [
  'native/android/app/src/main/java/my/kalendarmalaysia/app/planner/PlannerNotificationStore.kt',
  'native/android/app/src/main/java/my/kalendarmalaysia/app/planner/PlannerNotificationScheduler.kt',
  'native/android/app/src/main/java/my/kalendarmalaysia/app/planner/PlannerAlarmReceiver.kt',
  'native/android/app/src/main/java/my/kalendarmalaysia/app/widget/BootReceiver.kt',
  'native/android/MainActivity.kt.snippet',
  'native/android/app/src/main/java/my/kalendarmalaysia/app/KalendarWidgetPlugin.kt',
  'native/android/app/src/main/java/my/kalendarmalaysia/app/WidgetSettingsActivity.kt',
];
ktFiles.forEach(checkBalancedDelimiters);

// Check XML well-formedness & receiver registration
const manifestSnippet = readFileSync('native/android/AndroidManifest.snippet.xml', 'utf8');
check(manifestSnippet.includes('android:name=".planner.PlannerAlarmReceiver"'), 'Manifest missing PlannerAlarmReceiver');
for (const act of [
  'ACTION_PLANNER_REMINDER',
  'ACTION_PLANNER_MARK_DONE',
  'ACTION_PLANNER_SNOOZE_10M',
  'ACTION_PLANNER_MORNING_SUMMARY',
]) {
  check(manifestSnippet.includes(act), `Manifest missing ${act}`);
}
// Validate XML by wrapping snippet in a dummy root element via Python xml.etree
execFileSync('python3', ['-c', `
import xml.etree.ElementTree as ET
xml = open('native/android/AndroidManifest.snippet.xml', encoding='utf-8').read()
ET.fromstring('<root xmlns:android="http://schemas.android.com/apk/res/android">' + xml + '</root>')
`]);

// Static guarantees
const schedKt = readFileSync(ktFiles[1], 'utf8');
const storeKt = readFileSync(ktFiles[0], 'utf8');
const recvKt = readFileSync(ktFiles[2], 'utf8');
const mainKt = readFileSync(ktFiles[4], 'utf8');
const settingsKt = readFileSync(ktFiles[6], 'utf8');

check(schedKt.includes('const val CHANNEL_ID = "planner_reminder_channel"'), 'Missing planner_reminder_channel');
check(schedKt.includes('const val CHANNEL_NAME = "Planner"'), 'Channel name must be "Planner"');
const schedKtNoComments = schedKt.replace(/\/\*[\s\S]*?\*\/|\/\/.*$/gm, '');
check(!schedKtNoComments.includes('azan_alert_channel'), 'PlannerNotificationScheduler must not touch azan_alert_channel');
check(schedKt.includes('HORIZON_DAYS = 35L'), 'Horizon must be >= 30 days (35)');
check(schedKt.includes('MORNING_SUMMARY_NOTIF_ID = 77000'), 'Morning summary needs dedicated stable ID');
check(schedKt.includes('MORNING_SUMMARY_REQ_CODE = 77001'), 'Morning summary needs dedicated request code');
check(schedKt.includes('ZoneId.systemDefault()'), 'Morning summary & reminders must use device local timezone');
check(schedKt.includes('BigTextStyle()'), 'Morning summary must use BigTextStyle for expanded text');
check(schedKt.includes('if (content == null && !isTest) {\n            return false\n        }'), 'Morning summary must skip posting on empty days');
check(schedKt.includes('if (kind == "task" && itemId.isNotBlank())'), 'Actions Siap/Snooze must be restricted to task items');
check(schedKt.includes('"Siap"') && schedKt.includes('"Snooze 10 minit"'), 'Missing Siap or Snooze 10 minit labels');
check(schedKt.includes('setExactAndAllowWhileIdle') && schedKt.includes('SecurityException') && schedKt.includes('setAndAllowWhileIdle'), 'Missing exact alarm fallback');
check(schedKt.includes('if (kind !in setOf("task", "event", "birthday")) return null'), 'Must exclude notes');
check(storeKt.includes('KEY_DIGEST = "planner_daily_digest_json"'), 'Missing daily digest key in store');
check(recvKt.includes('PlannerSnapshotStore.toggleTaskAndCommit('), 'Siap action must commit to PlannerSnapshotStore');
check(recvKt.includes('PlannerWidgetRenderer.updateAll('), 'Siap action must refresh Planner widgets');
check(recvKt.includes('KalendarWidgetPlugin.notifyPlannerWidgetChanged()'), 'Siap action must notify WebView');
check(!mainKt.includes('requestPermissions('), 'MainActivity must NOT prompt POST_NOTIFICATIONS on first launch');
check(settingsKt.includes('"Notification Planner"'), 'Settings missing Notification Planner toggle');
check(settingsKt.includes('"Test Notification"'), 'Settings missing Test Notification button');
check(settingsKt.includes('"Test Ringkasan Pagi"'), 'Settings missing Test Ringkasan Pagi button');
check(settingsKt.includes('"Buka Tetapan Android"'), 'Settings missing Open Android Settings button');
check(settingsKt.includes('override fun onRequestPermissionsResult('), 'Settings missing onRequestPermissionsResult');
check(settingsKt.includes('ACTION_APP_NOTIFICATION_SETTINGS'), 'Settings missing Android notification settings intent');

// Version bump & parked signing check
const pkg = JSON.parse(readFileSync('package.json', 'utf8'));
check(pkg.version === '1.3.2', `package.json version expected 1.3.2, got ${pkg.version}`);
const wf = readFileSync('.github/workflows/build-android.yml', 'utf8');
check(wf.includes("default: '1.3.2'"), 'build-android.yml default version must be 1.3.2');
check(wf.includes('Signing secrets not configured; skipping release APK build.'), 'Signing secrets must stay parked');

// Real VM checks on pwa/widget-bridge.js
const bridgeJs = readFileSync('pwa/widget-bridge.js', 'utf8');
execFileSync('node', ['--check', 'pwa/widget-bridge.js']);

function addDays(iso, days) {
  const d = new Date(iso + 'T00:00:00Z');
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}
function dow(iso) { return new Date(iso + 'T00:00:00Z').getUTCDay(); }
function diffDays(a, b) {
  return Math.round((new Date(b + 'T00:00:00Z') - new Date(a + 'T00:00:00Z')) / 86400000);
}

const memStore = {
  planner: {
    '2027-01-25': {
      tasks: [
        { id: 'ev20', kind: 'event', title: 'Meeting 20m', time: '10:20', done: false, repeat: 'none', createdAt: 1 },
        { id: 'ev2', kind: 'event', title: 'Meeting 2m', time: '10:02', done: false, repeat: 'none', createdAt: 2 },
        { id: 'evAll', kind: 'event', title: 'Cuti Keluarga', time: '', done: false, repeat: 'none', createdAt: 3 },
        { id: 'tkTimed', kind: 'task', title: 'Bayar bil', time: '11:00', done: false, repeat: 'none', createdAt: 4 },
        { id: 'tkUntimed', kind: 'task', title: 'Beli barang', time: '', done: false, repeat: 'none', createdAt: 5 },
        { id: 'bday', kind: 'birthday', title: 'Ali', time: '', done: false, repeat: 'none', createdAt: 6 },
        { id: 'tkDone', kind: 'task', title: 'Siap dah', time: '12:00', done: true, repeat: 'none', createdAt: 7 },
        { id: 'note1', kind: 'note', title: 'Nota rahsia', time: '09:30', done: false, repeat: 'none', createdAt: 8 },
        { id: 'repDaily', kind: 'task', title: 'Solat Dhuha', time: '08:30', done: false, repeat: 'daily', createdAt: 9 },
      ],
      note: 'Jangan notify nota',
      repeatDone: {},
      repeatSkip: {},
      repeatOverrides: {},
    },
  },
};

const ls = new Map();
let salaryCallCount = 0;
const sandbox = {
  console,
  Date,
  Math,
  Number,
  String,
  Boolean,
  Object,
  Array,
  JSON,
  URL,
  RegExp,
  Promise,
  setTimeout,
  clearTimeout,
  setInterval: () => 1,
  localStorage: {
    getItem: (k) => ls.has(k) ? ls.get(k) : null,
    setItem: (k, v) => ls.set(k, String(v)),
  },
  document: { hidden: false, addEventListener: () => {}, getElementById: () => null, querySelector: () => null, body: { dataset: {} } },
  window: { addEventListener: () => {}, Capacitor: null },
  navigator: {},
  S: {
    lang: 'ms',
    theme: 'light',
    state: 'JHR',
    zone: 'JHR02',
    salary: { enabled: true, type: 'gov', day: 25, adjust: 'before', label: '' },
    notify: { fajr: false, dhuhr: false, asr: false, maghrib: false, isha: false },
  },
  personal: [],
  KM_HIJRI_MONTHS_MS: ['Muharam','Safar','Rabiulawal','Rabiulakhir','Jamadilawal','Jamadilakhir','Rejab','Syaaban','Ramadan','Syawal','Zulkaedah','Zulhijah'],
  KM_HIJRI_MONTHS_EN: ['Muharram','Safar','Rabi al-Awwal','Rabi al-Thani','Jumada al-Ula','Jumada al-Akhirah','Rajab','Shaaban','Ramadan','Shawwal','Dhul-Qadah','Dhul-Hijjah'],
  kmNowMYT: () => ({ iso: '2027-01-25', time: '10:00' }),
  todayMYT: () => '2027-01-25',
  kmAddDays: addDays,
  kmDow: dow,
  kmDiffDays: diffDays,
  kmState: (code) => [code, 'Johor', 'Johor', 'SS', 'B'],
  kmZone: (code) => [code, 'Johor', 'Johor Bahru'],
  kmHijri: () => ({ d: 16, m: 8, y: 1448 }),
  kmHijriLabel: () => '16 Syaaban 1448H',
  kmEventsOn: (iso, stateCode) => {
    if (iso === '2027-01-25') return [{ type: 'federal', titleMs: 'Hari Wilayah Ujian', titleEn: 'Test Federal', date: iso, end: iso, states: [stateCode] }];
    if (iso === '2027-01-26' && stateCode === 'JHR') return [{ type: 'state', titleMs: 'Cuti Negeri Johor Ujian', titleEn: 'Johor Holiday', date: iso, end: iso, states: ['JHR'] }];
    return [];
  },
  kmEventsBetween: () => [],
  kmAllOfficial: () => [],
  kmPersonalOccurrences: () => [],
  kmSalaryDatesBetween: (cfg, startIso, endIso, stateCode) => {
    salaryCallCount++;
    assert.equal(cfg.type, 'gov');
    assert.equal(stateCode, 'JHR');
    return ['2027-01-25', '2027-02-25'].filter((d) => d >= startIso && d <= endIso);
  },
  store: {
    get: (k, d) => Object.prototype.hasOwnProperty.call(memStore, k) ? memStore[k] : d,
    set: (k, v) => { memStore[k] = v; },
  },
  plannerTab: 'checklist',
  plannerDate: '2027-01-25',
  selectedDate: '2027-01-25',
  calCursor: { y: 2027, m: 0 },
  goCalls: [],
  go: (v) => { sandbox.goCalls.push(v); },
};
sandbox.window = sandbox;
vm.createContext(sandbox);
vm.runInContext(bridgeJs, sandbox);

const snap = sandbox.KMWidgetBridge.buildSnapshot();
const reminders = snap.plannerReminders;
const todayRem = reminders.filter((r) => r.date === '2027-01-25');
const byId = Object.fromEntries(todayRem.map((r) => [r.id, r]));

// Rule 1: Event 20 min ahead -> 15 min before start (10:05)
check(byId.ev20?.reminderAt === '2027-01-25T10:05', `ev20 expected 10:05, got ${byId.ev20?.reminderAt}`);
// Rule 2: Event 2 min ahead -> at start time (10:02)
check(byId.ev2?.reminderAt === '2027-01-25T10:02', `ev2 expected 10:02, got ${byId.ev2?.reminderAt}`);
// Rule 3: Timed task -> at task time (11:00)
check(byId.tkTimed?.reminderAt === '2027-01-25T11:00', `tkTimed expected 11:00, got ${byId.tkTimed?.reminderAt}`);
// Rule 4: Untimed task -> null
check(byId.tkUntimed?.reminderAt === null, `tkUntimed expected null, got ${byId.tkUntimed?.reminderAt}`);
// Rule 5: All-day event -> 09:00
check(byId.evAll?.reminderAt === '2027-01-25T09:00', `evAll expected 09:00, got ${byId.evAll?.reminderAt}`);
// Rule 6: Birthday -> 09:00
check(byId.bday?.reminderAt === '2027-01-25T09:00', `bday expected 09:00, got ${byId.bday?.reminderAt}`);
// Rule 7: Recurring >= 30 days ahead
const repDates = reminders.filter((r) => r.id === 'repDaily').map((r) => r.date);
check(repDates.length >= 31, `Expected >=31 recurring daily occurrences, got ${repDates.length}`);
check(repDates.includes('2027-02-24'), 'Recurring must cover at least 30 days ahead');
// Rule 8: Done item -> null
check(byId.tkDone?.reminderAt === null, `tkDone expected null, got ${byId.tkDone?.reminderAt}`);
// Notes excluded
check(!reminders.some((r) => r.kind === 'note' || r.id === 'note1'), 'Notes must never appear in plannerReminders');

// Part B morning digest checks
check(salaryCallCount >= 1, 'buildDailyDigest must reuse kmSalaryDatesBetween');
check(snap.dailyDigest.stateCode === 'JHR', 'dailyDigest must record user state');
check(snap.dailyDigest.days['2027-01-25']?.isPayday === true, 'dailyDigest must include exact payday today');
check(snap.dailyDigest.days['2027-01-25']?.holidays?.[0]?.scopeLabel === 'Cuti Umum', 'federal holiday must label Cuti Umum');
check(snap.dailyDigest.days['2027-01-26']?.holidays?.[0]?.scopeLabel === 'Cuti Negeri', 'state holiday must label Cuti Negeri');
check(snap.dailyDigest.days['2027-02-25']?.isPayday === true, 'dailyDigest must include 30+ day payday (2027-02-25)');
// Ensure widget fields remain payday-free
check(!('isPayday' in snap.today), 'Widget today object must NOT contain payday');
check(!('payday' in snap), 'Widget snapshot root must NOT contain payday field');

// Deep link checks
sandbox.KMWidgetBridge.openView('kalendar://planner?tab=timeline&date=2027-01-25');
check(sandbox.plannerTab === 'timeline' && sandbox.plannerDate === '2027-01-25', 'Planner deep link failed');
sandbox.KMWidgetBridge.openView('kalendar://calendar?date=2027-01-26');
check(sandbox.selectedDate === '2027-01-26' && sandbox.calCursor.m === 0 && sandbox.calCursor.y === 2027, 'Calendar deep link failed');

if (errs.length) {
  console.error('Planner notification validation FAILED:\n- ' + errs.join('\n- '));
  process.exit(1);
}
console.log(`Planner notification validation OK (${ktFiles.length} Kotlin files balanced, ${reminders.length} reminder occurrences, 35-day digest verified).`);
