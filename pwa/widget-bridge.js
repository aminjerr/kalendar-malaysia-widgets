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
    var pAll = (typeof store !== 'undefined' ? store.get('planner', {}) : {}) || {};
    var pDay = pAll[today] || { tasks: [], note: '' };
    var pRank = { high: 0, medium: 1, low: 2 };
    var pTasks = (Array.isArray(pDay.tasks) ? pDay.tasks : []).slice().sort(function (a, b) {
      if (!!a.done !== !!b.done) return a.done ? 1 : -1;
      if (a.startHour && b.startHour && a.startHour !== b.startHour) {
        return a.startHour.localeCompare(b.startHour);
      }
      var pa = pRank[a.priority] != null ? pRank[a.priority] : 1;
      var pb = pRank[b.priority] != null ? pRank[b.priority] : 1;
      return pa !== pb ? pa - pb : (a.createdAt || 0) - (b.createdAt || 0);
    });
    var pCompleted = pTasks.filter(function (x) { return !!x.done; }).length;
    var pNote = typeof pDay.note === 'string' ? pDay.note.trim() : '';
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
      planner: {
        date: today,
        total: pTasks.length,
        completed: pCompleted,
        tasks: pTasks.slice(0, 6).map(function (tk) {
          var rawTitle = String(tk.title || '');
          return {
            id: String(tk.id || ''),
            title: tk.startHour ? (tk.startHour + ' · ' + rawTitle) : rawTitle,
            category: ['work','personal','ibadah'].indexOf(tk.category) >= 0 ? tk.category : 'personal',
            priority: ['high','medium','low'].indexOf(tk.priority) >= 0 ? tk.priority : 'medium',
            done: !!tk.done
          };
        }),
        notePreview: pNote ? pNote.slice(0, 120) : undefined
      },
      status: { lastUpdatedAt: generatedAt, prayerUpdatedAt: prayer.updatedAt,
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
    if (k === 'settings' && v && typeof window._kmSyncNativeAppTheme === 'function') {
      window._kmSyncNativeAppTheme(v.theme, v.style);
    }
    if (k === 'settings' || k === 'events' || k === 'planner' || k.indexOf('prayer_') === 0) {
      sync('store:' + k);
    }
  };

  function openView(url) {
    try {
      var view = '';
      try {
        var u = new URL(url);
        view = u.searchParams.get('view') ||
          (u.protocol === 'kalendar:' ? u.hostname || u.pathname.replace(/\//g, '') : '');
      } catch (_) {}
      if (!view && typeof url === 'string') {
        var m = url.match(/^kalendar:\/\/([a-zA-Z0-9_-]+)/i);
        if (m) view = m[1];
      }
      if (['home','calendar','agenda','holidays','school','prayer',
           'ramadan','events','planner','widgets','more','settings'].indexOf(view) >= 0) {
        if (typeof go === 'function') go(view);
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

    document.addEventListener('visibilitychange', function () {
      if (!document.hidden) {
        refreshNativeSettingsCard();
        sync('resume');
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

    var App = window.Capacitor.Plugins && window.Capacitor.Plugins.App;
    if (App) {
      App.addListener('appUrlOpen', function (e) { openView(e.url); });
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

    /* Hydrate cached native location & prayer snapshot (offline resilience), sync app theme, then push fresh snapshot. */
    if (typeof S !== 'undefined') {
      window._kmSyncNativeAppTheme(S.theme, S.style);
    }
    Promise.resolve()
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
        setTimeout(function () { sync('immediate'); }, 900);
      });
  }

  window.KMWidgetBridge = { buildSnapshot: buildSnapshot, sync: sync,
                            isNative: isNative, openView: openView };
})();
