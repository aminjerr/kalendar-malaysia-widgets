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
    var pPayload = buildPlannerPayload(today);
    var stamp = nextSnapshotStamp();
    return {
      schemaVersion: 1,
      snapshotVersion: stamp.version,
      updatedAt: stamp.updatedAt,
      generatedAt: stamp.generatedAt,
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
      planner: pPayload.planner,
      plannerRaw: pPayload.plannerRaw,
      plannerReminders: buildPlannerReminders(today, pPayload.pAll),
      dailyDigest: buildDailyDigest(today),
      status: { lastUpdatedAt: stamp.generatedAt, prayerUpdatedAt: prayer.updatedAt,
                prayerSource: prayer.source, prayerZone: S.zone },
      notify: {
        fajr: !!(S.notify && S.notify.fajr),
        dhuhr: !!(S.notify && S.notify.dhuhr),
        asr: !!(S.notify && S.notify.asr),
        maghrib: !!(S.notify && S.notify.maghrib),
        isha: !!(S.notify && S.notify.isha)
      }
    };
  }

  var lastSnapshotVersion = 0;
  function nextSnapshotStamp() {
    var now = Date.now();
    var stored = 0;
    try { stored = Number(localStorage.getItem('km_snapshot_version')) || 0; } catch (_) {}
    var nativeVer = 0;
    try {
      if (window.AndroidPlannerWidget && typeof window.AndroidPlannerWidget.getSnapshotVersion === 'function') {
        nativeVer = Number(window.AndroidPlannerWidget.getSnapshotVersion()) || 0;
      }
    } catch (_) {}
    var next = Math.max(now, lastSnapshotVersion + 1, stored + 1, nativeVer + 1);
    lastSnapshotVersion = next;
    try { localStorage.setItem('km_snapshot_version', String(next)); } catch (_) {}
    return {
      version: next,
      updatedAt: now,
      generatedAt: new Date(now).toISOString()
    };
  }

  function buildPlannerPayload(today) {
    var pAll = (typeof store !== 'undefined' ? store.get('planner', {}) : {}) || {};
    var pDayRaw = (pAll && pAll[today]) ? pAll[today] : {};
    var normTime = function (val) {
      if (typeof plNormalizeTime === 'function') return plNormalizeTime(val);
      var m = String(val || '').match(/^(\d{2}:\d{2})/);
      return m ? m[1] : '';
    };
    var resolvedTasks;
    if (typeof plTasksForDate === 'function') {
      resolvedTasks = plTasksForDate(today) || [];
    } else {
      resolvedTasks = resolvePlannerTasksFallback(pAll, today, normTime);
    }
    var pRank = { high: 0, medium: 1, low: 2 };
    var pItems = resolvedTasks
      .filter(function (tk) { return (tk.kind || 'task') === 'task'; })
      .map(function (tk) {
        var rawTitle = String(tk.title || '').trim() || (S.lang === 'en' ? 'Untitled' : 'Tanpa tajuk');
        return {
          id: String(tk.id || ''),
          title: rawTitle,
          done: !!tk.done,
          time: normTime(tk.time != null ? tk.time : tk.startHour),
          category: ['work','personal','ibadah'].indexOf(tk.category) >= 0 ? tk.category : 'personal',
          priority: ['high','medium','low'].indexOf(tk.priority) >= 0 ? tk.priority : 'medium',
          originIso: String(tk._originIso || today),
          isRepeatInstance: !!tk._isRepeatInstance,
          repeat: String(tk.repeat || 'none'),
          createdAt: Number(tk.createdAt) || 0
        };
      });
    pItems.sort(function (a, b) {
      if (a.done !== b.done) return a.done ? 1 : -1;
      if (a.time && b.time && a.time !== b.time) return a.time.localeCompare(b.time);
      if (a.time && !b.time) return -1;
      if (!a.time && b.time) return 1;
      var pa = pRank[a.priority] != null ? pRank[a.priority] : 1;
      var pb = pRank[b.priority] != null ? pRank[b.priority] : 1;
      if (pa !== pb) return pa - pb;
      return a.createdAt - b.createdAt;
    });
    var pCompleted = pItems.filter(function (x) { return x.done; }).length;
    var pNote = typeof pDayRaw.note === 'string' ? pDayRaw.note.trim() : '';
    var pRawCompact = {};
    Object.keys(pAll).forEach(function (kIso) {
      if (!/^\d{4}-\d{2}-\d{2}$/.test(kIso)) return;
      var dEntry = pAll[kIso];
      if (!dEntry || typeof dEntry !== 'object') return;
      var hasTasks = Array.isArray(dEntry.tasks) && dEntry.tasks.length > 0;
      var hasRepDone = dEntry.repeatDone && Object.keys(dEntry.repeatDone).length > 0;
      var hasRepSkip = dEntry.repeatSkip && Object.keys(dEntry.repeatSkip).length > 0;
      var hasRepOv = dEntry.repeatOverrides && Object.keys(dEntry.repeatOverrides).length > 0;
      if (hasTasks || hasRepDone || hasRepSkip || hasRepOv || kIso === today) {
        pRawCompact[kIso] = {
          tasks: Array.isArray(dEntry.tasks) ? dEntry.tasks.map(function (tk) {
            var tm = normTime(tk.time != null ? tk.time : tk.startHour);
            return {
              id: String(tk.id || ''),
              title: String(tk.title || ''),
              time: tm,
              startHour: tm,
              done: !!tk.done,
              repeat: String(tk.repeat || 'none'),
              kind: String(tk.kind || 'task'),
              category: ['work','personal','ibadah'].indexOf(tk.category) >= 0 ? tk.category : 'personal',
              priority: ['high','medium','low'].indexOf(tk.priority) >= 0 ? tk.priority : 'medium',
              createdAt: Number(tk.createdAt) || 0
            };
          }) : [],
          repeatDone: dEntry.repeatDone || {},
          repeatSkip: dEntry.repeatSkip || {},
          repeatOverrides: dEntry.repeatOverrides || {}
        };
      }
    });
    return {
      planner: {
        date: today,
        total: pItems.length,
        completed: pCompleted,
        tasks: pItems.map(function (tk) {
          return {
            id: tk.id,
            title: tk.title,
            time: tk.time,
            category: tk.category,
            priority: tk.priority,
            done: tk.done,
            originIso: tk.originIso,
            isRepeatInstance: tk.isRepeatInstance,
            repeat: tk.repeat,
            createdAt: tk.createdAt
          };
        }),
        notePreview: pNote ? pNote.slice(0, 120) : undefined
      },
      plannerRaw: pRawCompact,
      pAll: pAll
    };
  }

  function normReminderTime(val) {
    if (typeof plNormalizeTime === 'function') return plNormalizeTime(val);
    var m = String(val || '').match(/^(\d{2}:\d{2})/);
    return m ? m[1] : '';
  }

  function subtractMinutesHm(isoDate, hm, minutes) {
    var parts = hm.split(':');
    var totalMin = (+parts[0]) * 60 + (+parts[1]) - minutes;
    var dayOffset = 0;
    while (totalMin < 0) {
      totalMin += 1440;
      dayOffset -= 1;
    }
    var outIso = dayOffset === 0 ? isoDate : kmAddDays(isoDate, dayOffset);
    var hh = String(Math.floor(totalMin / 60)).padStart(2, '0');
    var mm = String(totalMin % 60).padStart(2, '0');
    return outIso + 'T' + hh + ':' + mm;
  }

  function buildPlannerReminders(today, pAllArg) {
    var pAll = pAllArg || ((typeof store !== 'undefined' ? store.get('planner', {}) : {}) || {});
    var nowParts = typeof kmNowMYT === 'function' ? kmNowMYT() : null;
    var nowKey = nowParts && nowParts.iso && nowParts.time
      ? (nowParts.iso + 'T' + String(nowParts.time).slice(0, 5))
      : '';
    var reminders = [];
    for (var offset = -1; offset <= 35; offset++) {
      var iso = kmAddDays(today, offset);
      var resolved = (typeof plTasksForDate === 'function')
        ? (plTasksForDate(iso) || [])
        : resolvePlannerTasksFallback(pAll, iso, normReminderTime);
      resolved.forEach(function (tk) {
        if (!tk || !tk.id) return;
        var kind = String(tk.kind || 'task').toLowerCase();
        if (kind !== 'task' && kind !== 'event' && kind !== 'birthday') return; // Never notify for notes
        var time = normReminderTime(tk.time != null ? tk.time : tk.startHour);
        var done = !!tk.done;
        var reminderAt = null;
        if (!done) {
          if (kind === 'task') {
            reminderAt = time ? (iso + 'T' + time) : null; // Untimed task: no notification
          } else if (kind === 'event') {
            if (time) {
              var leadAt = subtractMinutesHm(iso, time, 15);
              var startAt = iso + 'T' + time;
              reminderAt = (nowKey && leadAt <= nowKey && startAt > nowKey) ? startAt : leadAt;
            } else {
              reminderAt = iso + 'T09:00';
            }
          } else if (kind === 'birthday') {
            reminderAt = iso + 'T09:00';
          }
        }
        reminders.push({
          id: String(tk.id),
          kind: kind,
          title: String(tk.title || '').trim() || (kind === 'event' ? 'Acara' : kind === 'birthday' ? 'Hari Jadi' : 'Tugasan'),
          date: iso,
          time: time,
          originIso: String(tk._originIso || iso),
          isRepeatInstance: !!tk._isRepeatInstance,
          repeat: String(tk.repeat || 'none'),
          reminderAt: reminderAt,
          done: done
        });
      });
    }
    return reminders;
  }

  /* Morning summary digest (35+ days ahead) kept strictly separate from widget fields
     so Payday (Hari Gaji) remains excluded from home screen widgets.
     Reuses exact app holiday (kmEventsOn) and salary (kmSalaryDatesBetween) logic. */
  function buildDailyDigest(today) {
    var startIso = kmAddDays(today, -1);
    var endIso = kmAddDays(today, 35);
    var stateCode = (typeof S !== 'undefined' && S && S.state) ? S.state : 'KUL';
    var paydaySet = {};
    if (typeof S !== 'undefined' && S && S.salary && S.salary.enabled && typeof kmSalaryDatesBetween === 'function') {
      try {
        var payDates = kmSalaryDatesBetween(S.salary, startIso, endIso, stateCode) || [];
        payDates.forEach(function (d) { paydaySet[d] = true; });
      } catch (_) {}
    }
    var days = {};
    for (var offset = -1; offset <= 35; offset++) {
      var iso = kmAddDays(today, offset);
      var holidays = [];
      if (typeof kmEventsOn === 'function') {
        var evs = kmEventsOn(iso, stateCode) || [];
        evs.forEach(function (e) {
          if (!e) return;
          if (['federal', 'state', 'special', 'replacement'].indexOf(e.type) < 0) return;
          var isFederal = e.type === 'federal';
          holidays.push({
            title: String(e.titleMs || e.titleEn || '').trim(),
            scope: isFederal ? 'federal' : 'state',
            scopeLabel: isFederal ? 'Cuti Umum' : 'Cuti Negeri'
          });
        });
      }
      var isPayday = !!paydaySet[iso];
      if (holidays.length || isPayday) {
        days[iso] = {
          holidays: holidays,
          isPayday: isPayday
        };
      }
    }
    return {
      updatedAt: Date.now(),
      stateCode: stateCode,
      days: days
    };
  }

  function buildPlannerSnapshot() {
    var today = kmNowMYT().iso;
    var pPayload = buildPlannerPayload(today);
    var stamp = nextSnapshotStamp();
    return {
      schemaVersion: 1,
      snapshotVersion: stamp.version,
      updatedAt: stamp.updatedAt,
      generatedAt: stamp.generatedAt,
      timezone: 'Asia/Kuala_Lumpur',
      language: S.lang === 'en' ? 'en' : 'ms',
      planner: pPayload.planner,
      plannerRaw: pPayload.plannerRaw,
      plannerReminders: buildPlannerReminders(today, pPayload.pAll),
      dailyDigest: buildDailyDigest(today)
    };
  }

  function resolvePlannerTasksFallback(pAll, iso, normTime) {
    var dObj = (pAll && pAll[iso]) || {};
    var direct = Array.isArray(dObj.tasks) ? dObj.tasks : [];
    var repDone = dObj.repeatDone || {};
    var repSkip = dObj.repeatSkip || {};
    var repOv = dObj.repeatOverrides || {};
    var directIds = {};
    var out = [];
    var daysInMonth = function (dIso) {
      return new Date(Date.UTC(+dIso.slice(0, 4), +dIso.slice(5, 7), 0)).getUTCDate();
    };
    var matchesMonthly = function (origIso, targetIso) {
      return +targetIso.slice(8, 10) === Math.min(+origIso.slice(8, 10), daysInMonth(targetIso));
    };
    direct.forEach(function (tk) {
      if (!tk || repSkip[tk.id]) return;
      directIds[tk.id] = true;
      var ov = repOv[tk.id];
      var merged = ov && typeof ov === 'object' ? Object.assign({}, tk, ov, { id: tk.id, repeat: tk.repeat }) : tk;
      var rep = merged.repeat || 'none';
      var isRep = rep === 'daily' || rep === 'weekly' || rep === 'monthly' || rep === 'yearly';
      out.push(Object.assign({}, merged, {
        time: normTime(merged.time != null ? merged.time : merged.startHour),
        done: isRep ? !!repDone[tk.id] : !!merged.done,
        _originIso: iso,
        _isRepeatInstance: false
      }));
    });
    var targetDow = kmDow(iso);
    var targetMD = iso.slice(5);
    Object.keys(pAll || {}).forEach(function (origIso) {
      if (origIso >= iso || !/^\d{4}-\d{2}-\d{2}$/.test(origIso)) return;
      var oDay = pAll[origIso];
      if (!oDay || !Array.isArray(oDay.tasks)) return;
      oDay.tasks.forEach(function (tk) {
        if (!tk || directIds[tk.id] || repSkip[tk.id]) return;
        var rep = tk.repeat || 'none';
        var hit = rep === 'daily'
          || (rep === 'weekly' && kmDow(origIso) === targetDow)
          || (rep === 'monthly' && matchesMonthly(origIso, iso))
          || (rep === 'yearly' && origIso.slice(5) === targetMD);
        if (!hit) return;
        var ov = repOv[tk.id];
        var merged = ov && typeof ov === 'object' ? Object.assign({}, tk, ov, { id: tk.id, repeat: tk.repeat }) : tk;
        out.push(Object.assign({}, merged, {
          time: normTime(merged.time != null ? merged.time : merged.startHour),
          done: !!repDone[tk.id],
          _originIso: origIso,
          _isRepeatInstance: true
        }));
      });
    });
    return out;
  }

  function isNative() {
    return !!(window.Capacitor && window.Capacitor.isNativePlatform &&
              window.Capacitor.isNativePlatform());
  }
  var timer = null;
  var applyingWidgetToggles = false;
  function pushPlannerSnapshotNow() {
    if (!isNative()) return Promise.resolve(false);
    try {
      var json = JSON.stringify(buildPlannerSnapshot());
      // Fast-path: synchronous native commit() + AppWidgetManager.updateAppWidget()
      // completes inside the same JS event handler before Home can freeze the app.
      if (window.AndroidPlannerWidget && typeof window.AndroidPlannerWidget.syncPlanner === 'function') {
        var ok = !!window.AndroidPlannerWidget.syncPlanner(json);
        return Promise.resolve(ok);
      }
      var plugin = window.Capacitor && window.Capacitor.Plugins && window.Capacitor.Plugins.KalendarWidget;
      if (plugin && typeof plugin.syncPlannerSnapshot === 'function') {
        return plugin.syncPlannerSnapshot({ json: json })
          .then(function () { return true; })
          .catch(function () { return false; });
      }
      if (plugin && typeof plugin.syncData === 'function') {
        return plugin.syncData({ json: json, plannerOnly: true })
          .then(function () { return true; })
          .catch(function () { return false; });
      }
      return Promise.resolve(false);
    } catch (e) { return Promise.resolve(false); }
  }
  function pushSnapshotNow() {
    try {
      var plugin = window.Capacitor && window.Capacitor.Plugins && window.Capacitor.Plugins.KalendarWidget;
      if (!plugin || typeof plugin.syncData !== 'function') return Promise.resolve(false);
      var json = JSON.stringify(buildSnapshot());
      return plugin.syncData({ json: json })
        .then(function () { return true; })
        .catch(function () { return false; });
    } catch (e) { return Promise.resolve(false); }
  }
  function sync(reason) {
    if (!isNative()) return Promise.resolve(false);
    if (reason === 'store:planner' || reason === 'widget_toggle') {
      return pushPlannerSnapshotNow();
    }
    clearTimeout(timer);
    if (reason === 'immediate' || reason === 'resume' || reason === 'midnight') {
      return pushSnapshotNow();
    }
    return new Promise(function (resolve) {
      timer = setTimeout(function () {
        pushSnapshotNow().then(resolve);
      }, 250);
    });
  }

  function applyPendingWidgetToggles() {
    if (!isNative()) return Promise.resolve(false);
    var plugin = window.Capacitor && window.Capacitor.Plugins && window.Capacitor.Plugins.KalendarWidget;
    if (!plugin || typeof plugin.consumePlannerToggles !== 'function') return Promise.resolve(false);
    return plugin.consumePlannerToggles().then(function (res) {
      var list = res && Array.isArray(res.toggles) ? res.toggles : [];
      if (!list.length) return false;
      applyingWidgetToggles = true;
      try {
        list.forEach(function (tg) {
          if (!tg || !tg.id || !tg.iso) return;
          if (typeof plToggleTask === 'function') {
            plToggleTask(tg.iso, tg.id, tg.originIso || tg.iso, !!tg.isRepeatInstance, !!tg.nextDone);
          } else {
            var pAll = store.get('planner', {}) || {};
            var curDay = pAll[tg.iso] || { tasks: [], note: '', noteUpdatedAt: '', prayers: {}, repeatDone: {}, repeatSkip: {}, repeatOverrides: {} };
            var srcDay = pAll[tg.originIso || tg.iso] || curDay;
            var srcTask = (srcDay.tasks || []).find(function (x) { return x && x.id === tg.id; });
            var repKind = srcTask ? srcTask.repeat : 'none';
            var isRep = !!tg.isRepeatInstance || repKind === 'daily' || repKind === 'weekly' || repKind === 'monthly' || repKind === 'yearly';
            if (isRep) {
              curDay.repeatDone = Object.assign({}, curDay.repeatDone || {});
              curDay.repeatDone[tg.id] = !!tg.nextDone;
            } else {
              curDay.tasks = (curDay.tasks || []).map(function (x) {
                return x && x.id === tg.id ? Object.assign({}, x, { done: !!tg.nextDone }) : x;
              });
            }
            pAll[tg.iso] = curDay;
            if (typeof plannerData !== 'undefined') plannerData = pAll;
            store.set('planner', pAll);
          }
        });
      } finally {
        applyingWidgetToggles = false;
      }
      if (typeof renderPlanner === 'function' && typeof view !== 'undefined' && view === 'planner') {
        renderPlanner();
      } else if (typeof renderCalendar === 'function' && typeof view !== 'undefined' && view === 'calendar') {
        renderCalendar();
      }
      return true;
    }).catch(function () { return false; });
  }

  /* Any write to settings/events/prayer/planner cache refreshes the widgets.
     This wraps the app's single storage path; keys and values unchanged. */
  var origSet = store.set.bind(store);
  store.set = function (k, v) {
    origSet(k, v);
    if (k === 'settings' && v && typeof window._kmSyncNativeAppTheme === 'function') {
      window._kmSyncNativeAppTheme(v.theme, v.style);
    }
    if (k === 'planner') {
      // Event-driven: immediately push updated Planner snapshot synchronously in the same handler.
      if (!applyingWidgetToggles) pushPlannerSnapshotNow();
      return;
    }
    if (k === 'settings' || k === 'events' || k.indexOf('prayer_') === 0) {
      sync('store:' + k);
    }
  };

  function applyPlannerLaunchState(tabParam, dateParam) {
    if (typeof plannerTab !== 'undefined') plannerTab = tabParam || 'checklist';
    if (typeof plannerDate !== 'undefined' && typeof todayMYT === 'function') {
      plannerDate = (!dateParam || dateParam === 'today') ? todayMYT() : dateParam;
    }
    if (typeof plannerSheetOpen !== 'undefined') plannerSheetOpen = false;
    if (typeof plannerEditId !== 'undefined') plannerEditId = null;
    if (typeof plannerEditOrigin !== 'undefined') plannerEditOrigin = null;
    if (typeof plannerEditDraft !== 'undefined') plannerEditDraft = null;
    if (typeof plannerScopePrompt !== 'undefined') plannerScopePrompt = null;
    if (typeof plannerResetScroll !== 'undefined') plannerResetScroll = true;
  }

  function applyCalendarLaunchDate(dateParam) {
    var target = (!dateParam || dateParam === 'today')
      ? (typeof todayMYT === 'function' ? todayMYT() : '')
      : String(dateParam);
    if (!/^\d{4}-\d{2}-\d{2}$/.test(target)) return;
    if (typeof selectedDate !== 'undefined') selectedDate = target;
    if (typeof calCursor !== 'undefined') {
      calCursor = { y: +target.slice(0, 4), m: +target.slice(5, 7) - 1 };
    }
  }

  var pendingLaunchTarget = null;
  function openView(url) {
    try {
      var viewName = '';
      var tabParam = '';
      var dateParam = '';
      try {
        var u = new URL(url);
        viewName = u.searchParams.get('view') ||
          (u.protocol === 'kalendar:' ? u.hostname || u.pathname.replace(/\//g, '') : '');
        tabParam = u.searchParams.get('tab') || '';
        dateParam = u.searchParams.get('date') || '';
      } catch (_) {}
      if (!viewName && typeof url === 'string') {
        var m = url.match(/^kalendar:\/\/([a-zA-Z0-9_-]+)/i);
        if (m) viewName = m[1];
      }
      if (['home','calendar','agenda','holidays','school','prayer',
           'ramadan','events','planner','widgets','more','settings'].indexOf(viewName) >= 0) {
        if (viewName === 'planner') {
          applyPlannerLaunchState(tabParam || 'checklist', dateParam || 'today');
          pendingLaunchTarget = { view: 'planner', tab: tabParam || 'checklist', date: dateParam || 'today', at: Date.now() };
        } else if (viewName === 'calendar' && dateParam) {
          applyCalendarLaunchDate(dateParam);
          pendingLaunchTarget = { view: 'calendar', date: dateParam, at: Date.now() };
        } else {
          pendingLaunchTarget = { view: viewName, at: Date.now() };
        }
        if (typeof go === 'function') go(viewName);
      }
    } catch (e) {}
  }

  function hydratePrayerCacheFromSnapshot(rawJson) {
    if (!rawJson) return false;
    try {
      var snap = JSON.parse(rawJson);
      var days = snap && Array.isArray(snap.prayerDays) ? snap.prayerDays : [];
      var zone = (snap && snap.location && snap.location.zoneCode) || (S && S.zone);
      if (!days.length || !zone) return false;
      var updatedAt = (snap.status && snap.status.prayerUpdatedAt) || snap.generatedAt || new Date().toISOString();
      var byMonth = {};
      days.forEach(function (d) {
        if (!d || !d.date || !d.fajr || !d.dhuhr || !d.asr || !d.maghrib || !d.isha) return;
        var ym = d.date.slice(0, 7);
        if (!byMonth[ym]) byMonth[ym] = {};
        byMonth[ym][d.date] = {
          date: d.date,
          imsak: d.imsak || null,
          fajr: d.fajr,
          syuruk: d.syuruk || null,
          dhuha: d.dhuha || null,
          dhuhr: d.dhuhr,
          asr: d.asr,
          maghrib: d.maghrib,
          isha: d.isha,
          hijri: d.hijri || null
        };
      });
      var imported = false;
      Object.keys(byMonth).forEach(function (ym) {
        var key = 'prayer_' + zone + '_' + ym;
        var existing = store.get(key, null);
        var existingCount = existing && existing.days ? Object.keys(existing.days).length : 0;
        var newDays = byMonth[ym];
        var newCount = Object.keys(newDays).length;
        if (!existing || existing.source !== 'live' || newCount > existingCount) {
          var mergedDays = Object.assign({}, (existing && existing.days) || {}, newDays);
          store.set(key, {
            zone: zone,
            days: mergedDays,
            fetchedAt: updatedAt,
            source: (snap.status && snap.status.prayerSource) || 'cache',
            error: null
          });
          imported = true;
        }
      });
      return imported;
    } catch (e) {
      return false;
    }
  }

  function refreshNativeSettingsCard() {
    var sec = document.getElementById('nativeAndroidSection');
    if (sec) sec.hidden = false;
    var plugin = window.Capacitor && window.Capacitor.Plugins && window.Capacitor.Plugins.KalendarWidget;
    if (!plugin || typeof plugin.getNativeSettings !== 'function') return Promise.resolve();
    return plugin.getNativeSettings().then(function (ns) {
      if (!ns) return;
      var glassSub = document.getElementById('nativeGlassSub');
      if (glassSub) {
        var modeLabel = ns.glassMode === 'cerah' ? 'Mod Cerah'
          : ns.glassMode === 'gelap' ? 'Mod Gelap'
          : ns.glassMode === 'tersuai' ? 'Mod Tersuai' : 'Mod Auto (ikut telefon)';
        glassSub.textContent = modeLabel + ' · Warna, kelegapan & pratonton langsung widget';
      }
      var azanSub = document.getElementById('nativeAzanSub');
      if (azanSub) {
        if (!ns.azanEnabled) {
          azanSub.textContent = 'Azan dimatikan · Tekan untuk aktifkan & semak kebenaran';
        } else if (ns.missingPermissionsCount > 0) {
          azanSub.textContent = 'Azan aktif · ' + ns.missingPermissionsCount + ' kebenaran perlu perhatian';
        } else if (ns.azanNextLabel) {
          azanSub.textContent = 'Azan aktif · ' + ns.azanNextLabel;
        } else {
          azanSub.textContent = 'Azan aktif · Kebenaran asas sedia';
        }
      }
      var audioSub = document.getElementById('nativeAudioSub');
      if (audioSub && ns.audioSummary) {
        audioSub.textContent = ns.audioSummary;
      }
      var changedLoc = false;
      if (typeof S !== 'undefined' && ns.stateCode && ns.zoneCode) {
        if (ns.hasExplicitLocation === false) {
          if (S.zone && (S.zone !== 'WLY01' || (S.state && S.state !== 'KUL'))) {
            if (typeof plugin.setLocation === 'function') {
              plugin.setLocation({ stateCode: S.state, zoneCode: S.zone }).catch(function () {});
            }
          }
        } else if (S.state !== ns.stateCode || S.zone !== ns.zoneCode) {
          S.state = ns.stateCode;
          S.zone = ns.zoneCode;
          if (typeof saveSettings === 'function') saveSettings();
          changedLoc = true;
        }
      }
      if (changedLoc) {
        if (typeof buildSettings === 'function') buildSettings();
        if (typeof renderNav === 'function') renderNav();
        if (typeof go === 'function' && typeof view !== 'undefined') go(view, { keepDrawer: true, fromBack: true });
      }
    }).catch(function () {});
  }

  window._kmRefreshNativeSettingsCard = refreshNativeSettingsCard;

  if (isNative()) {
    var plugin = window.Capacitor.Plugins && window.Capacitor.Plugins.KalendarWidget;

    /* Expose native location & theme writers so WebView choices immediately sync to SharedPreferences. */
    window._kmSyncNativeAppTheme = function (themeMode, uiStyle) {
      var normTheme = ['light', 'dark', 'system'].indexOf(themeMode) >= 0 ? themeMode : 'system';
      var normStyle = uiStyle === 'classic' ? 'classic' : 'ios';
      try {
        if (window.AndroidTheme && typeof window.AndroidTheme.syncTheme === 'function') {
          window.AndroidTheme.syncTheme(normTheme, normStyle);
        }
      } catch (e) {}
      if (plugin && typeof plugin.setAppTheme === 'function') {
        plugin.setAppTheme({ theme: normTheme, style: normStyle }).catch(function () {});
      }
    };

    window._kmSyncNativeLocation = function (stateCode, zoneCode) {
      if (plugin && typeof plugin.setLocation === 'function') {
        plugin.setLocation({ stateCode: stateCode, zoneCode: zoneCode }).catch(function () {});
      }
    };

    window._kmOpenAppLocationSettings = function (kind) {
      if (!plugin) return;
      if (kind === 'app' && typeof plugin.openAppSettings === 'function') {
        plugin.openAppSettings().catch(function () {});
      } else if (kind === 'location' && typeof plugin.openLocationSettings === 'function') {
        plugin.openLocationSettings().catch(function () {});
      }
    };

    function withGpsTimeout(promise, ms, errCode) {
      return new Promise(function (resolve, reject) {
        var settled = false;
        var tid = setTimeout(function () {
          if (!settled) { settled = true; reject(new Error(errCode || 'TIMEOUT')); }
        }, ms);
        Promise.resolve(promise).then(function (val) {
          if (!settled) { settled = true; clearTimeout(tid); resolve(val); }
        }).catch(function (err) {
          if (!settled) { settled = true; clearTimeout(tid); reject(err); }
        });
      });
    }

    window._kmDetectNativeGps = async function () {
      var Geo = window.Capacitor && window.Capacitor.Plugins && window.Capacitor.Plugins.Geolocation;
      if (!Geo || typeof Geo.checkPermissions !== 'function' || typeof Geo.getCurrentPosition !== 'function') {
        return { ok: false, code: 'unavailable' };
      }

      var readDiag = async function () {
        if (plugin && typeof plugin.getLocationDiagnostics === 'function') {
          try { return await plugin.getLocationDiagnostics(); } catch (_) {}
        }
        return null;
      };

      var diag = await readDiag();
      if (diag && diag.permanentlyDenied) {
        return { ok: false, code: 'permission_permanently_denied' };
      }
      if (diag && !diag.locationServicesEnabled) {
        return { ok: false, code: 'location_services_disabled' };
      }

      var fineGranted = diag ? !!diag.fineGranted : false;
      var coarseGranted = diag ? !!diag.coarseGranted : false;

      if (!diag || (!fineGranted && !coarseGranted)) {
        try {
          var chk = await Geo.checkPermissions();
          fineGranted = !!(chk && chk.location === 'granted');
          coarseGranted = !!(chk && chk.coarseLocation === 'granted');
          if (!fineGranted && !coarseGranted) {
            if (plugin && typeof plugin.markLocationPermissionAsked === 'function') {
              try { await plugin.markLocationPermissionAsked(); } catch (_) {}
            }
            var req = await Geo.requestPermissions({ permissions: ['location', 'coarseLocation'] });
            fineGranted = !!(req && req.location === 'granted');
            coarseGranted = !!(req && req.coarseLocation === 'granted');
          }
        } catch (err) {
          var msg = String((err && err.message) || err || '').toLowerCase();
          if (msg.indexOf('not enabled') >= 0 || msg.indexOf('disabled') >= 0) {
            return { ok: false, code: 'location_services_disabled' };
          }
        }
        diag = await readDiag();
        if (diag) {
          fineGranted = !!diag.fineGranted;
          coarseGranted = !!diag.coarseGranted;
          if (!fineGranted && !coarseGranted) {
            return { ok: false, code: diag.permanentlyDenied ? 'permission_permanently_denied' : 'permission_denied' };
          }
        } else if (!fineGranted && !coarseGranted) {
          return { ok: false, code: 'permission_denied' };
        }
      }

      if (diag && !diag.locationServicesEnabled) {
        return { ok: false, code: 'location_services_disabled' };
      }

      var extractCoords = function (res, precision, source) {
        var c = res && res.coords ? res.coords : res;
        if (c && typeof c.latitude === 'number' && typeof c.longitude === 'number' &&
            !(c.latitude === 0 && c.longitude === 0)) {
          return {
            ok: true,
            latitude: c.latitude,
            longitude: c.longitude,
            precision: precision,
            source: source
          };
        }
        return null;
      };

      var lastErrMsg = '';
      if (fineGranted) {
        try {
          var finePos = await withGpsTimeout(
            Geo.getCurrentPosition({ enableHighAccuracy: true, timeout: 9000, maximumAge: 60000 }),
            9500, 'TIMEOUT'
          );
          var outFine = extractCoords(finePos, 'fine', 'capacitor_fine');
          if (outFine) return outFine;
        } catch (eFine) {
          lastErrMsg = String((eFine && eFine.message) || eFine || '');
        }
      }

      if (coarseGranted || fineGranted) {
        try {
          var coarsePos = await withGpsTimeout(
            Geo.getCurrentPosition({ enableHighAccuracy: false, timeout: 8000, maximumAge: 300000 }),
            8500, 'TIMEOUT'
          );
          var outCoarse = extractCoords(coarsePos, fineGranted ? 'fine' : 'coarse', 'capacitor_coarse');
          if (outCoarse) return outCoarse;
        } catch (eCoarse) {
          lastErrMsg = String((eCoarse && eCoarse.message) || eCoarse || '');
        }
      }

      if (plugin && typeof plugin.getNativeLocationFallback === 'function') {
        try {
          var natPos = await withGpsTimeout(
            plugin.getNativeLocationFallback({ preferCoarse: !fineGranted, timeoutMs: 8000 }),
            9000, 'TIMEOUT'
          );
          var outNat = extractCoords(natPos, fineGranted ? 'fine' : 'coarse', (natPos && natPos.source) || 'native_fallback');
          if (outNat) return outNat;
        } catch (eNat) {
          lastErrMsg = String((eNat && eNat.message) || eNat || '');
        }
      }

      var diagAfter = await readDiag();
      var lower = lastErrMsg.toLowerCase();
      if ((diagAfter && !diagAfter.locationServicesEnabled) ||
          lower.indexOf('disabled') >= 0 || lower.indexOf('not enabled') >= 0) {
        return { ok: false, code: 'location_services_disabled' };
      }
      if (diagAfter && !diagAfter.fineGranted && !diagAfter.coarseGranted) {
        return { ok: false, code: diagAfter.permanentlyDenied ? 'permission_permanently_denied' : 'permission_denied' };
      }
      if (lower.indexOf('timeout') >= 0 || lower.indexOf('unavailable') >= 0) {
        return { ok: false, code: 'timeout' };
      }
      return { ok: false, code: 'timeout' };
    };

    /* Native Android prayer notification bridge (replaces web Notification API
       so reminders fire via AlarmManager even when the app is closed). */
    if (plugin && plugin.requestNotificationPermission && plugin.getNotificationStatus) {
      window.ensureNotifyPermission = function () {
        return plugin.requestNotificationPermission()
          .then(function (r) {
            if (!r || !r.granted) {
              if (typeof toast === 'function' && typeof t === 'function') toast(t('notifyDenied'));
            }
            if (typeof window.updateNotifyStatus === 'function') window.updateNotifyStatus();
            return !!(r && r.granted);
          })
          .catch(function () { return false; });
      };

      window.updateNotifyStatus = function () {
        var el = document.getElementById('notifyStatus');
        if (!el) return;
        plugin.getNotificationStatus().then(function (st) {
          var en = S && S.lang === 'en';
          if (st && st.granted) {
            el.className = 'notify-status ok';
            if (st.exactAlarm === false) {
              el.textContent = en
                ? 'Status: native reminders enabled (approximate timing unless exact alarms are allowed in Android settings).'
                : 'Status: peringatan natif aktif (masa anggaran kecuali penggera tepat dibenarkan dalam tetapan Android).';
            } else {
              el.textContent = en
                ? 'Status: native prayer reminders enabled (works even when the app is closed).'
                : 'Status: peringatan waktu solat natif aktif (berfungsi walaupun aplikasi ditutup).';
            }
          } else {
            el.className = 'notify-status warn';
            el.textContent = en
              ? 'Status: notification permission not granted. Enable a prayer reminder below to allow native notifications.'
              : 'Status: kebenaran notifikasi belum diberikan. Hidupkan mana-mana peringatan di bawah untuk membenarkan notifikasi natif.';
          }
        }).catch(function () {});
      };

      /* Suppress duplicate web Notification popups when native AlarmManager handles prayer reminders. */
      window.notify = function () {};
    }

    function syncForeground() {
      return applyPendingWidgetToggles().then(function () {
        return sync('immediate');
      });
    }

    var lastBridgeDate = typeof todayMYT === 'function' ? todayMYT() : '';
    setInterval(function () {
      if (typeof todayMYT !== 'function') return;
      var curIso = todayMYT();
      if (curIso !== lastBridgeDate) {
        lastBridgeDate = curIso;
        syncForeground();
      }
    }, 15000);

    document.addEventListener('visibilitychange', function () {
      if (!document.hidden) {
        refreshNativeSettingsCard();
        syncForeground();
      }
    });
    window.addEventListener('online', function () { sync('online'); });

    /* Restrict external navigation inside WebView to system browser. */
    document.addEventListener('click', function (ev) {
      var a = ev.target && ev.target.closest ? ev.target.closest('a[href]') : null;
      if (!a) return;
      var href = a.getAttribute('href') || '';
      if (/^(https?:|mailto:|tel:)/i.test(href) && plugin && plugin.openExternalUrl) {
        ev.preventDefault();
        plugin.openExternalUrl({ url: href }).catch(function () {});
      }
    }, true);

    if (plugin && typeof plugin.addListener === 'function') {
      try {
        plugin.addListener('plannerWidgetChanged', function () {
          syncForeground();
        });
      } catch (_) {}
    }

    var App = window.Capacitor.Plugins && window.Capacitor.Plugins.App;
    if (App) {
      App.addListener('appUrlOpen', function (e) { openView(e.url); });
      App.addListener('appStateChange', function (st) {
        if (st && st.isActive) {
          refreshNativeSettingsCard();
          syncForeground();
        }
      });
      App.addListener('backButton', function () {
        var gpsOv = document.getElementById('gpsConfirmOverlay');
        if (gpsOv && !gpsOv.hidden && typeof closeGpsConfirm === 'function') {
          closeGpsConfirm(); return;
        }
        var eventOv = document.getElementById('eventOverlay');
        if (eventOv && !eventOv.hidden && typeof closeEventForm === 'function') {
          closeEventForm(); return;
        }
        var donateOv = document.getElementById('donateOverlay');
        if (donateOv && !donateOv.hidden && typeof closeDonate === 'function') {
          closeDonate(); return;
        }
        var searchOv = document.getElementById('searchOverlay');
        if (searchOv && !searchOv.hidden) {
          searchOv.hidden = true; return;
        }
        var dayOv = document.getElementById('dayOverlay');
        if (dayOv && !dayOv.hidden && typeof closeDayPopup === 'function') {
          closeDayPopup(); return;
        }
        var drawer = document.querySelector('.drawer.open, .modal.open, dialog[open]');
        if (drawer) {
          if (typeof closeDrawers === 'function') { closeDrawers(); return; }
          var closeBtn = drawer.querySelector('[data-close], .close-btn, .drawer-close');
          if (closeBtn) { closeBtn.click(); return; }
        }
        var stack = window._kmViewStack;
        if (Array.isArray(stack) && stack.length > 1 && typeof go === 'function') {
          stack.pop();
          var prev = stack[stack.length - 1] || 'calendar';
          go(prev, { fromBack: true });
          return;
        }
        var curView = (document.body && document.body.dataset && document.body.dataset.view) || (typeof view !== 'undefined' ? view : '');
        if (typeof go === 'function' && curView && curView !== 'calendar') {
          window._kmViewStack = ['calendar'];
          go('calendar', { fromBack: true });
          return;
        }
        if (App.exitApp) App.exitApp();
      });
      if (App.getLaunchUrl) {
        App.getLaunchUrl().then(function (r) { if (r && r.url) openView(r.url); })
          .catch(function () {});
      }
    }
    /* Mark native APK as installed so PWA install banners and "Cara Pasang" never appear. */
    window.isInstalledApp = function () { return true; };
    function applyNativeAppInfo() {
      var banner = document.getElementById('installBanner');
      if (banner) banner.hidden = true;
      var btn1 = document.getElementById('btnInstall');
      if (btn1) btn1.hidden = true;
      var btn2 = document.getElementById('btnInstall2');
      if (btn2) btn2.hidden = true;
      var androidBtn = document.getElementById('btnAndroidApp');
      if (androidBtn) androidBtn.hidden = true;
      var manual = document.getElementById('installManual');
      if (manual) manual.hidden = true;
      var natSec = document.getElementById('nativeAndroidSection');
      if (natSec) natSec.hidden = false;

      var appStatus = document.getElementById('appStatus');
      if (!appStatus) return;
      var en = S && S.lang === 'en';
      var fallbackVer = (typeof KM_META !== 'undefined' && KM_META.version) ? KM_META.version : '1.3.1';
      var setLabel = function (ver, code) {
        var buildText = code ? ' (Build ' + code + ')' : '';
        appStatus.textContent = en
          ? 'Standalone Android app. KALENDAR MALAYSIA v' + ver + buildText + '.'
          : 'Aplikasi Android standalone. KALENDAR MALAYSIA v' + ver + buildText + '.';
      };
      if (plugin && plugin.getAppInfo) {
        plugin.getAppInfo()
          .then(function (info) { setLabel(info.versionName || fallbackVer, info.versionCode); })
          .catch(function () { setLabel(fallbackVer, null); });
      } else {
        setLabel(fallbackVer, null);
      }
    }
    var origUpdateInstallUI = window.updateInstallUI;
    window.updateInstallUI = function () {
      if (typeof origUpdateInstallUI === 'function') origUpdateInstallUI();
      applyNativeAppInfo();
    };
    applyNativeAppInfo();

    /* Hydrate cached native location & prayer snapshot (offline resilience), sync app theme, consume any widget ticks, then push fresh snapshot. */
    if (typeof S !== 'undefined') {
      window._kmSyncNativeAppTheme(S.theme, S.style);
    }
    document.addEventListener('DOMContentLoaded', function () {
      setTimeout(function () {
        if (pendingLaunchTarget && (Date.now() - pendingLaunchTarget.at) < 4000 && typeof go === 'function') {
          var tgt = pendingLaunchTarget;
          pendingLaunchTarget = null;
          if (tgt.view === 'planner') applyPlannerLaunchState(tgt.tab, tgt.date);
          else if (tgt.view === 'calendar' && tgt.date) applyCalendarLaunchDate(tgt.date);
          go(tgt.view);
        }
        applyPendingWidgetToggles().then(function () { sync('immediate'); });
      }, 0);
    });
    Promise.resolve()
      .then(function () { return applyPendingWidgetToggles(); })
      .then(function () { return refreshNativeSettingsCard(); })
      .then(function () {
        if (plugin && typeof plugin.getData === 'function') {
          return plugin.getData().then(function (res) {
            if (res && res.json && hydratePrayerCacheFromSnapshot(res.json)) {
              if (typeof go === 'function' && typeof view !== 'undefined' &&
                  ['prayer', 'ramadan', 'home', 'widgets'].indexOf(view) >= 0) {
                go(view, { keepDrawer: true, fromBack: true });
              }
            }
          }).catch(function () {});
        }
      })
      .finally(function () {
        sync('immediate');
      });
  }

  window.KMWidgetBridge = { buildSnapshot: buildSnapshot,
                            buildPlannerSnapshot: buildPlannerSnapshot,
                            buildPlannerReminders: buildPlannerReminders,
                            buildDailyDigest: buildDailyDigest,
                            syncPlannerNow: pushPlannerSnapshotNow,
                            sync: sync,
                            isNative: isNative, openView: openView };
})();
