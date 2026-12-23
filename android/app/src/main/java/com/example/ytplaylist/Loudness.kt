package com.example.ytplaylist

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.log10
import kotlin.math.pow

/**
 * 곡마다 음량 맞추기: 큰 곡만 기준까지 낮춰요 (작은 곡을 키우면 소리가 깨져서).
 * 크기는 유튜브가 알려주면 그걸 쓰고, 아니면 한 번 들을 때 직접 재서 다음부터 써요.
 */
@UnstableApi
object Loudness {
    private const val TARGET = -14.0 // 유튜브·스포티파이와 같은 기준
    private val db = ConcurrentHashMap<String, Float>() // 영상 id → 기준보다 몇 dB 큰지
    @Volatile var on = true
    private var prefs: SharedPreferences? = null

    fun load(p: SharedPreferences) {
        prefs = p
        on = p.getBoolean("loud_match", true)
        runCatching { JSONObject(p.getString("loud", "{}") ?: "{}").let { o -> o.keys().forEach { db[it] = o.getDouble(it).toFloat() } } }
    }

    fun known(vid: String) = db.containsKey(vid)

    @Synchronized
    fun put(vid: String, v: Float) {
        if (!v.isFinite()) return
        db[vid] = v
        if (db.size > 4000) db.keys.take(500).forEach { db.remove(it) }
        prefs?.edit()?.putString("loud", JSONObject().apply { db.forEach { (k, x) -> put(k, x.toDouble()) } }.toString())?.apply()
    }

    fun gain(url: String): Float = if (!on) 1f else videoIdOf(url)?.let { db[it] }?.let(::gainOf) ?: 1f

    internal fun gainOf(over: Float): Float = if (over <= 0.5f) 1f else 10f.pow(-over.coerceAtMost(12f) / 20f)

    /** 유튜브 응답에 들어 있는 크기 정보 (따로 요청하지 않아요) */
    fun sniff(url: String, body: String?) {
        if (body == null || !url.contains("/player")) return
        val v = Regex("\"loudnessDb\"\\s*:\\s*(-?[\\d.]+)").find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: return
        val id = Regex("\"videoId\"\\s*:\\s*\"([\\w-]{11})\"").find(body)?.groupValues?.get(1) ?: return
        put(id, v)
    }

    // ----- 들으면서 재기 -----
    class Meter {
        private var rate = 44100; private var ch = 2; private var enc = C.ENCODING_PCM_16BIT
        private var sum = 0.0; private var n = 0
        private val blocks = ArrayList<Double>()

        @Synchronized fun format(r: Int, c: Int, e: Int) { rate = r.coerceAtLeast(8000); ch = c.coerceAtLeast(1); enc = e }
        @Synchronized fun reset() { sum = 0.0; n = 0; blocks.clear() }

        @Synchronized fun feed(buffer: ByteBuffer) {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val size = when (enc) { C.ENCODING_PCM_16BIT -> 2; C.ENCODING_PCM_FLOAT -> 4; else -> return } * ch
            while (b.remaining() >= size) {
                for (c in 0 until ch) { val s = if (enc == C.ENCODING_PCM_FLOAT) b.float.toDouble() else b.short / 32768.0; sum += s * s }
                if (++n >= rate * 2 / 5) { blocks += sum / n * (if (ch == 1) 2.0 else 1.0); sum = 0.0; n = 0 } // 0.4초씩
            }
        }

        /** 조용한 부분을 뺀 평균 크기가 기준보다 몇 dB 큰지. 30초보다 적게 들었으면 null */
        @Synchronized fun result(): Float? {
            fun lufs(p: Double) = -0.691 + 10 * log10(p.coerceAtLeast(1e-10))
            val a = blocks.filter { lufs(it) > -60 }
            if (a.size < 75) return null
            val gate = lufs(a.average()) - 10
            return (lufs(a.filter { lufs(it) > gate }.average()) - TARGET).toFloat()
        }
    }

    val meter = Meter()
    val sink = object : TeeAudioProcessor.AudioBufferSink {
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) = meter.format(sampleRateHz, channelCount, encoding)
        override fun handleBuffer(buffer: ByteBuffer) { if (!Stems.live) meter.feed(buffer) }
    }

    /** 곡이 바뀔 때: 방금 곡의 크기를 남기고 새로 재기 시작 */
    fun songDone(url: String) {
        val id = videoIdOf(url)
        if (id != null && !known(id)) meter.result()?.let { put(id, it) }
        meter.reset()
    }
}

/** 밤에는 작게: 정한 시간에는 폰 음량을 올려도 정한 크기까지만 나와요 */
object NightVolume {
    @Volatile private var gain = 1f
    private var at = -10_000L

    internal fun inside(h: Int, from: Int, to: Int) = if (from == to) false else if (from < to) h in from until to else h >= from || h < to

    fun gain(ctx: Context, p: SharedPreferences): Float {
        val now = SystemClock.elapsedRealtime()
        if (now - at < 1000L) return gain
        at = now
        gain = if (p.getBoolean("night_vol", false) && inside(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), p.getInt("night_vol_from", 22), p.getInt("night_vol_to", 7))) over(ctx, p.getInt("night_vol_max", 40)) else 1f
        return gain
    }

    private fun over(ctx: Context, percent: Int): Float {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return 1f
        val s = AudioManager.STREAM_MUSIC
        val cur = am.getStreamVolume(s)
        val cap = (am.getStreamMaxVolume(s) * percent / 100).coerceAtLeast(1)
        if (cur <= cap) return 1f
        if (Build.VERSION.SDK_INT >= 28) {
            val d = am.getStreamVolumeDb(s, cap, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) - am.getStreamVolumeDb(s, cur, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            if (d.isFinite() && d < 0f) return 10f.pow(d / 20f)
        }
        return (cap / cur.toFloat()).pow(2)
    }
}
