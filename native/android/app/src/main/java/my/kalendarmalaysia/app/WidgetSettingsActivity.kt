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
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.widget.DailyWidgetReceiver
import my.kalendarmalaysia.app.widget.GlassModeStore
import my.kalendarmalaysia.app.widget.HolidayWidgetReceiver
import my.kalendarmalaysia.app.widget.MonthWidgetReceiver
import my.kalendarmalaysia.app.widget.PlannerWidgetReceiver
import my.kalendarmalaysia.app.widget.PrayerWidgetReceiver
import my.kalendarmalaysia.app.widget.WidgetLocationStore
import my.kalendarmalaysia.app.widget.WidgetRefreshManager

/**
 * Companion APK native settings screen.
 * Handles deep link: kalendarwidget://settings
 * Controls:
 *  - Mod kaca widget (Auto / Cerah / Gelap) stored in SharedPreferences("glass_mode")
 *  - Negeri & Zon Waktu Solat JAKIM stored in SharedPreferences (independent of PWA localStorage)
 *  - Tambah widget (requestPinAppWidget with manual instructions fallback)
 *  - Buka PWA button
 */
class WidgetSettingsActivity : Activity() {
    private val modeButtons = mutableMapOf<String, Button>()
    private lateinit var stateSpinner: Spinner
    private lateinit var zoneSpinner: Spinner
    private var suppressSpinnerEvents = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (GlassModeStore.read(this) == GlassModeStore.MODE_AUTO) {
            CoroutineScope(Dispatchers.IO).launch {
                WidgetRefreshManager.updateAll(this@WidgetSettingsActivity)
            }
        }
        buildUi()
    }

    private fun isSystemDark(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(fill: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(strokeDp), stroke)
        }

    private fun buildUi() {
        val dark = isSystemDark()
        val bg = if (dark) Color.parseColor("#0B1426") else Color.parseColor("#EEF3FA")
        val cardBg = if (dark) Color.parseColor("#16233B") else Color.WHITE
        val ink = if (dark) Color.WHITE else Color.parseColor("#0B1F4A")
        val muted = if (dark) Color.parseColor("#A7B8D6") else Color.parseColor("#4F6489")
        val border = if (dark) Color.parseColor("#2A3D5F") else Color.parseColor("#D5E0F0")
        val accentBlue = Color.parseColor("#1D6FF2")
        val gold = Color.parseColor("#FFC94D")

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), dp(28))
        }

        // Header
        root.addView(TextView(this).apply {
            text = "KALENDAR MALAYSIA"
            textSize = 12f
            setTextColor(if (dark) gold else accentBlue)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        })
        root.addView(TextView(this).apply {
            text = "Tetapan Widget"
            textSize = 24f
            setTextColor(ink)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "Urus rupa dan lokasi widget skrin utama secara terus dalam app companion ini."
            textSize = 13f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(16))
        })

        // Card 1: Mod kaca
        val modeCard = makeCard(cardBg, border)
        modeCard.addView(sectionTitle("Mod Kaca Widget", ink))
        modeCard.addView(TextView(this).apply {
            text = "Auto mengikut mod gelap telefon. Perubahan mengemas kini semua widget serta-merta."
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(10))
        })
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(if (dark) Color.parseColor("#0F1B30") else Color.parseColor("#E6EEF9"), 14)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        modeButtons.clear()
        val modes = listOf(
            GlassModeStore.MODE_AUTO to "Auto",
            GlassModeStore.MODE_LIGHT to "Cerah",
            GlassModeStore.MODE_DARK to "Gelap"
        )
        modes.forEach { (key, label) ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                minHeight = dp(44)
                setOnClickListener {
                    val saved = GlassModeStore.write(this@WidgetSettingsActivity, key)
                    updateModeButtons(saved, dark, accentBlue, muted)
                    CoroutineScope(Dispatchers.IO).launch {
                        WidgetRefreshManager.updateAll(this@WidgetSettingsActivity)
                    }
                    Toast.makeText(
                        this@WidgetSettingsActivity,
                        "Mod kaca widget: $label",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            modeButtons[key] = btn
            seg.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        modeCard.addView(seg)
        updateModeButtons(GlassModeStore.read(this), dark, accentBlue, muted)
        modeCard.addView(TextView(this).apply {
            text = "Nota: Widget Android menggunakan drawable XML separa lutsinar (bukan blur latar masa-nyata)."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(8), 0, 0)
        })
        root.addView(modeCard, cardLp())

        // Card 2: Lokasi Negeri & Zon Solat (standalone, no PWA localStorage needed)
        val locCard = makeCard(cardBg, border)
        locCard.addView(sectionTitle("Negeri & Zon Waktu Solat", ink))
        locCard.addView(TextView(this).apply {
            text = "Disimpan dalam APK untuk cuti negeri, kumpulan sekolah dan waktu solat JAKIM widget."
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(10))
        })

        locCard.addView(fieldLabel("Negeri / Wilayah", muted))
        stateSpinner = Spinner(this)
        locCard.addView(stateSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ))

        locCard.addView(fieldLabel("Zon Waktu Solat JAKIM", muted).apply {
            setPadding(0, dp(8), 0, dp(2))
        })
        zoneSpinner = Spinner(this)
        locCard.addView(zoneSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ))

        setupLocationSpinners()
        root.addView(locCard, cardLp())

        // Card 3: Tambah Widget (requestPinAppWidget + manual fallback)
        val addCard = makeCard(cardBg, border)
        addCard.addView(sectionTitle("Tambah Widget ke Skrin Utama", ink))
        addCard.addView(TextView(this).apply {
            text = "Ketik untuk pin widget terus jika launcher anda menyokongnya."
            textSize = 12f
            setTextColor(muted)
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
                setTextColor(ink)
                background = roundedBg(
                    if (dark) Color.parseColor("#203252") else Color.parseColor("#F1F5FC"),
                    12,
                    border
                )
                setOnClickListener { pinWidgetOrShowGuide(cls, label) }
            }
            addCard.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
            ).apply { bottomMargin = dp(8) })
        }
        root.addView(addCard, cardLp())

        // Button: Buka PWA
        val openPwa = Button(this).apply {
            text = "Buka PWA Kalendar Malaysia"
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = roundedBg(accentBlue, 14)
            setOnClickListener {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PWA_URL))
                try {
                    startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(
                        this@WidgetSettingsActivity,
                        "Tidak dapat membuka pelayar untuk PWA.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        root.addView(openPwa, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(6) })

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun updateModeButtons(active: String, dark: Boolean, accentBlue: Int, muted: Int) {
        modeButtons.forEach { (key, btn) ->
            val on = key == active
            btn.background = if (on) {
                roundedBg(if (dark) accentBlue else Color.WHITE, 10)
            } else {
                roundedBg(Color.TRANSPARENT, 10)
            }
            btn.setTextColor(
                when {
                    on && dark -> Color.WHITE
                    on && !dark -> Color.parseColor("#0B1F4A")
                    else -> muted
                }
            )
        }
    }

    private fun setupLocationSpinners() {
        val currentState = WidgetLocationStore.readState(this)
        val currentZone = WidgetLocationStore.readZone(this)

        val stateLabels = WidgetLocationStore.STATES.map { "${it.nameMs} (${it.code})" }
        stateSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, stateLabels)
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
        zoneSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        val zIdx = zones.indexOfFirst { it.code == selectedZoneCode }.coerceAtLeast(0)
        zoneSpinner.setSelection(zIdx)
    }

    private fun saveLocation(stateCode: String, zoneCode: String) {
        WidgetLocationStore.write(this, stateCode, zoneCode)
        WidgetRefreshManager.triggerImmediateRefresh(this)
        CoroutineScope(Dispatchers.IO).launch {
            WidgetRefreshManager.updateAll(this@WidgetSettingsActivity)
        }
        Toast.makeText(
            this,
            "Lokasi widget dikemas kini: $stateCode · $zoneCode",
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
        const val PWA_URL = "https://aminjerr.github.io/kalendar-malaysia-widgets/"
    }
}
