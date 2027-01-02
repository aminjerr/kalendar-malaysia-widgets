package my.kalendarmalaysia.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.azan.AzanOnboardingActivity
import my.kalendarmalaysia.app.azan.AzanPlaybackService
import my.kalendarmalaysia.app.azan.AzanSettingsStore
import my.kalendarmalaysia.app.planner.PlannerNotificationScheduler
import my.kalendarmalaysia.app.planner.PlannerNotificationStore
import my.kalendarmalaysia.app.widget.AppThemeStore
import my.kalendarmalaysia.app.widget.DailyWidgetReceiver
import my.kalendarmalaysia.app.widget.HolidayWidgetReceiver
import my.kalendarmalaysia.app.widget.MonthWidgetReceiver
import my.kalendarmalaysia.app.widget.NativeSettingsTheme
import my.kalendarmalaysia.app.widget.PlannerWidgetReceiver
import my.kalendarmalaysia.app.widget.PrayerNotificationScheduler
import my.kalendarmalaysia.app.widget.PrayerWidgetReceiver
import my.kalendarmalaysia.app.widget.ResolvedWidgetTheme
import my.kalendarmalaysia.app.widget.ThemeSettingsResolver
import my.kalendarmalaysia.app.widget.WidgetAppearanceStore
import my.kalendarmalaysia.app.widget.WidgetLocationStore
import my.kalendarmalaysia.app.widget.WidgetRefreshManager
import my.kalendarmalaysia.app.widget.WidgetThemeDrawables
import my.kalendarmalaysia.app.widget.WidgetThemeResolver

/**
 * Companion APK native settings screen.
 * Handles deep link: kalendarwidget://settings
 *
 * Theme contract:
 *  - Page surface/text/bars follow the main app theme & UI style (AppThemeStore).
 *  - Accent highlights (slider, switches, active states, primary buttons, snackbar)
 *    follow the selected widget accent (WidgetAppearanceStore) with contrast safety.
 *  - Widget Glass Mode (Auto/Cerah/Gelap) & Sample Wallpaper (Gelap/Cerah) ONLY
 *    govern the live preview card and home screen widgets, never the settings page theme.
 */
class WidgetSettingsActivity : Activity() {
    private val modeButtons = mutableMapOf<String, Button>()
    private val bgPresetViews = mutableMapOf<String, View>()
    private val accentPresetViews = mutableMapOf<String, View>()
    private val themedSwitches = mutableListOf<Switch>()
    private val accentFillButtons = mutableListOf<Button>()
    private val accentHintViews = mutableListOf<TextView>()

    private lateinit var customBgChip: LinearLayout
    private lateinit var customBgSwatch: View
    private lateinit var customStatusText: TextView
    private lateinit var brandHeaderText: TextView
    private lateinit var webVersionLinkText: TextView

    // Live preview views (share exact WidgetThemeResolver with real Glance widgets)
    private lateinit var previewStage: FrameLayout
    private lateinit var previewCard: LinearLayout
    private lateinit var previewZoneText: TextView
    private lateinit var previewLabelText: TextView
    private lateinit var previewPrayerName: TextView
    private lateinit var previewPrayerTime: TextView
    private lateinit var previewCountdown: TextView
    private lateinit var previewPillRow: LinearLayout
    private lateinit var previewBgDarkBtn: Button
    private lateinit var previewBgLightBtn: Button
    private var previewOnLightWallpaper = false

    private lateinit var alphaSeek: SeekBar
    private lateinit var alphaValueText: TextView

    private lateinit var stateSpinner: Spinner
    private lateinit var zoneSpinner: Spinner
    private var suppressSpinnerEvents = false

    private lateinit var mainScroll: ScrollView
    private var snackbarBox: LinearLayout? = null
    private var snackbarDot: View? = null
    private var snackbarText: TextView? = null
    private var snackbarHideTask: Runnable? = null

    private val debounceHandler = Handler(Looper.getMainLooper())
    private var pendingWidgetUpdate: Runnable? = null

    private lateinit var uiTheme: NativeSettingsTheme
    private var lastAppliedThemeSignature: String = ""

    private var azanBannerView: LinearLayout? = null
    private var azanBannerSetupBtn: Button? = null
    private var azanCardHost: LinearLayout? = null
    private var azanNextLabelView: TextView? = null
    private var plannerNotifCardHost: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiTheme = ThemeSettingsResolver.resolve(this)
        buildUi(preserveScrollY = 0)
    }

    override fun onResume() {
        super.onResume()
        val nextTheme = ThemeSettingsResolver.resolve(this)
        val nextSig = themeSignature(nextTheme)
        if (nextSig != lastAppliedThemeSignature) {
            val savedY = if (::mainScroll.isInitialized) mainScroll.scrollY else 0
            uiTheme = nextTheme
            buildUi(preserveScrollY = savedY)
        }
        // Refresh permission statuses, warnings & next scheduled prayer upon returning from system settings
        if (azanCardHost != null) {
            CoroutineScope(Dispatchers.IO).launch {
                PrayerNotificationScheduler.reschedule(this@WidgetSettingsActivity)
                runOnUiThread {
                    refreshAzanBanner()
                    rebuildAzanCardContent()
                }
            }
        }
        if (plannerNotifCardHost != null) {
            CoroutineScope(Dispatchers.IO).launch {
                PlannerNotificationScheduler.rescheduleAll(this@WidgetSettingsActivity)
                runOnUiThread {
                    rebuildPlannerNotifCardContent()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PLANNER_NOTIF_PERM) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) {
                PlannerNotificationScheduler.ensureChannel(this)
                showThemedSnackbar("Notifikasi Planner diaktifkan.")
            } else {
                showThemedSnackbar("Notifikasi belum dibenarkan. Anda boleh benarkan dalam Tetapan Android.")
            }
            reschedulePlannerNotifAsync()
        }
    }

    override fun onDestroy() {
        pendingWidgetUpdate?.let { debounceHandler.removeCallbacks(it) }
        snackbarHideTask?.let { debounceHandler.removeCallbacks(it) }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (WidgetAppearanceStore.readMode(this) == WidgetAppearanceStore.MODE_AUTO) {
            pushWidgetsUpdateNow()
        }
        val savedY = if (::mainScroll.isInitialized) mainScroll.scrollY else 0
        uiTheme = ThemeSettingsResolver.resolve(this)
        buildUi(preserveScrollY = savedY)
    }

    private fun themeSignature(t: NativeSettingsTheme): String =
        "${t.themeMode}|${t.style}|${t.isDark}|${t.accentRaw}"

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun roundedBg(fill: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(radiusDp)
            setColor(fill)
            if (stroke != null) setStroke(dpf(strokeDp).toInt().coerceAtLeast(1), stroke)
        }

    private fun circleDrawable(fill: Int, stroke: Int, strokeDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dpf(strokeDp).toInt().coerceAtLeast(1), stroke)
        }

    private fun pushWidgetsUpdateNow() {
        pendingWidgetUpdate?.let { debounceHandler.removeCallbacks(it) }
        CoroutineScope(Dispatchers.IO).launch {
            WidgetRefreshManager.updateAll(this@WidgetSettingsActivity)
        }
    }

    private fun scheduleDebouncedWidgetUpdate(delayMs: Long = 220L) {
        pendingWidgetUpdate?.let { debounceHandler.removeCallbacks(it) }
        val task = Runnable {
            CoroutineScope(Dispatchers.IO).launch {
                WidgetRefreshManager.updateAll(this@WidgetSettingsActivity)
            }
        }
        pendingWidgetUpdate = task
        debounceHandler.postDelayed(task, delayMs)
    }

    private fun applySystemBars(theme: NativeSettingsTheme) {
        window.statusBarColor = theme.statusBar
        window.navigationBarColor = theme.navBar
        WindowCompat.getInsetsController(window, window.decorView)?.apply {
            isAppearanceLightStatusBars = !theme.isDark
            isAppearanceLightNavigationBars = !theme.isDark
        }
    }

    private fun applySeekBarTheme(sb: SeekBar, theme: NativeSettingsTheme) {
        sb.splitTrack = false
        sb.progressTintList = ColorStateList.valueOf(theme.accent)
        sb.thumbTintList = ColorStateList.valueOf(theme.accent)
        sb.progressBackgroundTintList = ColorStateList.valueOf(theme.sliderTrack)
    }

    private fun applySwitchTheme(sw: Switch, theme: NativeSettingsTheme) {
        val states = arrayOf(
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_checked)
        )
        val thumbOff = if (theme.isDark) theme.textSecondary else theme.surface
        val trackOff = if (theme.isDark) theme.border else WidgetThemeResolver.withAlpha(theme.textSecondary, 90)
        val trackOn = WidgetThemeResolver.withAlpha(theme.accent, if (theme.isDark) 128 else 110)
        sw.thumbTintList = ColorStateList(states, intArrayOf(theme.accent, thumbOff))
        sw.trackTintList = ColorStateList(states, intArrayOf(trackOn, trackOff))
    }

    private fun applyAccentButtonTheme(btn: Button, theme: NativeSettingsTheme, radiusDp: Float = theme.controlRadiusDp) {
        btn.setTextColor(theme.accentOnFill)
        btn.background = roundedBg(theme.accentFill, radiusDp)
    }

    private fun showThemedSnackbar(message: String) {
        val box = snackbarBox ?: return
        val dot = snackbarDot ?: return
        val tv = snackbarText ?: return
        snackbarHideTask?.let { debounceHandler.removeCallbacks(it) }
        box.background = roundedBg(uiTheme.snackbarBg, 14f, uiTheme.snackbarBorder, 1.5f)
        dot.background = circleDrawable(uiTheme.accent, uiTheme.snackbarBorder, 0.5f)
        tv.setTextColor(uiTheme.snackbarText)
        tv.text = message
        box.animate().cancel()
        box.alpha = 0f
        box.visibility = View.VISIBLE
        box.animate().alpha(1f).setDuration(180).start()
        val hide = Runnable {
            box.animate().alpha(0f).setDuration(220).withEndAction {
                box.visibility = View.GONE
            }.start()
        }
        snackbarHideTask = hide
        debounceHandler.postDelayed(hide, 2600L)
    }

    private fun buildUi(preserveScrollY: Int = 0) {
        uiTheme = ThemeSettingsResolver.resolve(this)
        lastAppliedThemeSignature = themeSignature(uiTheme)
        applySystemBars(uiTheme)

        themedSwitches.clear()
        accentFillButtons.clear()
        accentHintViews.clear()

        val rootFrame = FrameLayout(this).apply {
            setBackgroundColor(uiTheme.background)
        }

        mainScroll = ScrollView(this).apply {
            setBackgroundColor(uiTheme.background)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), dp(72))
        }

        // Header with Back button to return cleanly to Kalendar / Tetapan
        val topNavRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        topNavRow.addView(Button(this).apply {
            text = "← Kembali"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.textPrimary)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = roundedBg(
                if (uiTheme.isDark) uiTheme.surfaceVariant else uiTheme.surface,
                uiTheme.controlRadiusDp,
                uiTheme.border
            )
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)
        ))
        brandHeaderText = TextView(this).apply {
            text = "KALENDAR MALAYSIA"
            textSize = 12f
            setTextColor(uiTheme.accent)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            gravity = Gravity.END
        }
        topNavRow.addView(brandHeaderText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(topNavRow)

        root.addView(TextView(this).apply {
            text = "Tetapan Widget & Azan"
            textSize = 24f
            setTextColor(uiTheme.textPrimary)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "Urus rupa widget skrin utama, waktu solat, notifikasi azan dan kebenaran sistem terus dalam aplikasi."
            textSize = 13f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, 0, 0, dp(12))
        })

        // Update-only banner for existing users (never forces full onboarding)
        val banner = buildAzanUpdateBanner()
        azanBannerView = banner
        root.addView(banner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })
        refreshAzanBanner()

        // ---------------- Card 1: Mod Kaca Widget & Rupa Global ----------------
        val modeCard = makeCard()
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(sectionTitle("Mod Kaca Widget"), LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        customStatusText = TextView(this).apply {
            text = "Tersuai"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.badgeText)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = roundedBg(uiTheme.badgeBg, 8f)
            visibility = View.GONE
        }
        titleRow.addView(customStatusText)
        modeCard.addView(titleRow)

        modeCard.addView(TextView(this).apply {
            text = "Hanya mengubah preview & widget skrin utama (tidak mengubah tema halaman tetapan)."
            textSize = 12f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(10))
        })

        // Segmented Auto | Cerah | Gelap
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(uiTheme.surfaceVariant, 14f, uiTheme.border, 0.8f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        modeButtons.clear()
        listOf(
            WidgetAppearanceStore.MODE_AUTO to "Auto",
            WidgetAppearanceStore.MODE_LIGHT to "Cerah",
            WidgetAppearanceStore.MODE_DARK to "Gelap"
        ).forEach { (key, label) ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                minHeight = dp(42)
                setOnClickListener {
                    WidgetAppearanceStore.writeMode(this@WidgetSettingsActivity, key, clearCustomBg = true)
                    refreshAppearanceUi()
                    pushWidgetsUpdateNow()
                    showThemedSnackbar("Mod kaca widget: $label")
                }
            }
            modeButtons[key] = btn
            seg.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        modeCard.addView(seg)

        // Live mini preview stage (Waktu Solat)
        modeCard.addView(buildPreviewSection(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })

        // Opacity slider (45% - 100%)
        val alphaHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(2))
        }
        alphaHeader.addView(fieldLabel("Kelegapan latar").apply {
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        alphaValueText = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.textPrimary)
        }
        alphaHeader.addView(alphaValueText)
        modeCard.addView(alphaHeader)

        val currentAlpha = WidgetAppearanceStore.readBgAlpha(this)
        alphaSeek = SeekBar(this).apply {
            max = WidgetAppearanceStore.MAX_ALPHA - WidgetAppearanceStore.MIN_ALPHA
            progress = currentAlpha - WidgetAppearanceStore.MIN_ALPHA
            applySeekBarTheme(this, uiTheme)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = WidgetAppearanceStore.MIN_ALPHA + progress
                    alphaValueText.text = "$pct%"
                    updatePreview(alphaOverride = pct)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val pct = WidgetAppearanceStore.MIN_ALPHA + (sb?.progress ?: 0)
                    WidgetAppearanceStore.writeBgAlpha(this@WidgetSettingsActivity, pct)
                    scheduleDebouncedWidgetUpdate()
                }
            })
        }
        modeCard.addView(alphaSeek, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Background color presets + custom hex
        modeCard.addView(fieldLabel("Warna latar").apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(6))
        })
        modeCard.addView(buildBgPresetRow())

        // Accent color presets
        modeCard.addView(fieldLabel("Warna aksen").apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(12), 0, dp(6))
        })
        modeCard.addView(buildAccentPresetRow())

        // Reset rupa button
        val resetBtn = Button(this).apply {
            text = "Reset rupa"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.textPrimary)
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setOnClickListener {
                WidgetAppearanceStore.resetAll(this@WidgetSettingsActivity)
                alphaSeek.progress = WidgetAppearanceStore.DEFAULT_ALPHA - WidgetAppearanceStore.MIN_ALPHA
                refreshAppearanceUi()
                pushWidgetsUpdateNow()
                showThemedSnackbar("Rupa widget dipulihkan ke asal")
            }
        }
        modeCard.addView(resetBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ).apply { topMargin = dp(14) })

        root.addView(modeCard, cardLp())

        // ---------------- Card 2: Negeri & Zon Waktu Solat ----------------
        val locCard = makeCard()
        locCard.addView(sectionTitle("Negeri & Zon Waktu Solat"))
        locCard.addView(TextView(this).apply {
            text = "Disimpan dalam APK untuk cuti negeri, kumpulan sekolah dan waktu solat JAKIM widget."
            textSize = 12f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(10))
        })

        locCard.addView(fieldLabel("Negeri / Wilayah"))
        stateSpinner = Spinner(this).apply {
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setPopupBackgroundDrawable(roundedBg(uiTheme.surface, uiTheme.controlRadiusDp, uiTheme.border))
        }
        locCard.addView(stateSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })

        locCard.addView(fieldLabel("Zon Waktu Solat JAKIM").apply {
            setPadding(0, dp(10), 0, 0)
        })
        zoneSpinner = Spinner(this).apply {
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setPopupBackgroundDrawable(roundedBg(uiTheme.surface, uiTheme.controlRadiusDp, uiTheme.border))
        }
        locCard.addView(zoneSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })

        setupLocationSpinners()
        root.addView(locCard, cardLp())

        // ---------------- Card 2B: Notifikasi Azan ----------------
        val azanHost = makeCard()
        azanCardHost = azanHost
        rebuildAzanCardContent()
        root.addView(azanHost, cardLp())

        // ---------------- Card 2C: Notifikasi Planner & Ringkasan Pagi ----------------
        val plannerHost = makeCard()
        plannerNotifCardHost = plannerHost
        rebuildPlannerNotifCardContent()
        root.addView(plannerHost, cardLp())

        // ---------------- Card 3: Tambah Widget ----------------
        val addCard = makeCard()
        addCard.addView(sectionTitle("Tambah Widget ke Skrin Utama"))
        addCard.addView(TextView(this).apply {
            text = "Ketik untuk pin widget terus jika launcher anda menyokongnya."
            textSize = 12f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(10))
        })
        val widgetDefs = listOf(
            "Kalendar Harian" to DailyWidgetReceiver::class.java,
            "Waktu Solat" to PrayerWidgetReceiver::class.java,
            "Kalendar Bulanan" to MonthWidgetReceiver::class.java,
            "Cuti Akan Datang" to HolidayWidgetReceiver::class.java,
            "Planner Hari Ini" to PlannerWidgetReceiver::class.java
        )
        widgetDefs.forEach { (label, cls) ->
            val btn = Button(this).apply {
                text = "+  Tambah Widget: $label"
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setTextColor(uiTheme.textPrimary)
                background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
                setOnClickListener { pinWidgetOrShowGuide(cls, label) }
            }
            addCard.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
            ).apply { bottomMargin = dp(8) })
        }
        root.addView(addCard, cardLp())

        // ---------------- Card 4: Tentang / Lesen Audio ----------------
        val creditsCard = makeCard()
        creditsCard.addView(sectionTitle("Tentang & Lesen Audio"))
        creditsCard.addView(TextView(this).apply {
            text = "• Beautiful adhan oleh Adam-synagda, Wikimedia Commons, CC0.\n" +
                "• Azan Subuh oleh Besim Azemi, Islamic Center Malmö, CC BY 3.0."
            textSize = 12f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(4), 0, dp(8))
        })
        webVersionLinkText = TextView(this).apply {
            text = "Versi Web (pilihan): aminjerr.github.io/Calendar ↗"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.accent)
            setPadding(0, dp(2), 0, dp(2))
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PWA_URL)))
                } catch (_: Exception) {
                    showThemedSnackbar("Tidak dapat membuka pelayar.")
                }
            }
        }
        creditsCard.addView(webVersionLinkText)
        root.addView(creditsCard, cardLp())

        mainScroll.addView(root)
        rootFrame.addView(mainScroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // Floating themed Snackbar banner anchored at bottom
        val sbDot = View(this)
        val sbText = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.snackbarText)
        }
        val sbBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(16), dp(11))
            elevation = dpf(8f)
            visibility = View.GONE
            addView(sbDot, LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(10) })
            addView(sbText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        snackbarBox = sbBox
        snackbarDot = sbDot
        snackbarText = sbText
        rootFrame.addView(sbBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            setMargins(dp(16), 0, dp(16), dp(18))
        })

        setContentView(rootFrame)

        refreshAppearanceUi()

        val scrollTarget = when (intent?.getStringExtra(EXTRA_SCROLL_TO)) {
            "azan" -> azanHost
            "planner" -> plannerHost
            "location" -> locCard
            "add_widget" -> addCard
            "licenses" -> creditsCard
            else -> null
        }
        if (scrollTarget != null && preserveScrollY == 0) {
            mainScroll.post { mainScroll.smoothScrollTo(0, (scrollTarget.top - dp(12)).coerceAtLeast(0)) }
        } else if (preserveScrollY > 0) {
            mainScroll.post { mainScroll.scrollTo(0, preserveScrollY) }
        }
    }

    private fun buildPreviewSection(): LinearLayout {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        previewStage = FrameLayout(this).apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        previewZoneText = TextView(this).apply {
            text = "Kuala Lumpur · WLY01"
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
        }
        previewLabelText = TextView(this).apply {
            text = "SEMASA: ZOHOR · SETERUSNYA"
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(2))
        }
        val nextRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        previewPrayerName = TextView(this).apply {
            text = "Asar"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
        }
        previewPrayerTime = TextView(this).apply {
            text = "  16:42"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
        }
        nextRow.addView(previewPrayerName)
        nextRow.addView(previewPrayerTime)

        previewCountdown = TextView(this).apply {
            text = "lagi 2j 15m"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(8))
        }
        previewPillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        previewCard.addView(previewZoneText)
        previewCard.addView(previewLabelText)
        previewCard.addView(nextRow)
        previewCard.addView(previewCountdown)
        previewCard.addView(previewPillRow)

        previewStage.addView(previewCard, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        wrap.addView(previewStage)

        // Wallpaper test switch (strictly affects previewStage wallpaper, never the page theme)
        val wpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        wpRow.addView(TextView(this).apply {
            text = "Latar contoh:"
            textSize = 11f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, 0, dp(8), 0)
        })
        previewBgDarkBtn = Button(this).apply {
            text = "Gelap"
            isAllCaps = false
            textSize = 11f
            minHeight = dp(32)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener {
                previewOnLightWallpaper = false
                updateWallpaperToggleUi()
                updatePreview()
            }
        }
        previewBgLightBtn = Button(this).apply {
            text = "Cerah"
            isAllCaps = false
            textSize = 11f
            minHeight = dp(32)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener {
                previewOnLightWallpaper = true
                updateWallpaperToggleUi()
                updatePreview()
            }
        }
        wpRow.addView(previewBgDarkBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)
        ).apply { marginEnd = dp(6) })
        wpRow.addView(previewBgLightBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)
        ))
        wrap.addView(wpRow)
        updateWallpaperToggleUi()
        return wrap
    }

    private fun updateWallpaperToggleUi() {
        previewBgDarkBtn.background = roundedBg(
            if (!previewOnLightWallpaper) uiTheme.accentFill else uiTheme.surfaceVariant,
            8f,
            if (!previewOnLightWallpaper) uiTheme.selectedBorder else uiTheme.border
        )
        previewBgDarkBtn.setTextColor(if (!previewOnLightWallpaper) uiTheme.accentOnFill else uiTheme.textSecondary)

        previewBgLightBtn.background = roundedBg(
            if (previewOnLightWallpaper) uiTheme.accentFill else uiTheme.surfaceVariant,
            8f,
            if (previewOnLightWallpaper) uiTheme.selectedBorder else uiTheme.border
        )
        previewBgLightBtn.setTextColor(if (previewOnLightWallpaper) uiTheme.accentOnFill else uiTheme.textSecondary)

        val wpColors = if (previewOnLightWallpaper) {
            intArrayOf(Color.parseColor("#DCEEFF"), Color.parseColor("#F5EFE6"), Color.parseColor("#D4E7DA"))
        } else {
            intArrayOf(Color.parseColor("#09162D"), Color.parseColor("#1D335D"), Color.parseColor("#0E2936"))
        }
        previewStage.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, wpColors).apply {
            cornerRadius = dpf(16f)
        }
    }

    /**
     * Wraps a horizontal chip strip with generous trailing padding (clipToPadding = false)
     * and an interactive right-edge scroll cue chevron that disappears at the end of scroll.
     */
    private fun wrapChipRowWithScrollCue(scroll: HorizontalScrollView, row: LinearLayout): FrameLayout {
        scroll.apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, dp(2), dp(36), dp(2))
            addView(row)
        }

        val cueHint = TextView(this).apply {
            text = "›"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(uiTheme.accent)
            background = roundedBg(uiTheme.surface, 14f, uiTheme.border, 1f)
            elevation = dpf(2f)
            setOnClickListener {
                scroll.smoothScrollBy(dp(150), 0)
            }
        }
        accentHintViews.add(cueHint)

        val container = FrameLayout(this)
        container.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(cueHint, FrameLayout.LayoutParams(
            dp(26), dp(28), Gravity.END or Gravity.CENTER_VERTICAL
        ).apply { marginEnd = dp(2) })

        val updateCueVisibility = {
            val canRight = scroll.canScrollHorizontally(1)
            cueHint.visibility = if (canRight) View.VISIBLE else View.GONE
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateCueVisibility() }
        scroll.viewTreeObserver.addOnGlobalLayoutListener { updateCueVisibility() }
        scroll.post { updateCueVisibility() }
        return container
    }

    private fun buildBgPresetRow(): View {
        val scroll = HorizontalScrollView(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bgPresetViews.clear()
        WidgetAppearanceStore.BG_PRESETS.forEach { preset ->
            val chip = makeColorChip(preset.label, preset.colorInt) {
                WidgetAppearanceStore.writeBgColor(this, preset.hex, AppThemeStore.resolveIsDark(this))
                refreshAppearanceUi()
                pushWidgetsUpdateNow()
            }
            bgPresetViews[preset.hex.uppercase()] = chip
            row.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
        // Custom hex button
        customBgChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(12), dp(7))
            customBgSwatch = View(this@WidgetSettingsActivity).apply {
                background = circleDrawable(Color.parseColor("#6D28D9"), uiTheme.border)
            }
            addView(customBgSwatch, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) })
            addView(TextView(this@WidgetSettingsActivity).apply {
                text = "Tersuai"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiTheme.textPrimary)
            })
            setOnClickListener { openCustomColorDialog() }
        }
        row.addView(customBgChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        return wrapChipRowWithScrollCue(scroll, row)
    }

    private fun buildAccentPresetRow(): View {
        val scroll = HorizontalScrollView(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        accentPresetViews.clear()
        WidgetAppearanceStore.ACCENT_PRESETS.forEach { preset ->
            val chip = makeColorChip(preset.label, preset.colorInt) {
                WidgetAppearanceStore.writeAccentColor(this, preset.hex)
                refreshAppearanceUi()
                pushWidgetsUpdateNow()
                showThemedSnackbar("Warna aksen: ${preset.label}")
            }
            accentPresetViews[preset.hex.uppercase()] = chip
            row.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
        return wrapChipRowWithScrollCue(scroll, row)
    }

    private fun makeColorChip(label: String, swatchColor: Int, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(12), dp(7))
            addView(View(this@WidgetSettingsActivity).apply {
                background = circleDrawable(swatchColor, uiTheme.border)
            }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) })
            addView(TextView(this@WidgetSettingsActivity).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiTheme.textPrimary)
            })
            setOnClickListener { onClick() }
        }

    private fun styleAlertDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(roundedBg(uiTheme.surface, uiTheme.cardRadiusDp, uiTheme.border))
        val titleId = resources.getIdentifier("alertTitle", "id", "android")
        dialog.findViewById<TextView>(titleId)?.setTextColor(uiTheme.textPrimary)
        dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(uiTheme.textSecondary)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(uiTheme.accent)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(uiTheme.textSecondary)
    }

    private fun openCustomColorDialog() {
        val currentHex = WidgetAppearanceStore.readBgColorHex(this) ?: "#0B2A6B"
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(uiTheme.surface)
            setPadding(dp(20), dp(12), dp(20), dp(6))
        }
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val swatch = View(this).apply {
            background = roundedBg(Color.parseColor(currentHex), 10f, uiTheme.border)
        }
        val helper = TextView(this).apply {
            text = "Masukkan kod hex (#RRGGBB)"
            textSize = 12f
            setTextColor(uiTheme.textSecondary)
            setPadding(dp(10), 0, 0, 0)
        }
        swatchRow.addView(swatch, LinearLayout.LayoutParams(dp(36), dp(36)))
        swatchRow.addView(helper)
        wrap.addView(swatchRow)

        val input = EditText(this).apply {
            setText(currentHex)
            hint = "#0B2A6B"
            setTextColor(uiTheme.textPrimary)
            setHintTextColor(uiTheme.textSecondary)
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setSelection(text.length)
        }
        val errorText = TextView(this).apply {
            textSize = 11f
            setTextColor(uiTheme.errText)
            setPadding(0, dp(4), 0, 0)
            visibility = View.GONE
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val parsed = WidgetAppearanceStore.parseColorOrNull(s?.toString())
                if (parsed != null) {
                    swatch.background = roundedBg(parsed, 10f, uiTheme.border)
                    errorText.visibility = View.GONE
                } else {
                    errorText.text = "Format tidak sah. Contoh: #1E3A8A"
                    errorText.visibility = View.VISIBLE
                }
            }
        })
        wrap.addView(input)
        wrap.addView(errorText)

        val dialogTheme = if (uiTheme.isDark) {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        }
        val dialog = AlertDialog.Builder(this, dialogTheme)
            .setTitle("Warna Latar Tersuai")
            .setView(wrap)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Guna") { _, _ ->
                val norm = WidgetAppearanceStore.normalizeHex(input.text?.toString())
                if (norm != null) {
                    WidgetAppearanceStore.writeBgColor(this, norm, AppThemeStore.resolveIsDark(this))
                    refreshAppearanceUi()
                    pushWidgetsUpdateNow()
                    showThemedSnackbar("Warna latar widget: $norm")
                } else {
                    showThemedSnackbar("Kod hex tidak sah.")
                }
            }
            .create()
        dialog.show()
        styleAlertDialog(dialog)
    }

    private fun refreshAccentStyling() {
        uiTheme = ThemeSettingsResolver.resolve(this)
        lastAppliedThemeSignature = themeSignature(uiTheme)

        if (::brandHeaderText.isInitialized) brandHeaderText.setTextColor(uiTheme.accent)
        if (::webVersionLinkText.isInitialized) webVersionLinkText.setTextColor(uiTheme.accent)
        if (::alphaSeek.isInitialized) applySeekBarTheme(alphaSeek, uiTheme)

        customStatusText.setTextColor(uiTheme.badgeText)
        customStatusText.background = roundedBg(uiTheme.badgeBg, 8f)

        themedSwitches.forEach { applySwitchTheme(it, uiTheme) }
        accentFillButtons.forEach { applyAccentButtonTheme(it, uiTheme) }
        accentHintViews.forEach {
            it.setTextColor(uiTheme.accent)
            it.background = roundedBg(uiTheme.surface, 14f, uiTheme.border, 1f)
        }

        azanBannerView?.background = roundedBg(uiTheme.bannerBg, uiTheme.cardRadiusDp, uiTheme.selectedBorder)
        azanBannerSetupBtn?.let { applyAccentButtonTheme(it, uiTheme, uiTheme.controlRadiusDp) }
        azanNextLabelView?.let { tv ->
            val enabled = AzanSettingsStore.isEnabled(this)
            val nextLabel = AzanSettingsStore.getNextScheduledLabel(this)
            tv.setTextColor(if (enabled && nextLabel != null) uiTheme.accent else uiTheme.textSecondary)
        }

        updateWallpaperToggleUi()
    }

    private fun refreshAppearanceUi() {
        refreshAccentStyling()

        val mode = WidgetAppearanceStore.readMode(this)
        val alpha = WidgetAppearanceStore.readBgAlpha(this)
        val bgHex = WidgetAppearanceStore.readBgColorHex(this)?.uppercase()
        val accentHex = WidgetAppearanceStore.readAccentHex(this).uppercase()

        alphaValueText.text = "$alpha%"
        customStatusText.visibility = if (mode == WidgetAppearanceStore.MODE_CUSTOM) View.VISIBLE else View.GONE

        modeButtons.forEach { (key, btn) ->
            val on = key == mode
            btn.background = if (on) {
                roundedBg(
                    if (uiTheme.isDark) uiTheme.selectedBackground else uiTheme.surface,
                    10f,
                    uiTheme.selectedBorder,
                    1.5f
                )
            } else {
                roundedBg(Color.TRANSPARENT, 10f)
            }
            btn.setTextColor(if (on) uiTheme.textPrimary else uiTheme.textSecondary)
        }

        val resolved = WidgetThemeResolver.resolve(this)
        val activeBgHex = bgHex ?: String.format("#%06X", 0xFFFFFF and resolved.bgBaseColorInt)
        val isPresetBg = WidgetAppearanceStore.BG_PRESETS.any { it.hex.equals(activeBgHex, ignoreCase = true) }

        bgPresetViews.forEach { (hex, view) ->
            val selected = hex.equals(activeBgHex, ignoreCase = true) &&
                (mode == WidgetAppearanceStore.MODE_CUSTOM || bgHex == null)
            view.background = roundedBg(
                if (selected) uiTheme.selectedBackground else uiTheme.surfaceVariant,
                uiTheme.controlRadiusDp,
                if (selected) uiTheme.selectedBorder else uiTheme.border,
                if (selected) 2f else 1f
            )
        }

        val customSelected = mode == WidgetAppearanceStore.MODE_CUSTOM && !isPresetBg
        customBgSwatch.background = circleDrawable(
            if (customSelected) resolved.bgBaseColorInt else Color.parseColor("#6D28D9"),
            uiTheme.border
        )
        customBgChip.background = roundedBg(
            if (customSelected) uiTheme.selectedBackground else uiTheme.surfaceVariant,
            uiTheme.controlRadiusDp,
            if (customSelected) uiTheme.selectedBorder else uiTheme.border,
            if (customSelected) 2f else 1f
        )

        accentPresetViews.forEach { (hex, view) ->
            val selected = hex.equals(accentHex, ignoreCase = true)
            view.background = roundedBg(
                if (selected) uiTheme.selectedBackground else uiTheme.surfaceVariant,
                uiTheme.controlRadiusDp,
                if (selected) uiTheme.selectedBorder else uiTheme.border,
                if (selected) 2f else 1f
            )
        }

        updatePreview()
    }

    private fun updatePreview(alphaOverride: Int? = null) {
        val theme: ResolvedWidgetTheme = WidgetThemeResolver.resolve(this, alphaOverride = alphaOverride)
        previewCard.background = WidgetThemeDrawables.cardDrawable(theme, dpf(20f), dpf(1.2f))
        previewZoneText.setTextColor(theme.mutedTextInt)
        previewLabelText.setTextColor(theme.mutedTextInt)
        previewPrayerName.setTextColor(theme.primaryTextInt)
        previewPrayerTime.setTextColor(theme.accentTextInt)
        previewCountdown.setTextColor(theme.primaryTextInt)

        previewPillRow.removeAllViews()
        val slots = listOf(
            Triple("Subuh", "05:59", false),
            Triple("Zohor", "13:19", false),
            Triple("Asar", "16:42", true),
            Triple("Maghrib", "19:21", false),
            Triple("Isyak", "20:34", false)
        )
        slots.forEach { (name, time, isNext) ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(5), dp(2), dp(5))
                if (isNext) {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dpf(10f)
                        setColor(theme.pillBgInt)
                        setStroke(dp(1), WidgetThemeResolver.withAlpha(theme.accentRawInt, 120))
                    }
                }
            }
            col.addView(TextView(this).apply {
                text = name
                textSize = 9f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(if (isNext) theme.accentTextInt else theme.mutedTextInt)
            })
            col.addView(TextView(this).apply {
                text = time
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(if (isNext) theme.accentTextInt else theme.primaryTextInt)
            })
            previewPillRow.addView(col, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ))
        }
    }

    /** Custom Spinner adapter with guaranteed high-contrast text on both dark and light themes. */
    private fun themedSpinnerAdapter(items: List<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (super.getView(position, convertView, parent) as TextView)
                tv.setTextColor(uiTheme.textPrimary)
                tv.textSize = 13f
                tv.setPadding(dp(12), dp(10), dp(12), dp(10))
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (super.getDropDownView(position, convertView, parent) as TextView)
                tv.setTextColor(uiTheme.textPrimary)
                tv.setBackgroundColor(uiTheme.surface)
                tv.textSize = 13f
                tv.setPadding(dp(14), dp(12), dp(14), dp(12))
                return tv
            }
        }.apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun setupLocationSpinners() {
        val currentState = WidgetLocationStore.readState(this)
        val currentZone = WidgetLocationStore.readZone(this)

        val stateLabels = WidgetLocationStore.STATES.map { "${it.nameMs} (${it.code})" }
        stateSpinner.adapter = themedSpinnerAdapter(stateLabels)
        val stateIdx = WidgetLocationStore.STATES.indexOfFirst { it.code == currentState }.coerceAtLeast(0)

        suppressSpinnerEvents = true
        stateSpinner.setSelection(stateIdx)
        populateZoneSpinner(WidgetLocationStore.STATES[stateIdx].code, currentZone)
        suppressSpinnerEvents = false

        stateSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (suppressSpinnerEvents) return
                val st = WidgetLocationStore.STATES[pos]
                val zones = WidgetLocationStore.zonesForState(st.code)
                suppressSpinnerEvents = true
                populateZoneSpinner(st.code, zones.first().code)
                suppressSpinnerEvents = false
                saveLocation(st.code, zones.first().code)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        zoneSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (suppressSpinnerEvents) return
                val st = WidgetLocationStore.STATES[stateSpinner.selectedItemPosition]
                val zones = WidgetLocationStore.zonesForState(st.code)
                val zn = zones.getOrNull(pos) ?: return
                saveLocation(st.code, zn.code)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun populateZoneSpinner(stateCode: String, selectedZoneCode: String) {
        val zones = WidgetLocationStore.zonesForState(stateCode)
        val labels = zones.map { "${it.code} · ${it.name}" }
        zoneSpinner.adapter = themedSpinnerAdapter(labels)
        val zIdx = zones.indexOfFirst { it.code == selectedZoneCode }.coerceAtLeast(0)
        zoneSpinner.setSelection(zIdx)
    }

    private fun buildAzanUpdateBanner(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(uiTheme.bannerBg, uiTheme.cardRadiusDp, uiTheme.selectedBorder)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(TextView(this@WidgetSettingsActivity).apply {
            text = "Baru: Notifikasi Azan"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.textPrimary)
        })
        addView(TextView(this@WidgetSettingsActivity).apply {
            text = "Dengar panggilan azan dan popup skrin penuh bila masuk waktu solat."
            textSize = 12f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(8))
        })
        val btnRow = LinearLayout(this@WidgetSettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val setupNow = Button(this@WidgetSettingsActivity).apply {
            text = "Setup sekarang"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            applyAccentButtonTheme(this, uiTheme, uiTheme.controlRadiusDp)
            setOnClickListener {
                startActivity(Intent(this@WidgetSettingsActivity, AzanOnboardingActivity::class.java).apply {
                    putExtra(AzanOnboardingActivity.EXTRA_START_AT_PERMISSIONS, true)
                })
            }
        }
        azanBannerSetupBtn = setupNow
        val later = Button(this@WidgetSettingsActivity).apply {
            text = "Nanti"
            isAllCaps = false
            textSize = 12f
            setTextColor(uiTheme.textPrimary)
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setOnClickListener {
                AzanSettingsStore.markBannerDismissed(this@WidgetSettingsActivity)
                refreshAzanBanner()
            }
        }
        btnRow.addView(setupNow, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) })
        btnRow.addView(later, LinearLayout.LayoutParams(0, dp(38), 1f))
        addView(btnRow)
    }

    private fun refreshAzanBanner() {
        azanBannerView?.visibility = if (AzanSettingsStore.shouldShowUpdateBanner(this)) View.VISIBLE else View.GONE
    }

    private fun rescheduleAzanAsync() {
        CoroutineScope(Dispatchers.IO).launch {
            PrayerNotificationScheduler.reschedule(this@WidgetSettingsActivity)
            runOnUiThread { rebuildAzanCardContent() }
        }
    }

    private fun rebuildAzanCardContent() {
        val card = azanCardHost ?: return
        card.removeAllViews()
        themedSwitches.clear()
        accentFillButtons.clear()

        val enabled = AzanSettingsStore.isEnabled(this)
        val notifOk = AzanSettingsStore.hasNotificationPermission(this)
        val exactOk = AzanSettingsStore.hasExactAlarmPermission(this)
        val fullOk = AzanSettingsStore.hasFullScreenIntentPermission(this)
        val missing = AzanSettingsStore.missingPermissionsSummary(this)
        val nextLabel = AzanSettingsStore.getNextScheduledLabel(this)
        val syncErr = AzanSettingsStore.getLastSyncError(this)

        // 1. Header + main toggle
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(sectionTitle("Notifikasi Azan"), LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        val mainSwitch = Switch(this).apply {
            isChecked = enabled
            applySwitchTheme(this, uiTheme)
            setOnCheckedChangeListener { _, isChecked ->
                AzanSettingsStore.setEnabled(this@WidgetSettingsActivity, isChecked)
                if (isChecked && missing.isNotEmpty()) {
                    showThemedSnackbar("Lengkapkan kebenaran supaya azan berfungsi tepat.")
                }
                rescheduleAzanAsync()
            }
        }
        themedSwitches.add(mainSwitch)
        head.addView(mainSwitch)
        card.addView(head)

        // 9. Scheduled next prayer time
        val nextTv = TextView(this).apply {
            text = when {
                !enabled -> "Azan dimatikan."
                nextLabel != null -> nextLabel
                else -> "Seterusnya: belum dijadualkan"
            }
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (enabled && nextLabel != null) uiTheme.accent else uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(8))
        }
        azanNextLabelView = nextTv
        card.addView(nextTv)

        // 10. Sync/cache error or incomplete permission warning
        if (syncErr != null) {
            card.addView(TextView(this).apply {
                text = "Amaran cache: $syncErr"
                textSize = 11f
                setTextColor(uiTheme.errText)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(uiTheme.errBg, 10f)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
        if (enabled && missing.isNotEmpty()) {
            card.addView(TextView(this).apply {
                text = "Amaran: " + missing.joinToString(" · ")
                textSize = 11f
                setTextColor(uiTheme.warnText)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(uiTheme.warnBg, 10f)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }

        // 2. Permission status badges
        val statusRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun addPermLine(label: String, ok: Boolean) {
            statusRow.addView(TextView(this).apply {
                text = (if (ok) "✓ " else "○ ") + label + (if (ok) " (Dibenarkan)" else " (Belum)")
                textSize = 11f
                setTextColor(if (ok) uiTheme.successText else uiTheme.textSecondary)
                setPadding(0, dp(1), 0, dp(1))
            })
        }
        if (AzanSettingsStore.requiresNotificationRuntimePermission()) addPermLine("Notifikasi", notifOk)
        if (AzanSettingsStore.requiresExactAlarmPermission()) addPermLine("Alarm tepat", exactOk)
        if (AzanSettingsStore.requiresFullScreenIntentPermission()) addPermLine("Popup skrin penuh", fullOk)
        if (statusRow.childCount > 0) {
            card.addView(statusRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }

        // 3. Button Benarkan / Sambung setup if incomplete
        if (missing.isNotEmpty()) {
            val permBtn = Button(this).apply {
                text = "Sambung setup kebenaran"
                isAllCaps = false
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                applyAccentButtonTheme(this, uiTheme, uiTheme.controlRadiusDp)
                setOnClickListener {
                    startActivity(Intent(this@WidgetSettingsActivity, AzanOnboardingActivity::class.java).apply {
                        putExtra(AzanOnboardingActivity.EXTRA_START_AT_PERMISSIONS, true)
                    })
                }
            }
            accentFillButtons.add(permBtn)
            card.addView(permBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
            ).apply { bottomMargin = dp(10) })
        }

        // 4. Individual prayer toggles
        card.addView(fieldLabel("Waktu solat aktif").apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(4))
        })
        AzanSettingsStore.PRAYER_SLOTS.forEach { (key, label) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(2), 0, dp(2))
            }
            row.addView(TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(uiTheme.textPrimary)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val prayerSwitch = Switch(this).apply {
                isChecked = AzanSettingsStore.isPrayerEnabled(this@WidgetSettingsActivity, key)
                applySwitchTheme(this, uiTheme)
                setOnCheckedChangeListener { _, isChecked ->
                    AzanSettingsStore.setPrayerEnabled(this@WidgetSettingsActivity, key, isChecked)
                    rescheduleAzanAsync()
                }
            }
            themedSwitches.add(prayerSwitch)
            row.addView(prayerSwitch)
            card.addView(row)
        }

        // 5. Sound mode
        card.addView(fieldLabel("Bunyi azan").apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(4))
        })
        val soundOptions = listOf(
            AzanSettingsStore.SOUND_FULL to "Azan penuh",
            AzanSettingsStore.SOUND_SHORT to "Azan pendek",
            AzanSettingsStore.SOUND_NOTIF to "Bunyi notifikasi",
            AzanSettingsStore.SOUND_SILENT_VIBRATE to "Senyap dengan getaran"
        )
        val soundSpinner = Spinner(this).apply {
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setPopupBackgroundDrawable(roundedBg(uiTheme.surface, uiTheme.controlRadiusDp, uiTheme.border))
            adapter = themedSpinnerAdapter(soundOptions.map { it.second })
            val cur = AzanSettingsStore.getSoundMode(this@WidgetSettingsActivity)
            setSelection(soundOptions.indexOfFirst { it.first == cur }.coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                    AzanSettingsStore.setSoundMode(this@WidgetSettingsActivity, soundOptions[pos].first)
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        card.addView(soundSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
        ))

        // 6. Display mode
        card.addView(fieldLabel("Paparan azan").apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(4))
        })
        val displayOptions = listOf(
            AzanSettingsStore.DISPLAY_FULLSCREEN to "Skrin penuh macam alarm",
            AzanSettingsStore.DISPLAY_NOTIFICATION to "Notifikasi biasa"
        )
        val displaySpinner = Spinner(this).apply {
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setPopupBackgroundDrawable(roundedBg(uiTheme.surface, uiTheme.controlRadiusDp, uiTheme.border))
            adapter = themedSpinnerAdapter(displayOptions.map { it.second })
            val cur = AzanSettingsStore.getDisplayMode(this@WidgetSettingsActivity)
            setSelection(displayOptions.indexOfFirst { it.first == cur }.coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                    AzanSettingsStore.setDisplayMode(this@WidgetSettingsActivity, displayOptions[pos].first)
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        card.addView(displaySpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
        ))

        // 7. Vibration toggle
        val vibRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        vibRow.addView(TextView(this).apply {
            text = "Getaran"
            textSize = 13f
            setTextColor(uiTheme.textPrimary)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val vibSwitch = Switch(this).apply {
            isChecked = AzanSettingsStore.isVibrateEnabled(this@WidgetSettingsActivity)
            applySwitchTheme(this, uiTheme)
            setOnCheckedChangeListener { _, isChecked ->
                AzanSettingsStore.setVibrateEnabled(this@WidgetSettingsActivity, isChecked)
            }
        }
        themedSwitches.add(vibSwitch)
        vibRow.addView(vibSwitch)
        card.addView(vibRow)

        // Audio status info
        card.addView(TextView(this).apply {
            text = AzanSettingsStore.audioStatusSummary(this@WidgetSettingsActivity)
            textSize = 11f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(8))
        })

        // 8. Uji azan (uses exact same service + notification + popup + audio path)
        val testBtn = Button(this).apply {
            text = "Uji azan"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            applyAccentButtonTheme(this, uiTheme, uiTheme.controlRadiusDp)
            setOnClickListener {
                val zone = WidgetLocationStore.zoneByCode(WidgetLocationStore.readZone(this@WidgetSettingsActivity))
                AzanPlaybackService.startAzan(
                    context = this@WidgetSettingsActivity,
                    prayerKey = "asr",
                    prayerName = "Asar",
                    prayerTime = "16:42",
                    zoneName = "${zone.code} · ${zone.name.substringBefore(",")}",
                    isTest = true
                )
            }
        }
        accentFillButtons.add(testBtn)
        card.addView(testBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
        ).apply { bottomMargin = dp(8) })

        // Optional battery optimization settings button (NOT mandatory)
        card.addView(Button(this).apply {
            text = if (AzanSettingsStore.isIgnoringBatteryOptimizations(this@WidgetSettingsActivity)) {
                "Tetapan bateri app (Sudah dikecualikan)"
            } else {
                "Tetapan bateri app (Pilihan)"
            }
            isAllCaps = false
            textSize = 12f
            setTextColor(uiTheme.textPrimary)
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setOnClickListener {
                try {
                    startActivity(AzanSettingsStore.batteryOptimizationSettingsIntent(this@WidgetSettingsActivity))
                } catch (_: Exception) {
                    showThemedSnackbar("Tidak dapat membuka tetapan bateri.")
                }
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
        ))
    }

    private fun reschedulePlannerNotifAsync() {
        CoroutineScope(Dispatchers.IO).launch {
            PlannerNotificationScheduler.rescheduleAll(this@WidgetSettingsActivity)
            runOnUiThread { rebuildPlannerNotifCardContent() }
        }
    }

    private fun openAndroidNotificationSettings() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", packageName, null)
                    }
                )
            } catch (_: Exception) {
                showThemedSnackbar("Tidak dapat membuka Tetapan Android.")
            }
        }
    }

    private fun rebuildPlannerNotifCardContent() {
        val card = plannerNotifCardHost ?: return
        card.removeAllViews()

        val enabled = PlannerNotificationStore.isEnabled(this)
        val notifOk = PlannerNotificationScheduler.hasNotificationPermission(this)
        val exactOk = PlannerNotificationScheduler.canScheduleExact(this)
        val activeCount = PlannerNotificationStore.getLastCount(this)
        val nextLabel = PlannerNotificationStore.getNextLabel(this)
        val morningLabel = PlannerNotificationStore.getMorningNextLabel(this)

        // Header + toggle ("Notification Planner")
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(sectionTitle("Notification Planner"), LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        val toggle = Switch(this).apply {
            isChecked = enabled
            applySwitchTheme(this, uiTheme)
            setOnCheckedChangeListener { _, isChecked ->
                PlannerNotificationStore.setEnabled(this@WidgetSettingsActivity, isChecked)
                if (isChecked) {
                    PlannerNotificationScheduler.ensureChannel(this@WidgetSettingsActivity)
                    if (AzanSettingsStore.requiresNotificationRuntimePermission() &&
                        !PlannerNotificationScheduler.hasNotificationPermission(this@WidgetSettingsActivity)
                    ) {
                        PlannerNotificationStore.markPermissionAsked(this@WidgetSettingsActivity)
                        try {
                            ActivityCompat.requestPermissions(
                                this@WidgetSettingsActivity,
                                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                                REQ_PLANNER_NOTIF_PERM
                            )
                        } catch (_: Exception) {
                            showThemedSnackbar("Sila benarkan notifikasi dalam Tetapan Android.")
                        }
                    } else {
                        showThemedSnackbar("Notification Planner & ringkasan 7:00 pagi diaktifkan.")
                    }
                } else {
                    showThemedSnackbar("Notification Planner dimatikan.")
                }
                reschedulePlannerNotifAsync()
            }
        }
        head.addView(toggle)
        card.addView(head)

        // Subtitle explaining scope
        card.addView(TextView(this).apply {
            text = "Peringatan Acara, Tugasan bermasa, Hari Jadi & ringkasan pagi 7:00 AM (saluran Planner). Nota tidak menghantar notifikasi."
            textSize = 11f
            setTextColor(uiTheme.textSecondary)
            setPadding(0, dp(2), 0, dp(6))
        })

        // Status summary
        val statusText = when {
            !enabled -> "Status: Dimatikan."
            !notifOk -> "Status: Notifikasi belum dibenarkan."
            activeCount > 0 && nextLabel != null ->
                "Aktif ($activeCount dijadualkan) · $nextLabel"
            else -> "Aktif · Tiada peringatan item akan datang buat masa ini."
        }
        card.addView(TextView(this).apply {
            text = statusText
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(
                when {
                    !enabled -> uiTheme.textSecondary
                    !notifOk -> uiTheme.warnText
                    else -> uiTheme.accent
                }
            )
            setPadding(0, dp(2), 0, if (enabled && notifOk && morningLabel != null) dp(2) else dp(8))
        })

        if (enabled && notifOk && morningLabel != null) {
            card.addView(TextView(this).apply {
                text = morningLabel
                textSize = 11f
                setTextColor(uiTheme.textSecondary)
                setPadding(0, 0, 0, dp(8))
            })
        }

        // Permission denied banner + Open Android Settings button
        if (!notifOk) {
            card.addView(TextView(this).apply {
                text = "Kebenaran notifikasi belum dibenarkan. Tekan butang di bawah untuk buka Tetapan Android."
                textSize = 11f
                setTextColor(uiTheme.warnText)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(uiTheme.warnBg, 10f)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })

            card.addView(Button(this).apply {
                text = "Buka Tetapan Android"
                isAllCaps = false
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiTheme.textPrimary)
                background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
                setOnClickListener { openAndroidNotificationSettings() }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
            ).apply { bottomMargin = dp(8) })
        }

        // Non-fatal exact alarm notice
        if (enabled && notifOk && AzanSettingsStore.requiresExactAlarmPermission() && !exactOk) {
            card.addView(TextView(this).apply {
                text = "Nota: Penggera tepat belum dibenarkan. App guna mod paling tepat yang tersedia tanpa crash."
                textSize = 11f
                setTextColor(uiTheme.warnText)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = roundedBg(uiTheme.warnBg, 10f)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }

        // Test Notification button (Part A)
        val testItemBtn = Button(this).apply {
            text = "Test Notification"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            applyAccentButtonTheme(this, uiTheme, uiTheme.controlRadiusDp)
            setOnClickListener {
                if (!PlannerNotificationScheduler.hasNotificationPermission(this@WidgetSettingsActivity)) {
                    showThemedSnackbar("Notifikasi belum dibenarkan. Buka Tetapan Android atau hidupkan toggle dahulu.")
                    return@setOnClickListener
                }
                val ok = PlannerNotificationScheduler.sendTestNotification(this@WidgetSettingsActivity)
                showThemedSnackbar(
                    if (ok) "Test Notification Planner dihantar."
                    else "Gagal menghantar notifikasi ujian."
                )
            }
        }
        card.addView(testItemBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ).apply { bottomMargin = dp(8) })

        // Test Ringkasan Pagi button (Part B)
        val testMorningBtn = Button(this).apply {
            text = "Test Ringkasan Pagi"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiTheme.textPrimary)
            background = roundedBg(uiTheme.surfaceVariant, uiTheme.controlRadiusDp, uiTheme.border)
            setOnClickListener {
                if (!PlannerNotificationScheduler.hasNotificationPermission(this@WidgetSettingsActivity)) {
                    showThemedSnackbar("Notifikasi belum dibenarkan. Buka Tetapan Android atau hidupkan toggle dahulu.")
                    return@setOnClickListener
                }
                CoroutineScope(Dispatchers.IO).launch {
                    val ok = PlannerNotificationScheduler.postMorningSummary(
                        context = this@WidgetSettingsActivity,
                        isTest = true
                    )
                    runOnUiThread {
                        showThemedSnackbar(
                            if (ok) "Test Ringkasan Pagi dihantar dengan data hari ini."
                            else "Gagal menghantar ringkasan pagi ujian."
                        )
                    }
                }
            }
        }
        card.addView(testMorningBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ))
    }

    private fun saveLocation(stateCode: String, zoneCode: String) {
        WidgetLocationStore.write(this, stateCode, zoneCode)
        WidgetRefreshManager.triggerImmediateRefresh(this)
        pushWidgetsUpdateNow()
        rescheduleAzanAsync()
        reschedulePlannerNotifAsync()
        showThemedSnackbar("Lokasi widget & azan dikemas kini: $stateCode · $zoneCode")
    }

    private fun pinWidgetOrShowGuide(receiverClass: Class<*>, label: String) {
        val mgr = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, receiverClass)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mgr != null && mgr.isRequestPinAppWidgetSupported) {
            val ok = mgr.requestPinAppWidget(provider, null, null)
            if (ok) return
        }
        val dialogTheme = if (uiTheme.isDark) {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        }
        val dialog = AlertDialog.Builder(this, dialogTheme)
            .setTitle("Tambah Widget Secara Manual")
            .setMessage(
                "Launcher anda tidak menyokong pin widget automatik.\n\n" +
                    "1. Tekan lama ruang kosong pada skrin utama.\n" +
                    "2. Pilih 'Widget'.\n" +
                    "3. Cari 'KALENDAR MALAYSIA' dan seret '$label' ke skrin utama."
            )
            .setPositiveButton("Faham", null)
            .create()
        dialog.show()
        styleAlertDialog(dialog)
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(uiTheme.surface, uiTheme.cardRadiusDp, uiTheme.border)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun cardLp(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(12) }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiTheme.textPrimary)
    }

    private fun fieldLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(uiTheme.textSecondary)
    }

    companion object {
        const val EXTRA_SCROLL_TO = "scroll_to"
        const val PWA_URL = "https://aminjerr.github.io/Calendar/"
        private const val REQ_PLANNER_NOTIF_PERM = 9104
    }
}
