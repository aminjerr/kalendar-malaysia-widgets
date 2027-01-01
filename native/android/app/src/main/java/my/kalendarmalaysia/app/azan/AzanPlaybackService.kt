package my.kalendarmalaysia.app.azan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import my.kalendarmalaysia.app.MainActivity
import my.kalendarmalaysia.app.R

/**
 * Foreground media-playback service that handles azan notifications, full-screen intent
 * popup launching, alarm-stream audio playback with fade-in, audio focus, vibration,
 * Henti action, completion auto-stop, and a 5-minute safety timeout.
 */
class AzanPlaybackService : Service() {
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val handler = Handler(Looper.getMainLooper())
    private var fadeRunnable: Runnable? = null
    private var timeoutRunnable: Runnable? = null
    private var isStopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAzanAndFinish()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val prayerKey = intent.getStringExtra(EXTRA_PRAYER_KEY) ?: "asr"
                val prayerName = intent.getStringExtra(EXTRA_PRAYER_NAME) ?: "Asar"
                val prayerTime = intent.getStringExtra(EXTRA_PRAYER_TIME) ?: ""
                val zoneName = intent.getStringExtra(EXTRA_ZONE_NAME) ?: ""
                val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)

                // Guard against duplicate overlapping azan
                cleanupPlayback()
                isStopping = false

                startAzanForeground(prayerKey, prayerName, prayerTime, zoneName, isTest)
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        cleanupPlayback()
        super.onDestroy()
    }

    private fun startAzanForeground(
        prayerKey: String,
        prayerName: String,
        prayerTime: String,
        zoneName: String,
        isTest: Boolean
    ) {
        ensureSilentAlertChannel(this)
        val displayMode = AzanSettingsStore.getDisplayMode(this)
        val useFullScreen = displayMode == AzanSettingsStore.DISPLAY_FULLSCREEN &&
            AzanSettingsStore.hasFullScreenIntentPermission(this)

        val notification = buildNotification(
            prayerKey = prayerKey,
            prayerName = prayerName,
            prayerTime = prayerTime,
            zoneName = zoneName,
            useFullScreen = useFullScreen,
            isTest = isTest
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, notification)
        }

        // Briefly hold partial wake lock while starting audio & popup
        acquireShortWakeLock()

        // Launch popup directly only when in foreground test or full-screen mode permitted
        if (useFullScreen || isTest) {
            try {
                val popupIntent = AzanPopupActivity.createIntent(
                    context = this,
                    prayerName = prayerName,
                    prayerTime = prayerTime,
                    zoneName = zoneName,
                    isTest = isTest
                )
                startActivity(popupIntent)
            } catch (_: Exception) {
                // Full-screen intent on notification remains fallback
            }
        }

        val soundMode = AzanSettingsStore.getSoundMode(this)
        val vibrate = AzanSettingsStore.isVibrateEnabled(this)

        if (vibrate || soundMode == AzanSettingsStore.SOUND_SILENT_VIBRATE) {
            startVibration()
        }

        if (soundMode != AzanSettingsStore.SOUND_SILENT_VIBRATE) {
            playAzanAudio(prayerKey, soundMode)
        } else {
            // Silent + vibrate mode stops automatically after a short alert cycle
            scheduleSafetyTimeout(15_000L)
        }
    }

    private fun acquireShortWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kalendar:azan_wake").apply {
                setReferenceCounted(false)
                acquire(MAX_DURATION_MS + 5_000L)
            }
        } catch (_: Exception) {}
    }

    private fun buildNotification(
        prayerKey: String,
        prayerName: String,
        prayerTime: String,
        zoneName: String,
        useFullScreen: Boolean,
        isTest: Boolean
    ): Notification {
        val popupIntent = AzanPopupActivity.createIntent(this, prayerName, prayerTime, zoneName, isTest)
        val popupPendingIntent = PendingIntent.getActivity(
            this,
            9101,
            popupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prayerTabIntent = Intent(Intent.ACTION_VIEW, Uri.parse("kalendar://prayer"), this, MainActivity::class.java).apply {
            setPackage(packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val prayerTabPendingIntent = PendingIntent.getActivity(
            this,
            9103,
            prayerTabIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AzanPlaybackService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            9102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isTest) "Ujian Azan: $prayerName" else "Waktu Solat $prayerName"
        val body = buildString {
            if (prayerTime.isNotBlank()) append(prayerTime)
            if (zoneName.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(zoneName)
            }
            if (isEmpty()) append("Telah masuk waktu solat")
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true) // Zero double sound: audio is played exclusively by MediaPlayer below
            .setContentIntent(if (useFullScreen) popupPendingIntent else prayerTabPendingIntent)
            .addAction(0, "Henti", stopPendingIntent)
            .addAction(0, "Waktu Solat", prayerTabPendingIntent)

        if (useFullScreen) {
            builder.setFullScreenIntent(popupPendingIntent, true)
        }
        return builder.build()
    }

    private fun resolveAudioUri(prayerKey: String, soundMode: String): Uri? {
        val rawName = when (soundMode) {
            AzanSettingsStore.SOUND_SHORT -> "azan_pendek"
            AzanSettingsStore.SOUND_NOTIF -> null
            else -> if (prayerKey == "fajr") {
                if (AzanSettingsStore.rawAudioResId(this, "azan_subuh") != 0) "azan_subuh" else "azan_default"
            } else {
                "azan_default"
            }
        }
        if (rawName != null) {
            val resId = AzanSettingsStore.rawAudioResId(this, rawName)
            if (resId != 0) {
                return Uri.parse("android.resource://$packageName/$resId")
            }
        }
        // Safe system fallback so Uji Azan / alerts still work when res/raw/ files are not added yet
        return if (soundMode == AzanSettingsStore.SOUND_NOTIF) {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
    }

    private fun playAzanAudio(prayerKey: String, soundMode: String) {
        val uri = resolveAudioUri(prayerKey, soundMode)
        if (uri == null) {
            scheduleSafetyTimeout(10_000L)
            return
        }

        requestAlarmAudioFocus()

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@AzanPlaybackService, uri)
                isLooping = false
                setVolume(0.15f, 0.15f)
                setOnPreparedListener { player ->
                    if (!isStopping) {
                        player.start()
                        startFadeIn(player)
                    }
                }
                setOnCompletionListener {
                    stopAzanAndFinish()
                }
                setOnErrorListener { _, _, _ ->
                    stopAzanAndFinish()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
            scheduleSafetyTimeout(MAX_DURATION_MS)
        } catch (_: Exception) {
            stopAzanAndFinish()
        }
    }

    private fun startFadeIn(player: MediaPlayer) {
        var step = 0
        val totalSteps = 12 // ~3 seconds gentle fade-in
        val runnable = object : Runnable {
            override fun run() {
                if (isStopping || mediaPlayer !== player) return
                step++
                val vol = (0.15f + (0.85f * step / totalSteps)).coerceIn(0f, 1f)
                try {
                    player.setVolume(vol, vol)
                } catch (_: Exception) {
                    return
                }
                if (step < totalSteps) {
                    handler.postDelayed(this, 250L)
                }
            }
        }
        fadeRunnable = runnable
        handler.postDelayed(runnable, 250L)
    }

    private fun requestAlarmAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = am
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { /* keep alarm calm unless stopped */ }
            .build()
        focusRequest = req
        try {
            am.requestAudioFocus(req)
        } catch (_: Exception) {}
    }

    private fun startVibration() {
        try {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator = vib
            val pattern = longArrayOf(0, 600, 400, 600, 400, 600)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(pattern, -1)
            }
        } catch (_: Exception) {}
    }

    private fun scheduleSafetyTimeout(delayMs: Long) {
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { stopAzanAndFinish() }
        timeoutRunnable = r
        handler.postDelayed(r, delayMs)
    }

    private fun stopAzanAndFinish() {
        if (isStopping) return
        isStopping = true
        cleanupPlayback()
        sendBroadcast(Intent(ACTION_AZAN_STOPPED).setPackage(packageName))
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {}
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun cleanupPlayback() {
        fadeRunnable?.let { handler.removeCallbacks(it) }
        fadeRunnable = null
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        timeoutRunnable = null

        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {}
        mediaPlayer = null

        try {
            vibrator?.cancel()
        } catch (_: Exception) {}
        vibrator = null

        try {
            focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        } catch (_: Exception) {}
        focusRequest = null

        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        wakeLock = null
    }

    companion object {
        const val CHANNEL_ID = "azan_alert_channel"
        const val NOTIFICATION_ID = 44100
        const val ACTION_START = "my.kalendarmalaysia.app.ACTION_AZAN_START"
        const val ACTION_STOP = "my.kalendarmalaysia.app.ACTION_AZAN_STOP"
        const val ACTION_AZAN_STOPPED = "my.kalendarmalaysia.app.ACTION_AZAN_STOPPED"

        const val EXTRA_PRAYER_KEY = "prayer_key"
        const val EXTRA_PRAYER_NAME = "prayer_name"
        const val EXTRA_PRAYER_TIME = "prayer_time"
        const val EXTRA_ZONE_NAME = "zone_name"
        const val EXTRA_IS_TEST = "is_test"

        private const val MAX_DURATION_MS = 5 * 60 * 1000L // 5-minute safety limit

        /** Silent notification channel so MediaPlayer never collides with system channel sound. */
        fun ensureSilentAlertChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Notifikasi Azan",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Panggilan masuk waktu solat dengan paparan alarm"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }

        fun startAzan(
            context: Context,
            prayerKey: String,
            prayerName: String,
            prayerTime: String,
            zoneName: String,
            isTest: Boolean = false
        ) {
            val intent = Intent(context, AzanPlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PRAYER_KEY, prayerKey)
                putExtra(EXTRA_PRAYER_NAME, prayerName)
                putExtra(EXTRA_PRAYER_TIME, prayerTime)
                putExtra(EXTRA_ZONE_NAME, zoneName)
                putExtra(EXTRA_IS_TEST, isTest)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                context.startService(intent)
            }
        }

        fun stopAzan(context: Context) {
            val intent = Intent(context, AzanPlaybackService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {}
        }
    }
}
