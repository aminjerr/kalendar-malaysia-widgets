package my.kalendarmalaysia.app.azan

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.MainActivity
import my.kalendarmalaysia.app.widget.PrayerNotificationScheduler
import my.kalendarmalaysia.app.widget.WidgetAppearanceStore
import my.kalendarmalaysia.app.widget.WidgetLocationStore
import my.kalendarmalaysia.app.widget.WidgetRefreshManager

/**
 * First-launch onboarding for fresh installs (and "Setup sekarang" flow from update banner).
 * Steps:
 *  - STEP_CHOICE: Widget + Azan vs Widget sahaja
 *  - STEP_PERMISSIONS: Dynamic permission checklist re-evaluated in onResume()
 *  - STEP_LOCATION_AND_TEST: Confirm Negeri/Zon JAKIM, Uji Azan or Langkau ujian
 */
class AzanOnboardingActivity : Activity() {
    private var currentStep = STEP_CHOICE
    private var uiDark = true
    private var uiInk = Color.WHITE
    private var uiMuted = Color.parseColor("#A7B8D6")
    private var uiCardBg = Color.parseColor("#16233B")
    private var uiBorder = Color.parseColor("#2A3D5F")
    private val accentBlue = Color.parseColor("#1D6FF2")
    private val gold = Color.parseColor("#FFC94D")
    private var suppressSpinner = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_START_AT_PERMISSIONS, false)) {
            AzanSettingsStore.applyDefaultAzanEnabled(this)
            currentStep = STEP_PERMISSIONS
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        // Automatically re-check permission status when returning from system settings
        if (currentStep == STEP_PERMISSIONS) {
            render()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF) {
            render()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun roundedBg(fill: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(radiusDp.toFloat())
            setColor(fill)
            if (stroke != null) setStroke(dp(1).coerceAtLeast(1), stroke)
        }

    private fun finishToApp() {
        CoroutineScope(Dispatchers.IO).launch {
            PrayerNotificationScheduler.reschedule(this@AzanOnboardingActivity)
        }
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("kalendar://calendar"), this, MainActivity::class.java).apply {
            setPackage(packageName)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
        finish()
    }

    private fun render() {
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

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(32))
        }

        root.addView(TextView(this).apply {
            text = "KALENDAR MALAYSIA"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(if (uiDark) gold else accentBlue)
        })

        when (currentStep) {
            STEP_CHOICE -> renderChoiceStep(root)
            STEP_PERMISSIONS -> renderPermissionsStep(root)
            STEP_LOCATION_AND_TEST -> renderLocationAndTestStep(root)
        }

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun renderChoiceStep(root: LinearLayout) {
        root.addView(titleText("Selamat Datang ke KALENDAR MALAYSIA"))
        root.addView(subtitleText("Pilih cara notifikasi waktu solat dan widget. Anda boleh ubah semula bila-bila masa dalam tab Tetapan."))

        val azanCard = makeCard().apply {
            addView(TextView(this@AzanOnboardingActivity).apply {
                text = "Widget + Azan"
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiInk)
            })
            addView(TextView(this@AzanOnboardingActivity).apply {
                text = "Pasang widget skrin utama serta terima panggilan azan dan popup skrin penuh bila masuk waktu solat."
                textSize = 13f
                setTextColor(uiMuted)
                setPadding(0, dp(4), 0, dp(12))
            })
            addView(primaryButton("Pilih Widget + Azan") {
                AzanSettingsStore.applyDefaultAzanEnabled(this@AzanOnboardingActivity)
                currentStep = STEP_PERMISSIONS
                render()
            })
        }
        root.addView(azanCard, cardLp())

        val widgetCard = makeCard().apply {
            addView(TextView(this@AzanOnboardingActivity).apply {
                text = "Widget sahaja"
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiInk)
            })
            addView(TextView(this@AzanOnboardingActivity).apply {
                text = "Guna widget skrin utama tanpa notifikasi azan. Tiada kebenaran azan akan diminta."
                textSize = 13f
                setTextColor(uiMuted)
                setPadding(0, dp(4), 0, dp(12))
            })
            addView(secondaryButton("Pilih Widget sahaja") {
                AzanSettingsStore.markWidgetOnlyChosen(this@AzanOnboardingActivity)
                finishToApp()
            })
        }
        root.addView(widgetCard, cardLp())
    }

    private fun renderPermissionsStep(root: LinearLayout) {
        root.addView(titleText("Persediaan Kebenaran Azan"))
        root.addView(subtitleText("Benarkan langkah di bawah supaya azan berbunyi tepat dan muncul atas skrin kunci."))

        // 1. Notifications (Android 13+ runtime dialog)
        if (AzanSettingsStore.requiresNotificationRuntimePermission()) {
            val granted = AzanSettingsStore.hasNotificationPermission(this)
            root.addView(permissionCard(
                stepLabel = "1. Notifikasi",
                desc = "Untuk memaparkan pemberitahuan apabila masuk waktu solat.",
                granted = granted
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }, cardLp())
        }

        // 2. Exact Alarm (Android 12+ system settings)
        if (AzanSettingsStore.requiresExactAlarmPermission()) {
            val granted = AzanSettingsStore.hasExactAlarmPermission(this)
            root.addView(permissionCard(
                stepLabel = if (AzanSettingsStore.requiresNotificationRuntimePermission()) "2. Alarm tepat" else "1. Alarm tepat",
                desc = "Supaya azan berbunyi tepat pada waktunya walaupun telefon sedang tidur.",
                granted = granted
            ) {
                try {
                    startActivity(AzanSettingsStore.exactAlarmSettingsIntent(this))
                } catch (_: Exception) {
                    Toast.makeText(this, "Tidak dapat membuka tetapan alarm tepat.", Toast.LENGTH_SHORT).show()
                }
            }, cardLp())
        }

        // 3. Full Screen Intent (Android 14+ system settings)
        if (AzanSettingsStore.requiresFullScreenIntentPermission()) {
            val granted = AzanSettingsStore.hasFullScreenIntentPermission(this)
            root.addView(permissionCard(
                stepLabel = "3. Popup skrin penuh",
                desc = "Supaya skrin azan muncul seperti alarm apabila telefon berkunci.",
                granted = granted
            ) {
                try {
                    startActivity(AzanSettingsStore.fullScreenIntentSettingsIntent(this))
                } catch (_: Exception) {
                    Toast.makeText(this, "Tidak dapat membuka tetapan skrin penuh.", Toast.LENGTH_SHORT).show()
                }
            }, cardLp())
        }

        val allOk = AzanSettingsStore.allRequiredPermissionsGranted(this)
        root.addView(primaryButton(if (allOk) "Teruskan" else "Teruskan ke pilihan zon") {
            currentStep = STEP_LOCATION_AND_TEST
            render()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(8) })

        root.addView(secondaryButton("Langkau dulu") {
            AzanSettingsStore.markOnboardingSkipped(this)
            finishToApp()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
        ).apply { topMargin = dp(8) })
    }

    private fun renderLocationAndTestStep(root: LinearLayout) {
        root.addView(titleText("Sahkan Negeri & Zon"))
        root.addView(subtitleText("Pilih secara manual untuk waktu solat JAKIM dan cuti negeri — tiada kebenaran lokasi diperlukan."))

        val locCard = makeCard()
        val stateSpinner = Spinner(this).apply {
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setPopupBackgroundDrawable(roundedBg(uiCardBg, 12, uiBorder))
        }
        val zoneSpinner = Spinner(this).apply {
            background = roundedBg(if (uiDark) Color.parseColor("#0F1B30") else Color.parseColor("#F1F5FC"), 12, uiBorder)
            setPopupBackgroundDrawable(roundedBg(uiCardBg, 12, uiBorder))
        }

        fun adapterFor(items: List<String>) =
            object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val tv = super.getView(position, convertView, parent) as TextView
                    tv.setTextColor(uiInk)
                    tv.setPadding(dp(12), dp(10), dp(12), dp(10))
                    return tv
                }
                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val tv = super.getDropDownView(position, convertView, parent) as TextView
                    tv.setTextColor(uiInk)
                    tv.setBackgroundColor(uiCardBg)
                    tv.setPadding(dp(14), dp(12), dp(14), dp(12))
                    return tv
                }
            }

        val currentState = WidgetLocationStore.readState(this)
        val currentZone = WidgetLocationStore.readZone(this)
        stateSpinner.adapter = adapterFor(WidgetLocationStore.STATES.map { "${it.nameMs} (${it.code})" })
        val sIdx = WidgetLocationStore.STATES.indexOfFirst { it.code == currentState }.coerceAtLeast(0)

        fun populateZones(stateCode: String, selectCode: String) {
            val zones = WidgetLocationStore.zonesForState(stateCode)
            zoneSpinner.adapter = adapterFor(zones.map { "${it.code} · ${it.name}" })
            val zIdx = zones.indexOfFirst { it.code == selectCode }.coerceAtLeast(0)
            zoneSpinner.setSelection(zIdx)
        }

        suppressSpinner = true
        stateSpinner.setSelection(sIdx)
        populateZones(WidgetLocationStore.STATES[sIdx].code, currentZone)
        suppressSpinner = false

        stateSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (suppressSpinner) return
                val st = WidgetLocationStore.STATES[pos]
                val zones = WidgetLocationStore.zonesForState(st.code)
                suppressSpinner = true
                populateZones(st.code, zones.first().code)
                suppressSpinner = false
                WidgetLocationStore.write(this@AzanOnboardingActivity, st.code, zones.first().code)
                WidgetRefreshManager.triggerImmediateRefresh(this@AzanOnboardingActivity)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        zoneSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (suppressSpinner) return
                val st = WidgetLocationStore.STATES[stateSpinner.selectedItemPosition]
                val zn = WidgetLocationStore.zonesForState(st.code).getOrNull(pos) ?: return
                WidgetLocationStore.write(this@AzanOnboardingActivity, st.code, zn.code)
                WidgetRefreshManager.triggerImmediateRefresh(this@AzanOnboardingActivity)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        locCard.addView(TextView(this).apply {
            text = "Negeri / Wilayah"
            textSize = 12f
            setTextColor(uiMuted)
        })
        locCard.addView(stateSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })
        locCard.addView(TextView(this).apply {
            text = "Zon Waktu Solat JAKIM"
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(0, dp(10), 0, 0)
        })
        locCard.addView(zoneSpinner, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })

        root.addView(locCard, cardLp())

        root.addView(primaryButton("Uji azan sekarang") {
            val zone = WidgetLocationStore.zoneByCode(WidgetLocationStore.readZone(this))
            AzanPlaybackService.startAzan(
                context = this,
                prayerKey = "asr",
                prayerName = "Asar",
                prayerTime = "16:42",
                zoneName = "${zone.code} · ${zone.name.substringBefore(",")}",
                isTest = true
            )
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(6) })

        root.addView(secondaryButton("Terus ke Kalendar") {
            finishToApp()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
        ).apply { topMargin = dp(10) })
    }

    private fun permissionCard(
        stepLabel: String,
        desc: String,
        granted: Boolean,
        onAllow: () -> Unit
    ): LinearLayout = makeCard().apply {
        val header = LinearLayout(this@AzanOnboardingActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this@AzanOnboardingActivity).apply {
            text = stepLabel
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiInk)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(this@AzanOnboardingActivity).apply {
            text = if (granted) "Siap" else "Belum"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (granted) Color.parseColor("#16A34A") else Color.parseColor("#D97706"))
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = roundedBg(
                if (granted) Color.parseColor("#2216A34A") else Color.parseColor("#22D97706"),
                8
            )
        })
        addView(header)
        addView(TextView(this@AzanOnboardingActivity).apply {
            text = desc
            textSize = 12f
            setTextColor(uiMuted)
            setPadding(0, dp(4), 0, if (granted) 0 else dp(10))
        })
        if (!granted) {
            addView(primaryButton("Benarkan", onAllow))
        }
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(uiCardBg, 18, uiBorder)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun cardLp() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(12) }

    private fun titleText(s: String) = TextView(this).apply {
        text = s
        textSize = 24f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiInk)
        setPadding(0, dp(4), 0, dp(6))
    }

    private fun subtitleText(s: String) = TextView(this).apply {
        text = s
        textSize = 13f
        setTextColor(uiMuted)
        setPadding(0, 0, 0, dp(16))
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        background = roundedBg(accentBlue, 12)
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiInk)
        background = roundedBg(if (uiDark) Color.parseColor("#203252") else Color.parseColor("#E6EEF9"), 12, uiBorder)
        setOnClickListener { onClick() }
    }

    companion object {
        const val EXTRA_START_AT_PERMISSIONS = "start_at_permissions"
        private const val STEP_CHOICE = 0
        private const val STEP_PERMISSIONS = 1
        private const val STEP_LOCATION_AND_TEST = 2
        private const val REQ_NOTIF = 7201
    }
}
