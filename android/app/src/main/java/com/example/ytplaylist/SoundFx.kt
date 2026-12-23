package com.example.ytplaylist

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.PresetReverb
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * 소리 효과 모음.
 * - 키(음정): 속도는 그대로, 반음 단위로
 * - 노래방·8D·편안한 이어폰·한쪽 이어폰: 재생기 안의 처리기 (계산은 SoundDsp.kt)
 * - 리버브: 방/홀 울림 (안드로이드 효과)
 * - 음량 고르게: 압축기 + 리미터로 곡마다 다른 크기를 비슷하게 (안드로이드 9 이상)
 */
@UnstableApi
object SoundFx {
    var pitchSemis by mutableIntStateOf(0)
        private set
    var karaoke by mutableStateOf(false)
        private set
    /** 목소리 빼는 세기: 0 자연스럽게, 1 보통, 2 깨끗하게 */
    var karaokeLevel by mutableIntStateOf(1)
        private set
    var spin8d by mutableStateOf(false)
        private set
    /** 8D 세기: 0 은은하게, 1 보통, 2 강하게 */
    var spinLevel by mutableIntStateOf(2)
        private set
    /** 편안한 이어폰 (크로스피드) */
    var crossfeed by mutableStateOf(false)
        private set
    /** 한쪽 이어폰: 양쪽 소리를 합쳐서 한쪽만 껴도 다 들리게 */
    var monoMix by mutableStateOf(false)
        private set
    /** 노래방 모드인데 원본이 모노라 목소리를 가려내기 어려운 곡 */
    var karaokeMono by mutableStateOf(false)
        internal set
    var reverb by mutableIntStateOf(0)
        private set
    var evenLoudness by mutableStateOf(false)
        private set

    val reverbNames = listOf("끄기", "작은 방", "보통 방", "큰 방", "홀", "큰 홀", "플레이트")
    private val reverbPresets = shortArrayOf(
        PresetReverb.PRESET_NONE, PresetReverb.PRESET_SMALLROOM, PresetReverb.PRESET_MEDIUMROOM,
        PresetReverb.PRESET_LARGEROOM, PresetReverb.PRESET_MEDIUMHALL, PresetReverb.PRESET_LARGEHALL, PresetReverb.PRESET_PLATE
    )

    private var prefs: SharedPreferences? = null
    private var session = 0
    private var rv: PresetReverb? = null
    private var dp: DynamicsProcessing? = null

    /** 재생 속도와 함께 쓰는 음정 배율 */
    val pitchFactor: Float get() = 2f.pow(pitchSemis / 12f)

    fun load(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("yt", Context.MODE_PRIVATE)
        prefs = p
        pitchSemis = p.getInt("fx_pitch", 0)
        karaoke = p.getBoolean("fx_karaoke", false)
        p.getString("kara_was", null)?.split("|")?.let { w ->
            // 노래방 화면에서 앱이 꺼졌던 경우
            karaoke = w[0] == "true"; pitchSemis = w.getOrNull(1)?.toIntOrNull() ?: 0
            p.edit().remove("kara_was").putBoolean("fx_karaoke", karaoke).putInt("fx_pitch", pitchSemis).apply()
        }
        karaokeLevel = p.getInt("fx_karaoke_level", 1)
        spin8d = p.getBoolean("fx_8d", false)
        spinLevel = p.getInt("fx_8d_level", 2)
        crossfeed = p.getBoolean("fx_cross", false)
        monoMix = p.getBoolean("fx_mono", false)
        reverb = p.getInt("fx_reverb", 0)
        evenLoudness = p.getBoolean("fx_even", false)
    }

    fun updatePitch(semis: Int) { pitchSemis = semis.coerceIn(-6, 6); prefs?.edit()?.putInt("fx_pitch", pitchSemis)?.apply() }
    fun updateKaraoke(v: Boolean) { karaoke = v; prefs?.edit()?.putBoolean("fx_karaoke", v)?.apply() }
    // ----- 노래방 화면: 들어가 있는 동안만 바꾸고, 도중에 앱이 꺼져도 다음에 원래대로 -----
    fun enterKaraoke() { prefs?.edit()?.putString("kara_was", "$karaoke|$pitchSemis")?.apply(); karaoke = true }
    /** 들어오기 전 키를 돌려줘요 */
    fun leaveKaraoke(): Int {
        val was = prefs?.getString("kara_was", null)?.split("|"); prefs?.edit()?.remove("kara_was")?.apply()
        updateKaraoke(was?.getOrNull(0) == "true")
        return was?.getOrNull(1)?.toIntOrNull() ?: 0
    }
    /** 노래방에서 곡마다 맞춘 키. 맞춘 적이 없으면 null */
    fun songKey(id: String): Int? = prefs?.takeIf { it.contains("songkey_$id") }?.getInt("songkey_$id", 0)
    fun saveSongKey(id: String, v: Int) { if (id.isNotEmpty()) prefs?.edit()?.putInt("songkey_$id", v)?.apply() }

    fun updateKaraokeLevel(v: Int) { karaokeLevel = v.coerceIn(0, 2); prefs?.edit()?.putInt("fx_karaoke_level", karaokeLevel)?.apply() }
    fun update8d(v: Boolean) { spin8d = v; prefs?.edit()?.putBoolean("fx_8d", v)?.apply() }
    fun updateSpinLevel(v: Int) { spinLevel = v.coerceIn(0, 2); prefs?.edit()?.putInt("fx_8d_level", spinLevel)?.apply() }
    fun updateCrossfeed(v: Boolean) { crossfeed = v; prefs?.edit()?.putBoolean("fx_cross", v)?.apply() }
    fun updateMonoMix(v: Boolean) { monoMix = v; prefs?.edit()?.putBoolean("fx_mono", v)?.apply() }
    fun updateReverb(i: Int) { reverb = i.coerceIn(0, reverbPresets.size - 1); prefs?.edit()?.putInt("fx_reverb", reverb)?.apply(); applyEffects() }
    fun updateEven(v: Boolean) { evenLoudness = v; prefs?.edit()?.putBoolean("fx_even", v)?.apply(); applyEffects() }

    /** 재생 서비스의 오디오 세션에 붙이기 */
    fun attach(sessionId: Int) {
        if (sessionId == session && (rv != null || dp != null)) { applyEffects(); return }
        release()
        session = sessionId
        applyEffects()
    }

    fun release() {
        runCatching { rv?.release() }
        runCatching { dp?.release() }
        rv = null
        dp = null
    }

    private fun applyEffects() {
        if (session == 0) return
        // 리버브
        runCatching {
            if (reverb > 0) {
                val r = rv ?: PresetReverb(0, session).also { rv = it }
                r.preset = reverbPresets[reverb]
                r.enabled = true
            } else rv?.enabled = false
        }
        // 음량 고르게
        if (Build.VERSION.SDK_INT >= 28) runCatching {
            if (evenLoudness) {
                val d = dp ?: buildDynamics(session).also { dp = it }
                d.enabled = true
            } else dp?.enabled = false
        }
    }

    /** 원래 소리와 비교하는 동안 안드로이드 효과도 쉬기 */
    fun mute(v: Boolean) { runCatching { rv?.enabled = !v && reverb > 0 }; if (Build.VERSION.SDK_INT >= 28) runCatching { dp?.enabled = !v && evenLoudness } }

    @androidx.annotation.RequiresApi(28)
    private fun buildDynamics(session: Int): DynamicsProcessing {
        val cfg = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            false, 0, true, 1, false, 0, true
        ).build()
        // 큰 소리는 눌러주고, 전체를 조금 올려서 작은 곡도 들리게
        cfg.setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(true, 20000f, 8f, 250f, 3.5f, -26f, 6f, -90f, 1f, 0f, 7f))
        cfg.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1.5f, 0f))
        return DynamicsProcessing(0, session, cfg)
    }

    // ================= 재생기 안의 처리기 =================

    /** 16비트 스테레오에서만 동작, 효과가 모두 꺼져 있으면 그대로 통과 */
    class Processor : BaseAudioProcessor() {
        private var vocal: VocalRemover? = null
        private var spinner: Spin8D? = null
        private var cross: Crossfeed? = null
        private var tone: ToneChain? = null
        private var toneAt = -1
        private var toneOn = false
        private var kOn = false
        private var sOn = false
        private var cOn = false

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
                return AudioProcessor.AudioFormat.NOT_SET
            }
            return inputAudioFormat
        }

        override fun onFlush() {
            val rate = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 44100
            vocal = VocalRemover(rate); spinner = Spin8D(rate); cross = Crossfeed(rate); tone = ToneChain(rate); toneAt = -1
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val size = inputBuffer.remaining()
            if (size == 0) return
            val out = replaceOutputBuffer(size)
            val inb = inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
            val v = vocal; val sp = spinner; val cf = cross
            val raw = Tone.raw // 원래 소리와 비교하는 중
            val k = karaoke && v != null && !raw && !Stems.live // AI로 나눈 곡은 이미 목소리가 빠져 있어요
            val spin = spin8d && sp != null && !raw
            val cr = crossfeed && !spin && cf != null && !raw // 8D와 같이 쓰면 효과가 서로 지워져요
            val mono = monoMix && !raw
            val tn = tone
            if (tn != null && toneAt != Tone.version) { toneAt = Tone.version; val p = Tone.plan(); toneOn = p != null; if (p != null) tn.set(p.first, p.second, p.third) }
            val tc = toneOn && tn != null && !raw
            // 켜는 순간 예전 소리가 섞여 나오지 않게 비우고 시작
            if (k && !kOn) v!!.reset()
            if (k) v!!.strength = karaokeLevel
            if (spin && !sOn) sp!!.reset()
            if (cr && !cOn) cf!!.reset()
            kOn = k; sOn = spin; cOn = cr
            if (raw && toneOn && Tone.rawGain < 0.99f) {
                // 보정한 소리와 크기를 맞춰서 비교해요. 크기가 다르면 큰 쪽이 무조건 좋게 들려요
                val g = Tone.rawGain
                while (inb.remaining() >= 2) out.putShort((inb.short * g).toInt().toShort())
            } else if (!k && !spin && !cr && !mono && !tc) {
                out.put(inb)
            } else {
                val lv = spinLevel
                while (inb.remaining() >= 4) {
                    var l = inb.short.toFloat()
                    var r = inb.short.toFloat()
                    if (k) { v!!.step(l, r); l = v.outA * 1.12f; r = v.outB * 1.12f }
                    if (spin) { sp!!.step(l, r, lv); l = sp.outA; r = sp.outB }
                    if (cr) { cf!!.step(l, r); l = cf.outA; r = cf.outB }
                    if (mono) { val m = (l + r) * 0.5f; l = m; r = m }
                    if (tc) { tn!!.step(l, r); l = tn.outA; r = tn.outB }
                    out.putShort(l.coerceIn(-32768f, 32767f).toInt().toShort())
                    out.putShort(r.coerceIn(-32768f, 32767f).toInt().toShort())
                }
            }
            val dull = k && v!!.monoSource
            if (dull != karaokeMono) karaokeMono = dull
            inputBuffer.position(inputBuffer.limit())
            out.flip()
        }

        override fun onReset() { vocal = null; spinner = null; cross = null; tone = null }
    }
}
