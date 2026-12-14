package io.github.melonclaw.sleepnoise

import android.content.Context
import android.content.SharedPreferences

/** Persisted user choices, shared by the activity and the playback service (same process). */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("sleepnoise", Context.MODE_PRIVATE)
    }

    /** Only brown noise is offered (the user asked for a single sound). */
    val sound: String get() = "brown"

    /** Sleep timer in minutes; 0 = play until stopped. */
    var minutes: Int
        get() = sp.getInt("minutes", 600)
        set(v) = sp.edit().putInt("minutes", v).apply()
}

/** Live playback state the UI polls. Written by NoiseService. */
object PlayerState {
    @Volatile var playing = false
    @Volatile var sound = "brown"
    /** SystemClock.elapsedRealtime() when playback stops; 0 = no timer. */
    @Volatile var endAt = 0L
    @Volatile var fading = false
}

const val FADE_SECONDS = 40f
