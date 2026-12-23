package com.example.ytplaylist

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 필터 하나: p 한 음역만, l 저음 쪽 전체, h 고음 쪽 전체 */
data class Band(val kind: Char, val hz: Float, val db: Float, val q: Float)

/** 이어폰 하나의 보정값 (AutoEq 자료, MIT 라이선스) */
data class Earphone(val name: String, val pre: Float, val bands: List<Band>) {
    companion object {
        fun parse(line: String): Earphone? {
            val p = line.split('|'); if (p.size != 3) return null
            return Earphone(p[0], p[1].toFloatOrNull() ?: return null, p[2].split(';').mapNotNull { x ->
                if (x.length < 5) return@mapNotNull null
                val v = x.drop(1).split(',').mapNotNull { it.toFloatOrNull() }
                if (v.size == 3) Band(x[0], v[0], v[1], v[2]) else null
            })
        }
    }
}

/** 필터 여러 개를 양쪽 귀에 차례로 + 소리가 깨지지 않게 막는 리미터 */
class ToneChain(private val rate: Int) {
    private class Bi(val c: DoubleArray) { var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        fun run(x: Double): Double { val y = c[0] * x + c[1] * x1 + c[2] * x2 - c[3] * y1 - c[4] * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y } }

    private var left = emptyArray<Bi>(); private var right = emptyArray<Bi>()
    private var pre = 1.0

    // 1.5ms 앞을 내다보고, 넘칠 것 같으면 미리 부드럽게 낮춰요
    private val dl = DoubleArray(LOOK); private val dr = DoubleArray(LOOK)
    private val need = DoubleArray(LOOK) { 1.0 }; private val box = DoubleArray(LOOK) { 1.0 }
    private var w = 0; private var sum = LOOK.toDouble(); private var hold = 1.0
    private val back = 1.0 / (0.12 * rate)

    var outA = 0f; private set
    var outB = 0f; private set

    fun set(l: List<Band>, r: List<Band>, preDb: Float) { left = make(l, left); right = make(r, right); pre = 10.0.pow(preDb / 20.0) }

    /** 값만 바뀌었으면 흐르던 소리를 이어받아 '틱' 소리가 안 나게 */
    private fun make(b: List<Band>, old: Array<Bi>): Array<Bi> {
        val use = b.filter { it.hz < rate * 0.46f && abs(it.db) > 0.05f }
        return Array(use.size) { i -> Bi(design(use[i], rate)).also { n -> if (old.size == use.size) { n.x1 = old[i].x1; n.x2 = old[i].x2; n.y1 = old[i].y1; n.y2 = old[i].y2 } } }
    }

    fun step(l: Float, r: Float) {
        var a = l * pre; var b = r * pre
        for (f in left) a = f.run(a)
        for (f in right) b = f.run(b)
        val top = max(abs(a), abs(b))
        need[w] = if (top > TOP) TOP / top else 1.0
        var m = 1.0; for (v in need) if (v < m) m = v
        hold = min(m, hold + back)
        sum += hold - box[w]; box[w] = hold
        val g = sum / LOOK
        val at = (w + 1) % LOOK
        val pa = dl[at]; val pb = dr[at]
        dl[w] = a; dr[w] = b; w = at
        outA = (pa * g).toFloat(); outB = (pb * g).toFloat()
    }

    companion object {
        private const val LOOK = 72
        private const val TOP = 32000.0

        fun design(b: Band, rate: Int): DoubleArray {
            val a = 10.0.pow(b.db / 40.0); val o = 2 * PI * b.hz / rate; val c = cos(o); val al = sin(o) / (2 * b.q)
            val r = 2 * sqrt(a) * al
            val (b0, b1, b2, a0, a1, a2) = when (b.kind) {
                'l' -> Six(a * (a + 1 - (a - 1) * c + r), 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - r), a + 1 + (a - 1) * c + r, -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - r)
                'h' -> Six(a * (a + 1 + (a - 1) * c + r), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - r), a + 1 - (a - 1) * c + r, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - r)
                else -> Six(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
            }
            return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
        private data class Six(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double)
    }
}

/**
 * 듣는 사람과 이어폰에 맞추는 소리.
 * - 이어폰 보정: 고른 모델의 치우친 소리를 바로잡기 (기기마다 따로)
 * - 내 귀에 맞추기: 잘 안 들리는 음역을 조금 키우기
 * - 작게 들어도 풍성하게: 음량이 작을수록 저음과 고음을 채우기
 */
object Tone {
    /** 누르고 있는 동안 모든 효과 끄기 (원래 소리와 비교) */
    var bypass by mutableStateOf(false); private set
    @Volatile var raw = false; private set

    var phone by mutableStateOf<Earphone?>(null); private set
    var phoneOn by mutableStateOf(true); private set
    /** 음역마다 [왼쪽, 오른쪽] 몇 dB 키울지. 아직 안 했으면 null */
    var ear by mutableStateOf<Pair<List<Float>, List<Float>>?>(null); private set
    var earOn by mutableStateOf(true); private set
    var fuller by mutableStateOf(false); private set

    val EAR_HZ = listOf(250, 500, 1000, 2000, 4000, 8000, 12000)
    /** 보통 귀가 겨우 듣는 크기 (ISO 389 계열의 어림값). 음역끼리 비교하는 데만 써요 */
    private val EAR_REF = floatArrayOf(18f, 11f, 5.5f, 4.5f, 9.5f, 17.5f, 27f)

    private var prefs: SharedPreferences? = null
    private var key by mutableStateOf("speaker")
    /** 원래 소리와 비교할 때 맞출 크기 */
    @Volatile var rawGain = 1f; private set
    @Volatile private var quiet = 0 // 가장 큰 음량보다 몇 dB 아래인지
    /** 값이 바뀔 때마다 늘어요. 처리기가 보고 필터를 새로 만들어요 */
    @Volatile var version = 0; private set
    private var list: List<Earphone>? = null

    fun load(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences("yt", Context.MODE_PRIVATE); prefs = p
        earOn = p.getBoolean("ear_on", true); fuller = p.getBoolean("fuller", false)
        ear = p.getString("ear", null)?.split("|")?.map { s -> s.split(",").mapNotNull { it.toFloatOrNull() } }?.takeIf { it.size == 2 && it.all { x -> x.size == EAR_HZ.size } }?.let { it[0] to it[1] }
        onDevice(key)
    }

    fun onDevice(k: String) {
        key = k
        phone = prefs?.getString("phone_$k", null)?.let(Earphone::parse)
        phoneOn = prefs?.getBoolean("phone_on_$k", true) ?: true
        version++
    }

    val isPhone: Boolean get() = key != "speaker"

    fun choose(e: Earphone?) { phone = e; phoneOn = true; prefs?.edit()?.apply { if (e == null) remove("phone_$key") else putString("phone_$key", line(e)); putBoolean("phone_on_$key", true) }?.apply(); version++ }
    fun updatePhoneOn(v: Boolean) { phoneOn = v; prefs?.edit()?.putBoolean("phone_on_$key", v)?.apply(); version++ }
    fun updateEarOn(v: Boolean) { earOn = v; prefs?.edit()?.putBoolean("ear_on", v)?.apply(); version++ }
    fun updateFuller(v: Boolean) { fuller = v; prefs?.edit()?.putBoolean("fuller", v)?.apply(); version++ }
    fun saveEar(l: List<Float>, r: List<Float>) { ear = l to r; earOn = true; prefs?.edit()?.putString("ear", l.joinToString(",") + "|" + r.joinToString(","))?.putBoolean("ear_on", true)?.apply(); version++ }
    fun clearEar() { ear = null; prefs?.edit()?.remove("ear")?.apply(); version++ }
    fun hear(original: Boolean) { bypass = original; raw = original }

    private fun line(e: Earphone) = "${e.name}|${e.pre}|" + e.bands.joinToString(";") { "${it.kind}${it.hz},${it.db},${it.q}" }

    /** 모델 목록 (6천여 개, 처음 열 때 한 번 읽어요) */
    fun phones(ctx: Context): List<Earphone> = list ?: GZIPInputStream(ctx.assets.open("earphones.bin")).bufferedReader().useLines { s -> s.mapNotNull(Earphone::parse).toList() }.also { list = it }

    fun find(all: List<Earphone>, q: String): List<Earphone> {
        val words = q.lowercase().replace(Regex("(?<=[가-힣])(?=[a-z0-9])|(?<=[a-z0-9])(?=[가-힣])"), " ").map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.flatMap { w -> KO[w]?.split(' ') ?: listOf(w) }
        if (words.isEmpty()) return emptyList()
        val whole = words.joinToString("")
        fun flat(e: Earphone) = e.name.lowercase().replace("-", "").replace(" ", "")
        // 적은 말이 붙어 있는 모델 먼저, 그다음 이름이 짧은 것부터
        return all.filter { e -> val n = flat(e); words.all { it in n } }.sortedBy { (if (whole in flat(it)) 0 else 1000) + it.name.length }
    }
    private val KO = mapOf("에어팟" to "airpods", "에어팟프로" to "airpods pro", "프로" to "pro", "맥스" to "max", "갤럭시" to "galaxy", "버즈" to "buds", "갤럭시버즈" to "galaxy buds", "버즈프로" to "buds pro", "라이브" to "live", "플러스" to "plus", "소니" to "sony", "보스" to "bose", "젠하이저" to "sennheiser", "삼성" to "samsung", "애플" to "apple", "비츠" to "beats", "샤오미" to "xiaomi", "오디오테크니카" to "audiotechnica", "슈어" to "shure", "이어팟" to "earpods", "낫싱" to "nothing", "마샬" to "marshall")

    /** 겨우 들린 크기(dB, 양쪽) → 음역마다 키울 양. 전체가 다 작은 건 음량 문제라 빼고, 들쭉날쭉한 만큼의 절반만 */
    fun fit(heard: List<Float>, both: List<Float>): List<Float> {
        val off = both.mapIndexed { i, v -> v - EAR_REF[i % EAR_REF.size] }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
        val raw = heard.mapIndexed { i, v -> (v - EAR_REF[i] - off) * 0.5f }
        // 한 번 잘못 누른 게 크게 튀지 않게 옆 음역과 섞어요
        return raw.indices.map { i -> (raw[i] * 0.6f + (raw[max(0, i - 1)] + raw[min(raw.size - 1, i + 1)]) * 0.2f).coerceIn(-3f, 9f) }
    }

    /** 작은 음량에서 채울 양 (저음 dB, 고음 dB). 저음만 많이 채우면 먹먹해져서 비슷하게 채워요 */
    fun fill(quietDb: Int): Pair<Float, Float> { val x = (quietDb - 10).coerceIn(0, 34).toFloat(); return x * 0.15f to x * 0.12f }

    /** 지금 켜진 것들을 필터로. 켜진 게 없으면 null */
    fun plan(): Triple<List<Band>, List<Band>, Float>? {
        val l = ArrayList<Band>(); val r = ArrayList<Band>(); var pre = 0f
        phone?.takeIf { phoneOn && isPhone }?.let { l += it.bands; r += it.bands; pre += it.pre }
        ear?.takeIf { earOn && isPhone }?.let { (a, b) ->
            EAR_HZ.forEachIndexed { i, hz -> l += Band('p', hz.toFloat(), a[i], 1.1f); r += Band('p', hz.toFloat(), b[i], 1.1f) }
            pre -= max(a.max(), b.max()).coerceAtLeast(0f) * 0.6f
        }
        if (fuller) { val (lo, hi) = fill(quiet); if (lo > 0.4f) { for (x in listOf(l, r)) { x += Band('l', 110f, lo, 0.7f); x += Band('h', 6000f, hi, 0.7f) }; pre -= lo * 0.25f } }
        if (l.isEmpty() && r.isEmpty()) { rawGain = 1f; return null }
        rawGain = 10f.pow((pre + (loudness(l) + loudness(r)) / 2) / 20f).coerceIn(0.1f, 1f)
        return Triple(l, r, pre)
    }

    /** 필터들이 전체 크기를 몇 dB쯤 바꾸는지 (사람 귀에 크기로 느껴지는 음역의 평균) */
    fun loudness(b: List<Band>): Float {
        val c = b.map { ToneChain.design(it, 48000) }
        return listOf(125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0).map { hz ->
            val w = 2 * PI * hz / 48000
            c.sumOf { k ->
                val a = k[0] + k[1] * cos(w) + k[2] * cos(2 * w); val x = k[1] * sin(w) + k[2] * sin(2 * w)
                val d = 1 + k[3] * cos(w) + k[4] * cos(2 * w); val y = k[3] * sin(w) + k[4] * sin(2 * w)
                10 * log10((a * a + x * x) / (d * d + y * y))
            }
        }.average().toFloat()
    }

    /** 블루투스 이름으로 모델 짐작하기. "민수의 Galaxy Buds3 Pro (1A2B)" 같은 이름도요. 확실하지 않으면 null */
    fun guess(all: List<Earphone>, device: String): Earphone? {
        val n = device.substringBefore(" (").substringAfter("'s ").substringAfter("’s ").substringAfter("의 ").trim()
        val q = n.lowercase().filter { it.isLetterOrDigit() }
        // 짧거나 숫자가 없는 이름("AirPods", "BT")은 어느 모델인지 몰라요
        if (q.length < 6 || !(n.any { it.isDigit() } || q.endsWith("pro") || q.endsWith("max") || q.endsWith("plus") || q.endsWith("live"))) return null
        fun flat(e: Earphone) = e.name.lowercase().filter { it.isLetterOrDigit() }
        return all.filter { flat(it.copy(name = it.name.substringBefore(" ("))).endsWith(q) }.minByOrNull { it.name.length }
    }

    private var at = -10_000L
    /** 재생 서비스가 가끔 불러요: 기기 음량이 바뀌면 채우는 양도 바꾸기 */
    fun watchVolume(ctx: Context) {
        val now = SystemClock.elapsedRealtime(); if (!fuller || now - at < 700L) return
        at = now
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val s = AudioManager.STREAM_MUSIC; val cur = am.getStreamVolume(s); val top = am.getStreamMaxVolume(s)
        if (cur <= 0 || top <= 0) return
        val d = if (Build.VERSION.SDK_INT >= 28) am.getStreamVolumeDb(s, top, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) - am.getStreamVolumeDb(s, cur, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) else -40f * log10(cur / top.toFloat())
        val q = if (d.isFinite()) d.toInt().coerceIn(0, 60) else 0
        if (abs(q - quiet) >= 2) { quiet = q; version++ }
    }
}
