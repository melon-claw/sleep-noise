package io.github.melonclaw.sleepnoise

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.LocaleManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock

/**
 * Foreground media-playback service: keeps noise playing for hours with the screen off,
 * shows lock-screen / notification controls, and handles audio focus and headphone unplug.
 */
class NoiseService : Service() {

    companion object {
        const val ACTION_PLAY = "io.github.melonclaw.sleepnoise.PLAY"
        const val ACTION_STOP = "io.github.melonclaw.sleepnoise.STOP"
        private const val CHANNEL = "playback"
        private const val NOTIF_ID = 1

        /** The running instance, so the activity (same process) can push setting changes. */
        @Volatile var instance: NoiseService? = null
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    /** No in-app volume: the system media volume controls loudness. */
    private val volume = 1f
    private var engine: NoiseEngine? = null
    private lateinit var session: MediaSession
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var noisyRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { stopPlayback() } // headphones unplugged
    }

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        instance = this
        audioManager = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, str(R.string.channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        session = MediaSession(this, "SleepNoise").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { startPlayback() }
                override fun onPause() { stopPlayback() }
                override fun onStop() { stopPlayback() }
            })
            setSessionActivity(contentIntent())
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Strings in the app's chosen language (Android 13+ per-app language), else the system's. */
    private fun str(id: Int): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = getSystemService(LocaleManager::class.java).applicationLocales
            if (!locales.isEmpty) {
                val cfg = Configuration(resources.configuration).apply { setLocales(locales) }
                return createConfigurationContext(cfg).getString(id)
            }
        }
        return getString(id)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopPlayback()
            else -> startPlayback()
        }
        return START_NOT_STICKY
    }

    private fun startPlayback() {
        val sound = Prefs.sound
        PlayerState.sound = sound
        armTimer()
        // Must go foreground promptly after startForegroundService().
        goForeground()
        engine?.let { it.setSound(sound); updateSession(); return } // already playing: just re-arm the timer

        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> stopPlayback()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> engine?.pause()
                    AudioManager.AUDIOFOCUS_GAIN -> engine?.resume()
                }
            }, main)
            .build()
        focusRequest = req
        if (audioManager.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stopPlayback(); return
        }
        if (!noisyRegistered) {
            registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            noisyRegistered = true
        }
        try {
            engine = NoiseEngine(this, ::currentGain).also { it.start(sound) }
        } catch (e: Exception) {
            android.util.Log.e("NoiseService", "audio start failed", e)
            engine = null; stopPlayback(); return
        }
        PlayerState.playing = true
        session.isActive = true
        updateSession()
    }

    fun stopPlayback() {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { stopPlayback() }; return }
        engine?.stop(); engine = null
        PlayerState.playing = false; PlayerState.fading = false; PlayerState.endAt = 0
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }; focusRequest = null
        if (noisyRegistered) { unregisterReceiver(noisyReceiver); noisyRegistered = false }
        if (::session.isInitialized) {
            session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED, 0, 0f).build())
            session.isActive = false
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Called by the activity when the user changes sound / timer / volume during playback. */
    fun onSettingsChanged(timerChanged: Boolean) {
        if (!PlayerState.playing) return
        val s = Prefs.sound
        if (s != PlayerState.sound) { PlayerState.sound = s; engine?.setSound(s) }
        if (timerChanged) armTimer()
        updateSession()
    }

    private fun armTimer() {
        val m = Prefs.minutes
        PlayerState.fading = false
        PlayerState.endAt = if (m > 0) SystemClock.elapsedRealtime() + m * 60_000L else 0L
    }

    /** Runs on the audio thread for every chunk: volume × timer fade, and stops at the deadline. */
    private fun currentGain(): Float {
        val end = PlayerState.endAt
        if (end == 0L) { PlayerState.fading = false; return volume }
        val left = (end - SystemClock.elapsedRealtime()) / 1000f
        if (left <= 0f) { stopPlayback(); return 0f }
        if (left <= FADE_SECONDS) {
            PlayerState.fading = true
            val k = left / FADE_SECONDS
            return volume * k * k
        }
        PlayerState.fading = false
        return volume
    }

    private fun updateSession() {
        val name = str(R.string.brown)
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, name)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, str(R.string.app_name))
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build()
        )
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun goForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, NoiseService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val name = str(R.string.brown)
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(name)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stop), str(R.string.stop), stop).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
        val end = PlayerState.endAt
        if (end > 0) {
            val wallEnd = System.currentTimeMillis() + (end - SystemClock.elapsedRealtime())
            b.setContentText(str(R.string.notif_countdown))
                .setWhen(wallEnd).setShowWhen(true)
                .setUsesChronometer(true).setChronometerCountDown(true)
        } else {
            b.setContentText(str(R.string.notif_continuous))
        }
        return b.build()
    }

    override fun onDestroy() {
        if (engine != null) stopPlayback()
        session.release()
        instance = null
        super.onDestroy()
    }
}
