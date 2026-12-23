package com.example.ytplaylist

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C

/** 이퀄라이저 / 저음 강화 / 음량 키우기 (재생 중인 소리에 바로 적용) */
object AudioFx {
    var available by mutableStateOf(false)
    var fxOn by mutableStateOf(false)
    var minLevel by mutableIntStateOf(-1500)
    var maxLevel by mutableIntStateOf(1500)
    val freqs = mutableStateListOf<Int>()
    val levels = mutableStateListOf<Int>()
    var presets by mutableStateOf<List<String>>(emptyList())
    var bass by mutableIntStateOf(0)
    var boost by mutableIntStateOf(0)

    private var eq: Equalizer? = null
    private var bassFx: BassBoost? = null
    private var loudFx: LoudnessEnhancer? = null
    private var prefs: SharedPreferences? = null
    private var savedLevels: List<Int> = emptyList()

    fun load(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences("yt", Context.MODE_PRIVATE)
        prefs = p
        fxOn = p.getBoolean("fx_enabled", false)
        perDevice = p.getBoolean("fx_per_device", true)
        bass = p.getInt("fx_bass", 0)
        boost = p.getInt("fx_boost", 0)
        savedLevels = (p.getString("fx_levels", "") ?: "").split(",").mapNotNull { it.toIntOrNull() }
    }

    fun attach(ctx: Context, sessionId: Int) {
        if (prefs == null) load(ctx)
        release()
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        try {
            val q = Equalizer(0, sessionId)
            val n = q.numberOfBands.toInt()
            val range = q.bandLevelRange
            minLevel = range[0].toInt()
            maxLevel = range[1].toInt()
            freqs.clear()
            levels.clear()
            for (b in 0 until n) {
                freqs.add(q.getCenterFreq(b.toShort()) / 1000)
                levels.add(savedLevels.getOrNull(b) ?: q.getBandLevel(b.toShort()).toInt())
            }
            presets = (0 until q.numberOfPresets.toInt()).map { q.getPresetName(it.toShort()) }
            eq = q
            available = true
        } catch (e: Throwable) {
            eq = null
        }
        try { bassFx = BassBoost(0, sessionId) } catch (e: Throwable) { bassFx = null }
        try { loudFx = LoudnessEnhancer(sessionId) } catch (e: Throwable) { loudFx = null }
        applyAll()
    }

    fun release() {
        try { eq?.release() } catch (e: Throwable) {}
        try { bassFx?.release() } catch (e: Throwable) {}
        try { loudFx?.release() } catch (e: Throwable) {}
        eq = null
        bassFx = null
        loudFx = null
        available = false
    }

    private fun applyAll() {
        try {
            eq?.let { q ->
                levels.forEachIndexed { b, v ->
                    q.setBandLevel(b.toShort(), v.coerceIn(minLevel, maxLevel).toShort())
                }
                q.setEnabled(fxOn)
            }
        } catch (e: Throwable) {}
        try {
            bassFx?.let { b ->
                if (b.strengthSupported) b.setStrength(bass.toShort())
                b.setEnabled(fxOn && bass > 0)
            }
        } catch (e: Throwable) {}
        try {
            loudFx?.let { l ->
                l.setTargetGain(boost)
                l.setEnabled(fxOn && boost > 0)
            }
        } catch (e: Throwable) {}
    }

    // ---------------- 기기별 소리 설정 ----------------
    var perDevice by mutableStateOf(true)
        private set
    /** 지금 소리가 나가는 기기 이름 (화면에 보여줘요) */
    var device by mutableStateOf("스피커")
        private set
    private var deviceKey = ""

    fun updatePerDevice(v: Boolean) { perDevice = v; prefs?.edit()?.putBoolean("fx_per_device", v)?.apply(); if (v) saveDevice() }

    private fun saveDevice() {
        if (!perDevice || deviceKey.isEmpty()) return
        val l = if (levels.isNotEmpty()) levels.toList() else savedLevels
        prefs?.edit()?.putString("fx_dev_$deviceKey", "$fxOn;$bass;$boost;${l.joinToString(",")}")?.apply()
    }

    /** 이어폰·스피커가 바뀌면 그 기기에서 쓰던 설정으로 */
    fun onDevicesChanged(ctx: Context) {
        val am = ctx.getSystemService(android.media.AudioManager::class.java) ?: return
        val outs = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
        fun of(vararg t: Int) = outs.firstOrNull { it.type in t }
        val bt = of(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* BLE_HEADSET */, 27 /* BLE_SPEAKER */)
        val wired = of(android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_USB_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_DEVICE)
        val name = when { bt != null -> bt.productName?.toString()?.ifBlank { null } ?: "블루투스"; wired != null -> "유선 이어폰"; else -> "스피커" }
        val key = when { bt != null -> "bt_$name"; wired != null -> "wired"; else -> "speaker" }
        if (key == deviceKey) return
        if (deviceKey.isNotEmpty()) saveDevice()
        deviceKey = key
        device = name
        Tone.onDevice(key)
        if (!perDevice) return
        val v = prefs?.getString("fx_dev_$key", null)?.split(";") ?: return
        if (v.size < 4) return
        fxOn = v[0] == "true"; bass = v[1].toIntOrNull() ?: 0; boost = v[2].toIntOrNull() ?: 0
        savedLevels = v[3].split(",").mapNotNull { it.toIntOrNull() }
        savedLevels.forEachIndexed { i, x -> if (i in levels.indices) levels[i] = x }
        save()
        applyAll()
    }

    private fun save() {
        savedLevels = levels.toList().ifEmpty { savedLevels }
        prefs?.edit()
            ?.putBoolean("fx_enabled", fxOn)
            ?.putInt("fx_bass", bass)
            ?.putInt("fx_boost", boost)
            ?.putString("fx_levels", savedLevels.joinToString(","))
            ?.apply()
        saveDevice()
    }

    /** 원래 소리와 비교하는 동안 잠깐 끄기 */
    fun mute(v: Boolean) { if (v) { runCatching { eq?.setEnabled(false) }; runCatching { bassFx?.setEnabled(false) }; runCatching { loudFx?.setEnabled(false) } } else applyAll() }

    fun updateOn(v: Boolean) { fxOn = v; save(); applyAll() }

    fun updateLevel(band: Int, v: Int) {
        if (band !in levels.indices) return
        levels[band] = v
        save()
        applyAll()
    }

    fun usePreset(i: Int) {
        val q = eq ?: return
        try {
            q.usePreset(i.toShort())
            for (b in levels.indices) levels[b] = q.getBandLevel(b.toShort()).toInt()
            save()
            applyAll()
        } catch (e: Throwable) {}
    }

    fun resetLevels() {
        for (b in levels.indices) levels[b] = 0
        save()
        applyAll()
    }

    fun updateBass(v: Int) { bass = v; save(); applyAll() }
    fun updateBoost(v: Int) { boost = v; save(); applyAll() }
}
