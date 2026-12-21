// Dependency-free structural validation of a widget snapshot.
// Usage: node scripts/validate-snapshot.mjs <snapshot.json>
import { readFileSync } from 'node:fs';
const data = JSON.parse(readFileSync(process.argv[2], 'utf8'));
const errs = [];
const req = ['schemaVersion','generatedAt','timezone','language','theme',
  'location','today','prayerDays','month','upcomingHolidays',
  'upcomingSchoolBreaks','status'];
for (const k of req) if (!(k in data)) errs.push(`missing ${k}`);
if (data.schemaVersion !== 1) errs.push('schemaVersion must be 1');
if (data.timezone !== 'Asia/Kuala_Lumpur') errs.push('timezone must be Asia/Kuala_Lumpur');
if (!/^[A-Z]{3}\d{2}$/.test(data.location?.zoneCode || '')) errs.push('bad zoneCode');
if (data.month?.days?.length !== 42) errs.push('month.days must have 42 cells');
if ((data.prayerDays?.length ?? 99) > 14) errs.push('prayerDays max 14');
for (const d of data.prayerDays || []) {
  for (const k of ['date','fajr','dhuhr','asr','maghrib','isha']) {
    if (!d[k]) errs.push(`prayerDay ${d.date} missing ${k}`);
  }
  for (const k of ['fajr','dhuhr','asr','maghrib','isha']) {
    if (d[k] && !/^\d{2}:\d{2}$/.test(d[k])) errs.push(`bad time ${d.date} ${k}=${d[k]}`);
  }
}
if (!['live','cache','none'].includes(data.status?.prayerSource)) {
  errs.push('status.prayerSource invalid');
}
if (errs.length) { console.error(errs.join('\n')); process.exit(1); }
console.log('Snapshot OK:', data.location.zoneCode, data.today.date,
  `${data.prayerDays.length} prayer days`);
