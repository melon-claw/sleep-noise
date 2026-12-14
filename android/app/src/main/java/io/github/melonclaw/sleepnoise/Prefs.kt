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

/**
 * In-app language (English default, Chinese via the 中文/EN button).
 * Android 13+: stored as the per-app locale (also visible in system Settings → App languages).
 * Older versions: stored in our prefs and applied by wrapping the context.
 */
object Lang {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("sleepnoise", Context.MODE_PRIVATE)

    /** "zh" or "en" — what the UI is showing right now. */
    fun current(ctx: Context): String {
        val tag = if (android.os.Build.VERSION.SDK_INT >= 33) {
            val l = ctx.getSystemService(android.app.LocaleManager::class.java).applicationLocales
            if (l.isEmpty) null else l[0].language
        } else sp(ctx).getString("lang", null)
        val lang = tag ?: ctx.resources.configuration.locales[0].language
        return if (lang == "zh") "zh" else "en"
    }

    /** Switch language. On 13+ the system recreates the activity; below that we do it. */
    fun set(activity: android.app.Activity, lang: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(android.app.LocaleManager::class.java).applicationLocales =
                android.os.LocaleList.forLanguageTags(if (lang == "zh") "zh-CN" else "en-US")
        } else {
            sp(activity).edit().putString("lang", lang).commit()
            activity.recreate()
        }
    }

    /** Context whose resources use the chosen language (needed below Android 13 and in the service). */
    fun wrap(ctx: Context): Context {
        val tag = if (android.os.Build.VERSION.SDK_INT >= 33) {
            val l = ctx.getSystemService(android.app.LocaleManager::class.java).applicationLocales
            if (l.isEmpty) return ctx else l.toLanguageTags()
        } else sp(ctx).getString("lang", null) ?: return ctx
        val cfg = android.content.res.Configuration(ctx.resources.configuration)
        cfg.setLocales(android.os.LocaleList.forLanguageTags(if (tag.startsWith("zh")) "zh-CN" else tag))
        return ctx.createConfigurationContext(cfg)
    }
}
