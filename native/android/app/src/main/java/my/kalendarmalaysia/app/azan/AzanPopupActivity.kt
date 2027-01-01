package my.kalendarmalaysia.app.azan

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import my.kalendarmalaysia.app.MainActivity

/**
 * Alarm-style full-screen azan popup.
 * Lights up above lock screen WITHOUT bypassing PIN, pattern, or biometrics.
 */
class AzanPopupActivity : Activity() {
    private val stoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AzanPlaybackService.ACTION_AZAN_STOPPED) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Show on lock screen & wake screen without dismissing secure keyguard
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prayerName = intent.getStringExtra(EXTRA_PRAYER_NAME) ?: "Solat"
        val prayerTime = intent.getStringExtra(EXTRA_PRAYER_TIME) ?: ""
        val zoneName = intent.getStringExtra(EXTRA_ZONE_NAME) ?: ""
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)

        buildUi(prayerName, prayerTime, zoneName, isTest)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(AzanPlaybackService.ACTION_AZAN_STOPPED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stoppedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(stoppedReceiver, filter)
        }
    }

    override fun onStop() {
        try {
            unregisterReceiver(stoppedReceiver)
        } catch (_: Exception) {}
        super.onStop()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun buildUi(prayerName: String, prayerTime: String, zoneName: String, isTest: Boolean) {
        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#0B2A6B"),
                Color.parseColor("#081736"),
                Color.parseColor("#051126")
            )
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = bg
            setPadding(dp(28), dp(64), dp(28), dp(48))
        }

        root.addView(TextView(this).apply {
            text = if (isTest) "UJIAN NOTIFIKASI AZAN" else "TELAH MASUK WAKTU SOLAT"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f
            setTextColor(Color.parseColor("#FFC94D"))
            gravity = Gravity.CENTER
        })

        root.addView(TextView(this).apply {
            text = prayerName
            textSize = 48f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, dp(8))
        })

        if (prayerTime.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = prayerTime
                textSize = 36f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FFC94D"))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(12))
            })
        }

        if (zoneName.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = zoneName
                textSize = 15f
                setTextColor(Color.parseColor("#D0DEF7"))
                gravity = Gravity.CENTER
            })
        }

        root.addView(LinearLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        })

        val stopBtn = Button(this).apply {
            text = "Henti"
            isAllCaps = false
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#081736"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(32f)
                setColor(Color.parseColor("#FFC94D"))
            }
            setOnClickListener {
                AzanPlaybackService.stopAzan(this@AzanPopupActivity)
                finish()
            }
        }
        root.addView(stopBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(64)
        ))

        val prayerBtn = Button(this).apply {
            text = "Lihat Waktu Solat"
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#D0DEF7"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(24f)
                setColor(Color.parseColor("#1A2E57"))
            }
            setOnClickListener {
                AzanPlaybackService.stopAzan(this@AzanPopupActivity)
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("kalendar://prayer"), this@AzanPopupActivity, MainActivity::class.java).apply {
                        setPackage(packageName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                )
                finish()
            }
        }
        root.addView(prayerBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
        ).apply { topMargin = dp(12) })

        setContentView(root)
    }

    companion object {
        const val EXTRA_PRAYER_NAME = "prayer_name"
        const val EXTRA_PRAYER_TIME = "prayer_time"
        const val EXTRA_ZONE_NAME = "zone_name"
        const val EXTRA_IS_TEST = "is_test"

        fun createIntent(
            context: Context,
            prayerName: String,
            prayerTime: String,
            zoneName: String,
            isTest: Boolean = false
        ): Intent = Intent(context, AzanPopupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_PRAYER_NAME, prayerName)
            putExtra(EXTRA_PRAYER_TIME, prayerTime)
            putExtra(EXTRA_ZONE_NAME, zoneName)
            putExtra(EXTRA_IS_TEST, isTest)
        }
    }
}
