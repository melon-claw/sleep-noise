package io.github.melonclaw.sleepnoise

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** One screen: a big play button and a sleep-timer chip. Brown noise only. */
class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var playBtn: FrameLayout
    private lateinit var playIcon: ImageView
    private lateinit var status: TextView
    private lateinit var timerChip: TextView

    private val presets = intArrayOf(0, 30, 600) // same presets as the web app; anything else via 自定义

    private val tick = object : Runnable {
        override fun run() { render(); ui.postDelayed(this, 500) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        volumeControlStream = AudioManager.STREAM_MUSIC // volume keys adjust media volume
        setContentView(buildUi())
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }

    // ---------- UI ----------

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF0D1117.toInt()) }

        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.bg_brown)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // darken top and bottom so text stays readable (same gradient as the web app)
        root.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xAA0D1117.toInt(), 0x660D1117, 0xCC0D1117.toInt())
            )
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        col.addView(text(getString(R.string.app_name), 18f, 0xFFC9D1D9.toInt()).apply { letterSpacing = 0.15f })
        space(col, 28)

        playIcon = ImageView(this).apply { setColorFilter(0xFFC9D1D9.toInt()) }
        playBtn = FrameLayout(this).apply {
            isClickable = true; isFocusable = true
            contentDescription = getString(R.string.play)
            addView(playIcon, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
            setOnClickListener { togglePlay() }
        }
        col.addView(playBtn, LinearLayout.LayoutParams(dp(160), dp(160)))
        space(col, 24)

        status = text("", 15f, 0xFFC9D1D9.toInt()).apply {
            fontFeatureSettings = "tnum"; minHeight = dp(22)
        }
        col.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        space(col, 28)

        timerChip = text("", 15f, 0xFFE6EDF3.toInt()).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            maxLines = 1
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(0xB00D1117.toInt()); setStroke(dp(1), 0xFF58A6FF.toInt())
            }
            isClickable = true
            setOnClickListener { pickTimer() }
        }
        col.addView(timerChip, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        footer.addView(LinearLayout(this).apply {
            addInfoLink(R.string.privacy, R.string.privacy_body, R.string.privacy_open, PRIVACY_URL)
            addInfoLink(R.string.contact, R.string.contact_body, R.string.contact_open, CONTACT_URL)
            addInfoLink(R.string.source, R.string.source_body, R.string.source_open, REPO_URL)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // the last number is the versionCode shown in Play Console
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        footer.addView(text("v$version", 12f, 0xFF8B949E.toInt()))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            // controls centered, footer at the bottom edge; on short screens the whole page scrolls
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
                addView(col, LinearLayout.LayoutParams(dp(300), WRAP_CONTENT))
                addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
                addView(footer, LinearLayout.LayoutParams(dp(300), WRAP_CONTENT))
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        root.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        return root
    }

    private fun text(s: String, sp: Float, color: Int) = TextView(this).apply {
        text = s; textSize = sp; setTextColor(color); gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT
        setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
    }

    /** A small text button that explains itself in a dialog; the link opens only if asked for. */
    private fun LinearLayout.addInfoLink(title: Int, body: Int, openLabel: Int, url: String) {
        addView(text(getString(title), 13f, 0xFFC9D1D9.toInt()).apply {
            minHeight = dp(48)
            isClickable = true; isFocusable = true
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(title)
                    .setMessage(body)
                    .setPositiveButton(openLabel) { _, _ -> openUrl(url) }
                    .setNegativeButton(R.string.close, null)
                    .show()
            }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun openUrl(url: String) {
        try {
            val action = if (url.startsWith("mailto:")) Intent.ACTION_SENDTO else Intent.ACTION_VIEW
            startActivity(Intent(action, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) { // no browser or mail app installed
            Toast.makeText(this, url.removePrefix("mailto:"), Toast.LENGTH_LONG).show()
        }
    }

    private fun space(parent: LinearLayout, h: Int) = parent.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))

    private var shownPlaying: Boolean? = null

    private fun TextView.setIfChanged(s: String) { if (text.toString() != s) text = s }

    /** Polled twice a second; only touches views whose content actually changed. */
    private fun render() {
        val playing = PlayerState.playing
        if (shownPlaying != playing) {
            shownPlaying = playing
            playIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            playBtn.contentDescription = getString(if (playing) R.string.pause else R.string.play)
            playBtn.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xB00D1117.toInt())
                setStroke(dp(2), if (playing) 0x9958A6FF.toInt() else 0xFF30363D.toInt())
            }
        }
        timerChip.setIfChanged(getString(R.string.timer_chip, label(Prefs.minutes)))
        status.setIfChanged(when {
            !playing -> ""
            PlayerState.endAt == 0L -> getString(R.string.status_continuous, getString(R.string.brown))
            else -> {
                val left = ((PlayerState.endAt - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                val h = left / 3600; val m = left % 3600 / 60; val s = left % 60
                val t = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
                if (PlayerState.fading) getString(R.string.status_fading, t) else getString(R.string.status_remaining, getString(R.string.brown), t)
            }
        })
    }

    private fun label(m: Int): String = when {
        m <= 0 -> getString(R.string.timer_off)
        m % 60 == 0 -> getString(R.string.dur_h, m / 60)
        m > 60 -> getString(R.string.dur_hm, m / 60, m % 60)
        else -> getString(R.string.dur_m, m)
    }

    // ---------- actions ----------

    private fun togglePlay() {
        if (PlayerState.playing) {
            NoiseService.instance?.stopPlayback()
        } else {
            // No notification-permission prompt: media-session notifications (lock screen /
            // shade controls) are exempt from POST_NOTIFICATIONS on Android 13+.
            startForegroundService(Intent(this, NoiseService::class.java).setAction(NoiseService.ACTION_PLAY))
        }
        ui.postDelayed({ render() }, 50)
    }

    private fun setMinutes(m: Int) {
        Prefs.minutes = m
        NoiseService.instance?.onSettingsChanged(timerChanged = true)
        render()
    }

    private fun pickTimer() {
        val labels = presets.map { label(it) }.toTypedArray() + getString(R.string.timer_custom)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.timer_title)
            .setItems(labels) { _, which ->
                if (which < presets.size) setMinutes(presets[which]) else pickCustom()
            }
            .show()
    }

    private fun pickCustom() {
        val cur = Prefs.minutes.takeIf { it > 0 } ?: 45
        val hours = NumberPicker(this).apply { minValue = 0; maxValue = 12; value = cur / 60 }
        val mins = NumberPicker(this).apply { minValue = 0; maxValue = 59; value = cur % 60 }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
            addView(hours); addView(TextView(context).apply { text = "  " + getString(R.string.unit_h) + "    "; textSize = 16f })
            addView(mins); addView(TextView(context).apply { text = "  " + getString(R.string.unit_m); textSize = 16f })
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.custom_title)
            .setView(row)
            .setPositiveButton(R.string.ok) { _, _ -> setMinutes(hours.value * 60 + mins.value) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private companion object {
        const val REPO_URL = "https://github.com/melon-claw/sleep-noise"
        const val CONTACT_URL = "mailto:admin@melon-lab.com"
        const val PRIVACY_URL = "https://melon-claw.github.io/sleep-noise/privacy.html"
    }
}
