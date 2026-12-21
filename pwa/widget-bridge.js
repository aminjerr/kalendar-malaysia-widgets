/* KALENDAR MALAYSIA, native widget bridge.
   Payday (Hari Gaji) is intentionally NOT included in widget data.
   Injected only into the Capacitor copy of the PWA (see scripts/sync-pwa.mjs).
   In a normal browser it is inert except for KMWidgetBridge.buildSnapshot(),
   which is used by tests. It never changes app behaviour or storage keys. */
(function () {
  'use strict';
  var MONTHS_MS = ['Januari','Februari','Mac','April','Mei','Jun','Julai',
    'Ogos','September','Oktober','November','Disember'];
  var MONTHS_EN = ['January','February','March','April','May','June','July',
    'August','September','October','November','December'];
  var DAYS_MS = ['Ahad','Isnin','Selasa','Rabu','Khamis','Jumaat','Sabtu'];
  var DAYS_EN = ['Sunday','Monday','Tuesday','Wednesday','Thursday','Friday','Saturday'];
  var CATS = ['federal','state','school','islamic','cultural','personal'];

  function catOf(e) {
    if (e.type === 'federal') return 'federal';
    if (['state','special','replacement'].indexOf(e.type) >= 0) return 'state';
    if (e.type === 'school') return 'school';
    if (e.type === 'personal') return 'personal';
    if (e.cat === 'islamic') return 'islamic';
    return 'cultural';
  }
  function personalOn(iso) {
    var out = [];
    (personal || []).forEach(function (ev) {
      kmPersonalOccurrences(ev, iso, iso).forEach(function (o) {
        out.push({ title: ev.title, category: 'personal',
                   start: o.start, end: o.end, startTime: ev.startTime || null });
      });
    });
    return out;
  }
  function prayerSnapshot(today) {
    var days = [], updatedAt = null, source = 'none';
    for (var i = 0; i < 14; i++) {
      var iso = kmAddDays(today, i);
      var key = 'prayer_' + S.zone + '_' + iso.slice(0, 7);
      var rec = store.get(key, null);
      if (!rec || !rec.days || !rec.days[iso]) continue;
      var d = rec.days[iso];
      if (!d.fajr || !d.dhuhr || !d.asr || !d.maghrib || !d.isha) continue;
      days.push({ date: iso, imsak: d.imsak || undefined, fajr: d.fajr,
        syuruk: d.syuruk || undefined, dhuha: d.dhuha || undefined,
        dhuhr: d.dhuhr, asr: d.asr, maghrib: d.maghrib, isha: d.isha,
        hijri: d.hijri || undefined });
      if (rec.fetchedAt && (!updatedAt || rec.fetchedAt > updatedAt)) {
        updatedAt = rec.fetchedAt;
        source = rec.source === 'live' ? 'live' : 'cache';
      }
    }
    return { days: days, updatedAt: updatedAt,
             source: days.length ? source : 'none' };
  }

  function buildSnapshot() {
    var now = kmNowMYT();
    var today = now.iso;
    var st = kmState(S.state), zn = kmZone(S.zone);
    var hijri = kmHijri(today);
    var officialToday = kmEventsOn(today, S.state);
    var eventsToday = officialToday.map(function (e) {
      return { title: S.lang === 'en' ? e.titleEn : e.titleMs,
               category: catOf(e), start: e.date, end: e.end };
    }).concat(personalOn(today).map(function (e) {
      return { title: e.title, category: 'personal', start: e.start, end: e.end };
    }));

    /* Month grid: 42 cells, Monday-first, markers per category. */
    var y = +today.slice(0, 4), m = +today.slice(5, 7) - 1;
    var first = y + '-' + String(m + 1).padStart(2, '0') + '-01';
    var lead = (kmDow(first) + 6) % 7;
    var gridStart = kmAddDays(first, -lead);
    var gridEnd = kmAddDays(gridStart, 41);
    var rangeEvents = kmEventsBetween(gridStart, gridEnd, S.state);
    var days = [];
    for (var i = 0; i < 42; i++) {
      var iso = kmAddDays(gridStart, i);
      var markers = [];
      rangeEvents.forEach(function (e) {
        if (e.date <= iso && iso <= e.end) {
          var c = catOf(e);
          if (markers.indexOf(c) < 0) markers.push(c);
        }
      });
      if (personalOn(iso).length && markers.indexOf('personal') < 0) {
        markers.push('personal');
      }
      markers.sort(function (a, b) { return CATS.indexOf(a) - CATS.indexOf(b); });
      days.push({ date: iso, day: +iso.slice(8, 10),
                  inMonth: +iso.slice(5, 7) - 1 === m,
                  isToday: iso === today, markers: markers });
    }

    var upcoming = kmAllOfficial().filter(function (e) {
      return e.states.indexOf(S.state) >= 0 && e.end >= today;
    });
    function daysUntil(e) { return Math.max(0, kmDiffDays(today, e.date)); }
    var holidays = upcoming.filter(function (e) {
      return ['federal','state','special','replacement'].indexOf(e.type) >= 0;
    }).slice(0, 5).map(function (e) {
      return { title: S.lang === 'en' ? e.titleEn : e.titleMs,
        date: e.date, end: e.end, daysUntil: daysUntil(e),
        weekdayMs: DAYS_MS[kmDow(e.date)], weekdayEn: DAYS_EN[kmDow(e.date)],
        scope: e.type === 'federal' ? 'federal' : 'state',
        states: e.states.slice() };
    });
    var school = upcoming.filter(function (e) { return e.type === 'school'; })
      .slice(0, 3).map(function (e) {
        return { title: S.lang === 'en' ? e.titleEn : e.titleMs,
          date: e.date, end: e.end, daysUntil: daysUntil(e), group: st[4] };
      });
    var personalUpcoming = [];
    (personal || []).forEach(function (ev) {
      kmPersonalOccurrences(ev, today, kmAddDays(today, 60)).forEach(function (o) {
        personalUpcoming.push({ title: ev.title, date: o.start,
                                startTime: ev.startTime || null });
      });
    });
    personalUpcoming.sort(function (a, b) { return a.date.localeCompare(b.date); });

    var prayer = prayerSnapshot(today);
    var generatedAt = new Date().toISOString();
    return {
      schemaVersion: 1,
      generatedAt: generatedAt,
      timezone: 'Asia/Kuala_Lumpur',
      language: S.lang === 'en' ? 'en' : 'ms',
      theme: ['light','dark','system'].indexOf(S.theme) >= 0 ? S.theme : 'system',
      location: { stateCode: st[0], stateName: S.lang === 'en' ? st[2] : st[1],
                  zoneCode: zn[0], zoneName: zn[2], schoolGroup: st[4] },
      today: {
        date: today,
        weekdayMs: DAYS_MS[kmDow(today)], weekdayEn: DAYS_EN[kmDow(today)],
        hijri: { day: hijri.d, month: hijri.m,
                 monthNameMs: KM_HIJRI_MONTHS_MS[hijri.m - 1],
                 monthNameEn: KM_HIJRI_MONTHS_EN[hijri.m - 1],
                 year: hijri.y,
                 labelMs: kmHijriLabel(hijri, 'ms'),
                 labelEn: kmHijriLabel(hijri, 'en') },
        isPublicHoliday: officialToday.some(function (e) { return e.type === 'federal'; }),
        isStateHoliday: officialToday.some(function (e) {
          return ['state','special','replacement'].indexOf(e.type) >= 0; }),
        isSchoolBreak: officialToday.some(function (e) { return e.type === 'school'; }),
        events: eventsToday
      },
      prayerDays: prayer.days,
      month: { year: y, month: m + 1, nameMs: MONTHS_MS[m], nameEn: MONTHS_EN[m],
               days: days },
      upcomingHolidays: holidays,
      upcomingSchoolBreaks: school,
      personalUpcoming: personalUpcoming.slice(0, 5),
      status: { lastUpdatedAt: generatedAt, prayerUpdatedAt: prayer.updatedAt,
                prayerSource: prayer.source, prayerZone: S.zone }
    };
  }

  function isNative() {
    return !!(window.Capacitor && window.Capacitor.isNativePlatform &&
              window.Capacitor.isNativePlatform());
  }
  var timer = null;
  function sync(reason) {
    if (!isNative()) return Promise.resolve(false);
    clearTimeout(timer);
    return new Promise(function (resolve) {
      timer = setTimeout(function () {
        try {
          var json = JSON.stringify(buildSnapshot());
          window.Capacitor.Plugins.KalendarWidget.syncData({ json: json })
            .then(function () { resolve(true); })
            .catch(function () { resolve(false); });
        } catch (e) { resolve(false); }
      }, reason === 'immediate' ? 0 : 400);
    });
  }

  /* Any write to settings/events/prayer cache refreshes the widgets.
     This wraps the app's single storage path; keys and values unchanged. */
  var origSet = store.set.bind(store);
  store.set = function (k, v) {
    origSet(k, v);
    if (k === 'settings' || k === 'events' || k.indexOf('prayer_') === 0) {
      sync('store:' + k);
    }
  };

  function openView(url) {
    try {
      var u = new URL(url);
      var view = u.searchParams.get('view') ||
        (u.protocol === 'kalendar:' ? u.hostname || u.pathname.replace(/\//g, '') : '');
      if (['home','calendar','agenda','holidays','school','prayer',
           'ramadan','events'].indexOf(view) >= 0) go(view);
    } catch (e) {}
  }

  if (isNative()) {
    document.addEventListener('visibilitychange', function () {
      if (!document.hidden) sync('resume');
    });
    window.addEventListener('online', function () { sync('online'); });
    var App = window.Capacitor.Plugins && window.Capacitor.Plugins.App;
    if (App) {
      App.addListener('appUrlOpen', function (e) { openView(e.url); });
      if (App.getLaunchUrl) {
        App.getLaunchUrl().then(function (r) { if (r && r.url) openView(r.url); })
          .catch(function () {});
      }
    }
    /* First sync after the app has rendered and prayer cache is warm. */
    setTimeout(function () { sync('immediate'); }, 1200);
  }

  window.KMWidgetBridge = { buildSnapshot: buildSnapshot, sync: sync,
                            isNative: isNative, openView: openView };
})();
