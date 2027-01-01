package my.kalendarmalaysia.app

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import android.widget.Toast
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.azan.AzanOnboardingActivity
import my.kalendarmalaysia.app.azan.AzanPlaybackService
import my.kalendarmalaysia.app.azan.AzanSettingsStore
import my.kalendarmalaysia.app.widget.DailyWidgetReceiver
import my.kalendarmalaysia.app.widget.HolidayWidgetReceiver
import my.kalendarmalaysia.app.widget.MonthWidgetReceiver
import my.kalendarmalaysia.app.widget.PlannerWidgetReceiver
import my.kalendarmalaysia.app.widget.PrayerNotificationScheduler
import my.kalendarmalaysia.app.widget.PrayerWidgetReceiver
import my.kalendarmalaysia.app.widget.ResolvedWidgetTheme
import my.kalendarmalaysia.app.widget.WidgetAppearanceStore
import my.kalendarmalaysia.app.widget.WidgetLocationStore
import my.kalendarmalaysia.app.widget.WidgetRefreshManager
import my.kalendarmalaysia.app.widget.WidgetThemeDrawables
import my.kalendarmalaysia.app.widget.WidgetThemeResolver

/**
 * Companion APK native settings screen.
 * Handles deep link: kalendarwidget://settings
 * Global appearance controls share WidgetThemeResolver with all 5 Glance widgets.
 */
class WidgetSettingsActivity : Activity() {
    private val modeButtons = mutableMapOf<String, Button>()
    private val bgPresetViews = mutableMapOf<String, View>()
    private val accentPresetViews = mutableMapOf<String, View>()
    private lateinit var customBgChip: LinearLayout
    private lateinit var customBgSwatch: View
    private lateinit var customStatusText: TextView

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

    private val debounceHandler = Handler(Looper.getMainLooper())
    private var pendingWidgetUpdate: Runnable? = null

    private var uiDark = true
    private var uiInk = Color.WHITE
    private var uiMuted = Color.parseColor("#A7B8D6")
    private var uiCardBg = Color.parseColor("#16233B")
    private var uiBorder = Color.parseColor("#2A3D5F")
    private val accentBlue = Color.parseColor("#1D6FF2")

    private var azanBannerView: View? = null
    private var azanCardHost: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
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
    }

    override fun onDestroy() {
        pendingWidgetUpdate?.let { debounceHandler.removeCallbacks(it) }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (WidgetAppearanceStore.readMode(this) == WidgetAppearanceStore.MODE_AUTO) {
            pushWidgetsUpdateNow()
        }
        buildUi()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun roundedBg(fill: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(radiusDp.toFloat())
            setColor(fill)
            if (stroke != null) setStroke(dp(strokeDp).coerceAtLeast(1), stroke)
        }

    private fun circleDrawable(fill: Int, stroke: Int, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(strokeDp).coerceAtLeast(1), stroke)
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

    private fun buildUi() {
        uiDark = WidgetAppearanceStore.isSystemDark(this)
        val bg = if (uiDark) Color.parseColor("#0B1426") else Color.parseColor("#EEF3FA")
        window.statusBarColor = bg
        window.navigationBarColor = bg
        WindowCompat.getInsetsController(window, window.decorView)?.apply {
            isAppearanceLightStatusBars = !uiDark
            isAppearanceLightNavigationBars = !uiDark
        }
        uiCardBg = if (uiDark) Color.parseColor("#16233B") else Color.WHITE
        uiInk = if (uiDark) Color.WHITE else Color.parseColor("#0B1F4A")
        uiMuted = if (uiDark) Color.parseColor("#A7B8D6") else Color.parseColor("#4F6489")
        uiBorder = if (uiDark) Color.parseColor("#2A3D5F") else Color.parseColor("#D5E0F0")
        val gold = Color.parseColor("#FFC94D")

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), dp(28))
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
            setTextColor(uiInk)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = roundedBg(if (uiDark) Color.parseColor("#203252") else Color.WHITE, 12, uiBorder)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)
        ))
        topNavRow.addView(TextView(this).apply {
            text = "KALENDAR MALAYSIA"
            textSize = 12f
            setTextColor(if (uiDark) gold else accentBlue)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            gravity = Gravity.END
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(topNavRow)

        root.addView(TextView(this).apply {
            text = "Tetapan Widget & Azan"
            textSize = 24f
            setTextColor(uiInk)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "Urus rupa widget skrin utama, waktu solat, notifikasi azan dan kebenaran sistem terus dalam aplikasi."
            textSize = 13f
            setTextColor(uiMuted)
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
        val modeCard = makeCard(uiCardBg, uiBorder)
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(sectionTitle("Mod Kaca Widget", uiInk), LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        customStatusText = TextView(this).apply {
            text = "Tersuai"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (uiDark) gold else accentBlue)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = roundedBg(if (uiDark) Color.parseColor("#243454") else Color.parseColor("#E6EEF9"), 8)
            visibility = View.GONE
        }
        titleRow.addView(customStatusText)
        modeCard.addView(titleRow)

        modeCard.addView(TextView(this).apply {
            text = "Auto mengikut mod gelap telefon. Semua tetapan terpakai pada semua widget."
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(0, dp(2), 0, dp(10))
        })

        // Segmented Auto | Cerah | Gelap
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#E6EEF9"), 14)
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
                    Toast.makeText(this@WidgetSettingsActivity, "Mod kaca: $label", Toast.LENGTH_SHORT).show()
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
        alphaHeader.addView(fieldLabel("Kelegapan latar", uiMuted).apply {
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        alphaValueText = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiInk)
        }
        alphaHeader.addView(alphaValueText)
        modeCard.addView(alphaHeader)

        val currentAlpha = WidgetAppearanceStore.readBgAlpha(this)
        alphaSeek = SeekBar(this).apply {
            max = WidgetAppearanceStore.MAX_ALPHA - WidgetAppearanceStore.MIN_ALPHA
            progress = currentAlpha - WidgetAppearanceStore.MIN_ALPHA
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
        modeCard.addView(fieldLabel("Warna latar", uiMuted).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(6))
        })
        modeCard.addView(buildBgPresetRow())

        // Accent color presets
        modeCard.addView(fieldLabel("Warna aksen", uiMuted).apply {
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
            setTextColor(uiInk)
            background = roundedBg(if (uiDark) Color.parseColor("#203252") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setOnClickListener {
                WidgetAppearanceStore.resetAll(this@WidgetSettingsActivity)
                alphaSeek.progress = WidgetAppearanceStore.DEFAULT_ALPHA - WidgetAppearanceStore.MIN_ALPHA
                refreshAppearanceUi()
                pushWidgetsUpdateNow()
                Toast.makeText(this@WidgetSettingsActivity, "Rupa widget dipulihkan ke asal", Toast.LENGTH_SHORT).show()
            }
        }
        modeCard.addView(resetBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ).apply { topMargin = dp(14) })

        root.addView(modeCard, cardLp())

        // ---------------- Card 2: Negeri & Zon Waktu Solat ----------------
        val locCard = makeCard(uiCardBg, uiBorder)
        locCard.addView(sectionTitle("Negeri & Zon Waktu Solat", uiInk))
        locCard.addView(TextView(this).apply {
            text = "Disimpan dalam APK untuk cuti negeri, kumpulan sekolah dan waktu solat JAKIM widget."
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(0, dp(2), 0, dp(10))
        })

        locCard.addView(fieldLabel("Negeri / Wilayah", uiMuted))
        stateSpinner = Spinner(this).apply {
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setPopupBackgroundDrawable(roundedBg(uiCardBg, 12, uiBorder))
        }
        locCard.addView(stateSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })

        locCard.addView(fieldLabel("Zon Waktu Solat JAKIM", uiMuted).apply {
            setPadding(0, dp(10), 0, 0)
        })
        zoneSpinner = Spinner(this).apply {
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setPopupBackgroundDrawable(roundedBg(uiCardBg, 12, uiBorder))
        }
        locCard.addView(zoneSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })

        setupLocationSpinners()
        root.addView(locCard, cardLp())

        // ---------------- Card 2B: Notifikasi Azan ----------------
        val azanHost = makeCard(uiCardBg, uiBorder)
        azanCardHost = azanHost
        rebuildAzanCardContent()
        root.addView(azanHost, cardLp())

        // ---------------- Card 3: Tambah Widget ----------------
        val addCard = makeCard(uiCardBg, uiBorder)
        addCard.addView(sectionTitle("Tambah Widget ke Skrin Utama", uiInk))
        addCard.addView(TextView(this).apply {
            text = "Ketik untuk pin widget terus jika launcher anda menyokongnya."
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(0, dp(2), 0, dp(10))
        })
        val widgetDefs = listOf(
            "Kalendar Harian" to DailyWidgetReceiver::class.java,
            "Waktu Solat" to PrayerWidgetReceiver::class.java,
            "Kalendar Bulanan" to MonthWidgetReceiver::class.java,
            "Cuti Akan Datang" to HolidayWidgetReceiver::class.java,
            "Perancang Harian" to PlannerWidgetReceiver::class.java
        )
        widgetDefs.forEach { (label, cls) ->
            val btn = Button(this).apply {
                text = "+  Tambah Widget: $label"
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setTextColor(uiInk)
                background = roundedBg(
                    if (uiDark) Color.parseColor("#203252") else Color.parseColor("#F1F5FC"),
                    12,
                    uiBorder
                )
                setOnClickListener { pinWidgetOrShowGuide(cls, label) }
            }
            addCard.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
            ).apply { bottomMargin = dp(8) })
        }
        root.addView(addCard, cardLp())

        // ---------------- Card 4: Tentang / Lesen Audio ----------------
        val creditsCard = makeCard(uiCardBg, uiBorder)
        creditsCard.addView(sectionTitle("Tentang & Lesen Audio", uiInk))
        creditsCard.addView(TextView(this).apply {
            text = "• Beautiful adhan oleh Adam-synagda, Wikimedia Commons, CC0.\n" +
                "• Azan Subuh oleh Besim Azemi, Islamic Center Malmö, CC BY 3.0."
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(0, dp(4), 0, dp(8))
        })
        creditsCard.addView(TextView(this).apply {
            text = "Versi Web (pilihan): aminjerr.github.io/Calendar ↗"
            textSize = 12f
            setTextColor(if (uiDark) Color.parseColor("#8AB4F8") else accentBlue)
            setPadding(0, dp(2), 0, dp(2))
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PWA_URL)))
                } catch (_: Exception) {
                    Toast.makeText(
                        this@WidgetSettingsActivity,
                        "Tidak dapat membuka pelayar.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })
        root.addView(creditsCard, cardLp())

        scroll.addView(root)
        setContentView(scroll)

        refreshAppearanceUi()

        val scrollTarget = when (intent?.getStringExtra(EXTRA_SCROLL_TO)) {
            "azan" -> azanHost
            "location" -> locCard
            "add_widget" -> addCard
            "licenses" -> creditsCard
            else -> null
        }
        if (scrollTarget != null) {
            scroll.post { scroll.smoothScrollTo(0, (scrollTarget.top - dp(12)).coerceAtLeast(0)) }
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

        // Wallpaper test switch
        val wpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        wpRow.addView(TextView(this).apply {
            text = "Latar contoh:"
            textSize = 11f
            setTextColor(uiMuted)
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
        val activeBg = if (uiDark) accentBlue else Color.parseColor("#0B2A6B")
        val idleBg = if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#E6EEF9")
        previewBgDarkBtn.background = roundedBg(if (!previewOnLightWallpaper) activeBg else idleBg, 8)
        previewBgDarkBtn.setTextColor(if (!previewOnLightWallpaper) Color.WHITE else uiMuted)
        previewBgLightBtn.background = roundedBg(if (previewOnLightWallpaper) activeBg else idleBg, 8)
        previewBgLightBtn.setTextColor(if (previewOnLightWallpaper) Color.WHITE else uiMuted)

        val wpColors = if (previewOnLightWallpaper) {
            intArrayOf(Color.parseColor("#DCEEFF"), Color.parseColor("#F5EFE6"), Color.parseColor("#D4E7DA"))
        } else {
            intArrayOf(Color.parseColor("#09162D"), Color.parseColor("#1D335D"), Color.parseColor("#0E2936"))
        }
        previewStage.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, wpColors).apply {
            cornerRadius = dpf(16f)
        }
    }

    private fun buildBgPresetRow(): HorizontalScrollView {
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bgPresetViews.clear()
        WidgetAppearanceStore.BG_PRESETS.forEach { preset ->
            val chip = makeColorChip(preset.label, preset.colorInt) {
                WidgetAppearanceStore.writeBgColor(this, preset.hex, uiDark)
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
                background = circleDrawable(Color.parseColor("#6D28D9"), uiBorder)
            }
            addView(customBgSwatch, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) })
            addView(TextView(this@WidgetSettingsActivity).apply {
                text = "Tersuai"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiInk)
            })
            setOnClickListener { openCustomColorDialog() }
        }
        row.addView(customBgChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.addView(row)
        return scroll
    }

    private fun buildAccentPresetRow(): HorizontalScrollView {
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        accentPresetViews.clear()
        WidgetAppearanceStore.ACCENT_PRESETS.forEach { preset ->
            val chip = makeColorChip(preset.label, preset.colorInt) {
                WidgetAppearanceStore.writeAccentColor(this, preset.hex)
                refreshAppearanceUi()
                pushWidgetsUpdateNow()
            }
            accentPresetViews[preset.hex.uppercase()] = chip
            row.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
        scroll.addView(row)
        return scroll
    }

    private fun makeColorChip(label: String, swatchColor: Int, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(12), dp(7))
            addView(View(this@WidgetSettingsActivity).apply {
                background = circleDrawable(swatchColor, uiBorder)
            }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) })
            addView(TextView(this@WidgetSettingsActivity).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiInk)
            })
            setOnClickListener { onClick() }
        }

    private fun openCustomColorDialog() {
        val currentHex = WidgetAppearanceStore.readBgColorHex(this) ?: "#0B2A6B"
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(6))
        }
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val swatch = View(this).apply {
            background = roundedBg(Color.parseColor(currentHex), 10, uiBorder)
        }
        val helper = TextView(this).apply {
            text = "Masukkan kod hex (#RRGGBB)"
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(dp(10), 0, 0, 0)
        }
        swatchRow.addView(swatch, LinearLayout.LayoutParams(dp(36), dp(36)))
        swatchRow.addView(helper)
        wrap.addView(swatchRow)

        val input = EditText(this).apply {
            setText(currentHex)
            hint = "#0B2A6B"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setSelection(text.length)
        }
        val errorText = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#EF4444"))
            setPadding(0, dp(4), 0, 0)
            visibility = View.GONE
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val parsed = WidgetAppearanceStore.parseColorOrNull(s?.toString())
                if (parsed != null) {
                    swatch.background = roundedBg(parsed, 10, uiBorder)
                    errorText.visibility = View.GONE
                } else {
                    errorText.text = "Format tidak sah. Contoh: #1E3A8A"
                    errorText.visibility = View.VISIBLE
                }
            }
        })
        wrap.addView(input)
        wrap.addView(errorText)

        AlertDialog.Builder(this)
            .setTitle("Warna Latar Tersuai")
            .setView(wrap)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Guna") { _, _ ->
                val norm = WidgetAppearanceStore.normalizeHex(input.text?.toString())
                if (norm != null) {
                    WidgetAppearanceStore.writeBgColor(this, norm, uiDark)
                    refreshAppearanceUi()
                    pushWidgetsUpdateNow()
                } else {
                    Toast.makeText(this, "Kod hex tidak sah.", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun refreshAppearanceUi() {
        val mode = WidgetAppearanceStore.readMode(this)
        val alpha = WidgetAppearanceStore.readBgAlpha(this)
        val bgHex = WidgetAppearanceStore.readBgColorHex(this)?.uppercase()
        val accentHex = WidgetAppearanceStore.readAccentHex(this).uppercase()

        alphaValueText.text = "$alpha%"
        customStatusText.visibility = if (mode == WidgetAppearanceStore.MODE_CUSTOM) View.VISIBLE else View.GONE

        modeButtons.forEach { (key, btn) ->
            val on = key == mode
            btn.background = if (on) {
                roundedBg(if (uiDark) accentBlue else Color.WHITE, 10)
            } else {
                roundedBg(Color.TRANSPARENT, 10)
            }
            btn.setTextColor(
                when {
                    on && uiDark -> Color.WHITE
                    on && !uiDark -> Color.parseColor("#0B1F4A")
                    else -> uiMuted
                }
            )
        }

        val resolved = WidgetThemeResolver.resolve(this)
        val activeBgHex = bgHex ?: String.format("#%06X", 0xFFFFFF and resolved.bgBaseColorInt)
        val isPresetBg = WidgetAppearanceStore.BG_PRESETS.any { it.hex.equals(activeBgHex, ignoreCase = true) }

        bgPresetViews.forEach { (hex, view) ->
            val selected = hex.equals(activeBgHex, ignoreCase = true) &&
                (mode == WidgetAppearanceStore.MODE_CUSTOM || bgHex == null)
            view.background = roundedBg(
                if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"),
                12,
                if (selected) accentBlue else uiBorder,
                if (selected) 2 else 1
            )
        }

        val customSelected = mode == WidgetAppearanceStore.MODE_CUSTOM && !isPresetBg
        customBgSwatch.background = circleDrawable(
            if (customSelected) resolved.bgBaseColorInt else Color.parseColor("#6D28D9"),
            uiBorder
        )
        customBgChip.background = roundedBg(
            if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"),
            12,
            if (customSelected) accentBlue else uiBorder,
            if (customSelected) 2 else 1
        )

        accentPresetViews.forEach { (hex, view) ->
            val selected = hex.equals(accentHex, ignoreCase = true)
            view.background = roundedBg(
                if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"),
                12,
                if (selected) accentBlue else uiBorder,
                if (selected) 2 else 1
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
                tv.setTextColor(uiInk)
                tv.textSize = 13f
                tv.setPadding(dp(12), dp(10), dp(12), dp(10))
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (super.getDropDownView(position, convertView, parent) as TextView)
                tv.setTextColor(uiInk)
                tv.setBackgroundColor(uiCardBg)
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
        background = roundedBg(if (uiDark) Color.parseColor("#1D335D") else Color.parseColor("#E3EEFF"), 16, accentBlue)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(TextView(this@WidgetSettingsActivity).apply {
            text = "Baru: Notifikasi Azan"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiInk)
        })
        addView(TextView(this@WidgetSettingsActivity).apply {
            text = "Dengar panggilan azan dan popup skrin penuh bila masuk waktu solat."
            textSize = 12f
            setTextColor(uiMuted)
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
            setTextColor(Color.WHITE)
            background = roundedBg(accentBlue, 10)
            setOnClickListener {
                startActivity(Intent(this@WidgetSettingsActivity, AzanOnboardingActivity::class.java).apply {
                    putExtra(AzanOnboardingActivity.EXTRA_START_AT_PERMISSIONS, true)
                })
            }
        }
        val later = Button(this@WidgetSettingsActivity).apply {
            text = "Nanti"
            isAllCaps = false
            textSize = 12f
            setTextColor(uiInk)
            background = roundedBg(if (uiDark) Color.parseColor("#243454") else Color.WHITE, 10, uiBorder)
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
        head.addView(sectionTitle("Notifikasi Azan", uiInk), LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        head.addView(Switch(this).apply {
            isChecked = enabled
            setOnCheckedChangeListener { _, isChecked ->
                AzanSettingsStore.setEnabled(this@WidgetSettingsActivity, isChecked)
                if (isChecked && missing.isNotEmpty()) {
                    Toast.makeText(
                        this@WidgetSettingsActivity,
                        "Lengkapkan kebenaran supaya azan berfungsi tepat.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                rescheduleAzanAsync()
            }
        })
        card.addView(head)

        // 9. Scheduled next prayer time
        card.addView(TextView(this).apply {
            text = when {
                !enabled -> "Azan dimatikan."
                nextLabel != null -> nextLabel
                else -> "Seterusnya: belum dijadualkan"
            }
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (enabled && nextLabel != null) accentBlue else uiMuted)
            setPadding(0, dp(2), 0, dp(8))
        })

        // 10. Sync/cache error or incomplete permission warning
        if (syncErr != null) {
            card.addView(TextView(this).apply {
                text = "Amaran cache: $syncErr"
                textSize = 11f
                setTextColor(Color.parseColor("#EF4444"))
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(Color.parseColor("#1EEF4444"), 10)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
        if (enabled && missing.isNotEmpty()) {
            card.addView(TextView(this).apply {
                text = "Amaran: " + missing.joinToString(" · ")
                textSize = 11f
                setTextColor(Color.parseColor("#D97706"))
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(Color.parseColor("#22D97706"), 10)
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
                setTextColor(if (ok) Color.parseColor("#16A34A") else uiMuted)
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
            card.addView(Button(this).apply {
                text = "Sambung setup kebenaran"
                isAllCaps = false
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = roundedBg(accentBlue, 10)
                setOnClickListener {
                    startActivity(Intent(this@WidgetSettingsActivity, AzanOnboardingActivity::class.java).apply {
                        putExtra(AzanOnboardingActivity.EXTRA_START_AT_PERMISSIONS, true)
                    })
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
            ).apply { bottomMargin = dp(10) })
        }

        // 4. Individual prayer toggles
        card.addView(fieldLabel("Waktu solat aktif", uiMuted).apply {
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
                setTextColor(uiInk)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Switch(this).apply {
                isChecked = AzanSettingsStore.isPrayerEnabled(this@WidgetSettingsActivity, key)
                setOnCheckedChangeListener { _, isChecked ->
                    AzanSettingsStore.setPrayerEnabled(this@WidgetSettingsActivity, key, isChecked)
                    rescheduleAzanAsync()
                }
            })
            card.addView(row)
        }

        // 5. Sound mode
        card.addView(fieldLabel("Bunyi azan", uiMuted).apply {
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
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setPopupBackgroundDrawable(roundedBg(uiCardBg, 12, uiBorder))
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
        card.addView(fieldLabel("Paparan azan", uiMuted).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(4))
        })
        val displayOptions = listOf(
            AzanSettingsStore.DISPLAY_FULLSCREEN to "Skrin penuh macam alarm",
            AzanSettingsStore.DISPLAY_NOTIFICATION to "Notifikasi biasa"
        )
        val displaySpinner = Spinner(this).apply {
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setPopupBackgroundDrawable(roundedBg(uiCardBg, 12, uiBorder))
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
            setTextColor(uiInk)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        vibRow.addView(Switch(this).apply {
            isChecked = AzanSettingsStore.isVibrateEnabled(this@WidgetSettingsActivity)
            setOnCheckedChangeListener { _, isChecked ->
                AzanSettingsStore.setVibrateEnabled(this@WidgetSettingsActivity, isChecked)
            }
        })
        card.addView(vibRow)

        // Audio status info
        card.addView(TextView(this).apply {
            text = AzanSettingsStore.audioStatusSummary(this@WidgetSettingsActivity)
            textSize = 11f
            setTextColor(uiMuted)
            setPadding(0, dp(2), 0, dp(8))
        })

        // 8. Uji azan (uses exact same service + notification + popup + audio path)
        card.addView(Button(this).apply {
            text = "Uji azan"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = roundedBg(accentBlue, 12)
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
        }, LinearLayout.LayoutParams(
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
            setTextColor(uiInk)
            background = roundedBg(if (uiDark) Color.parseColor("#203252") else Color.parseColor("#F1F5FC"), 10, uiBorder)
            setOnClickListener {
                try {
                    startActivity(AzanSettingsStore.batteryOptimizationSettingsIntent(this@WidgetSettingsActivity))
                } catch (_: Exception) {
                    Toast.makeText(this@WidgetSettingsActivity, "Tidak dapat membuka tetapan bateri.", Toast.LENGTH_SHORT).show()
                }
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
        ))
    }

    private fun saveLocation(stateCode: String, zoneCode: String) {
        WidgetLocationStore.write(this, stateCode, zoneCode)
        WidgetRefreshManager.triggerImmediateRefresh(this)
        pushWidgetsUpdateNow()
        rescheduleAzanAsync()
        Toast.makeText(
            this,
            "Lokasi widget & azan dikemas kini: $stateCode · $zoneCode",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun pinWidgetOrShowGuide(receiverClass: Class<*>, label: String) {
        val mgr = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, receiverClass)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mgr != null && mgr.isRequestPinAppWidgetSupported) {
            val ok = mgr.requestPinAppWidget(provider, null, null)
            if (ok) return
        }
        AlertDialog.Builder(this)
            .setTitle("Tambah Widget Secara Manual")
            .setMessage(
                "Launcher anda tidak menyokong pin widget automatik.\n\n" +
                    "1. Tekan lama ruang kosong pada skrin utama.\n" +
                    "2. Pilih 'Widget'.\n" +
                    "3. Cari 'KALENDAR MALAYSIA' dan seret '$label' ke skrin utama."
            )
            .setPositiveButton("Faham", null)
            .show()
    }

    private fun makeCard(bg: Int, border: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(bg, 18, border)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun cardLp(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(12) }

    private fun sectionTitle(text: String, color: Int): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(color)
    }

    private fun fieldLabel(text: String, color: Int): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(color)
    }

    companion object {
        const val EXTRA_SCROLL_TO = "scroll_to"
        const val PWA_URL = "https://aminjerr.github.io/Calendar/"
    }
}
