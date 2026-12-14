package io.github.melonclaw.sleepnoise

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Streams a seamlessly looping mono 16-bit PCM buffer (the same FFT-shaped noise the web app uses)
 * to an AudioTrack. Gain is applied in software and asked for once per chunk, so the sleep timer's
 * fade-out is driven by the audio thread itself and keeps working with the screen off.
 */
class NoiseEngine(private val ctx: Context, private val gain: () -> Float) {
    private var sampleRate = 22050 // taken from the WAV header
    private val chunk = 2048
    private val xfadeLen get() = sampleRate / 5 // 200 ms crossfade when switching sounds

    private val cache = HashMap<String, ShortArray>()
    @Volatile private var pending: ShortArray? = null
    @Volatile private var running = false
    private var track: AudioTrack? = null
    private var thread: Thread? = null

    fun start(sound: String) {
        if (running) { setSound(sound); return }
        val first = load(sound)
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, sampleRate * 2)) // 1 s of 16-bit mono; must be a whole number of frames
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        running = true
        t.play()
        thread = Thread({ loop(t, first) }, "noise").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    fun setSound(sound: String) { pending = load(sound) }

    fun pause() { track?.pause() }
    fun resume() { if (running) track?.play() }

    fun stop() {
        running = false
        val t = track ?: return
        try { t.pause(); t.flush(); t.stop() } catch (_: IllegalStateException) {}
        thread?.join(1000)
        t.release()
        track = null; thread = null
    }

    private fun loop(t: AudioTrack, first: ShortArray) {
        var cur = first; var pos = 0
        var old: ShortArray? = null; var oldPos = 0; var xf = 0
        var g0 = 0f // start from silence: 0.5 s-ish fade-in via per-chunk ramp below
        val out = ShortArray(chunk)
        while (running) {
            pending?.let { if (it !== cur) { old = cur; oldPos = pos; cur = it; pos = 0; xf = xfadeLen }; pending = null }
            val xfadeLen = this.xfadeLen
            val target = gain().coerceIn(0f, 1f)
            // limit how fast gain can rise so starting/unpausing is never a jolt
            val g1 = if (target > g0) minOf(target, g0 + 0.08f) else target
            for (i in 0 until chunk) {
                var s = cur[pos].toFloat()
                if (++pos >= cur.size) pos = 0
                val o = old
                if (o != null && xf > 0) {
                    val k = xf.toFloat() / xfadeLen
                    s = s * (1 - k) + o[oldPos] * k
                    if (++oldPos >= o.size) oldPos = 0
                    if (--xf == 0) old = null
                }
                val g = g0 + (g1 - g0) * i / chunk
                out[i] = (s * g).toInt().coerceIn(-32768, 32767).toShort()
            }
            g0 = g1
            val n = t.write(out, 0, chunk) // blocks while paused / buffer full
            if (n < 0) break
        }
    }

    private fun load(sound: String): ShortArray = synchronized(cache) {
        cache.getOrPut(sound) {
            val id = R.raw.noise_brown // add more loops here to offer other sounds
            val bytes = ctx.resources.openRawResource(id).use { it.readBytes() }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            // walk RIFF chunks to find "data"
            var p = 12
            var start = 44; var len = bytes.size - 44
            sampleRate = bb.getInt(24) // fmt chunk directly follows the RIFF header in our files
            while (p + 8 <= bytes.size) {
                val id4 = String(bytes, p, 4, Charsets.US_ASCII)
                val size = bb.getInt(p + 4)
                if (id4 == "data") { start = p + 8; len = minOf(size, bytes.size - start); break }
                p += 8 + size + (size and 1)
            }
            val arr = ShortArray(len / 2)
            bb.position(start); bb.asShortBuffer().get(arr)
            arr
        }
    }
}
