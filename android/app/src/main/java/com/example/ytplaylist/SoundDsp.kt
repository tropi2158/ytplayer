package com.example.ytplaylist

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 목소리 빼기 (노래방).
 * 왼쪽-오른쪽을 단순히 빼면 이어폰에서 목소리 울림이 그대로 남아요. 그래서 소리를 주파수로 나눠
 * '양쪽에 똑같이 들어 있는 성분(가운데 목소리)'만 골라 빼고, 저음과 양옆 악기는 스테레오 그대로 둬요.
 * 짧게 치는 소리(드럼)는 남기고([hit]), 어느 음역도 다른 음역보다 더 줄지 않게 맞춰요([balance]).
 * 값은 진짜 노래에 AI로 나눈 반주를 정답으로 두고 골랐어요. 만들어 낸 시험 소리로만 고르면 실제 노래에서 먹먹해져요.
 * 결과는 [SIZE] 샘플만큼(약 46ms) 늦게 나와요. 안드로이드에 기대지 않는 순수 계산이라 단위 테스트로 확인해요.
 */
class VocalRemover(private val rate: Int) {
    companion object { const val SIZE = 2048; const val HOP = 512; private const val PAST = 11; private const val WIDE = 31; private const val TAP = 64; private const val BANDS = 7 }

    private val win = FloatArray(SIZE) { sqrt(0.5 - 0.5 * cos(2.0 * PI * it / SIZE)).toFloat() }
    private val cosT = FloatArray(SIZE / 2) { cos(2.0 * PI * it / SIZE).toFloat() }
    private val sinT = FloatArray(SIZE / 2) { -sin(2.0 * PI * it / SIZE).toFloat() }
    private val inL = FloatArray(SIZE); private val inR = FloatArray(SIZE)
    private val outL = FloatArray(SIZE); private val outR = FloatArray(SIZE)
    private val re = FloatArray(SIZE); private val im = FloatArray(SIZE)
    private var fill = 0
    private var sideRatio = 0.1f

    /** 빼는 세기: 0 자연스럽게(반주 위주), 1 보통, 2 깨끗하게(목소리를 가장 많이) */
    var strength = 1
    internal var drumKeep = floatArrayOf(0.8f, 0.55f, 0.2f)
    internal var depth = floatArrayOf(0.85f, 1f, 1f)
    /** 얼마나 가운데에 있어야 목소리로 볼지: 여기부터 빼기 시작해서 [nearTo]면 끝까지 빼요 */
    internal var nearFrom = floatArrayOf(0.7f, 0.6f, 0.5f)
    internal var nearTo = floatArrayOf(1f, 0.95f, 0.85f)
    internal var bass = 0.35f

    /** 목소리는 110Hz 위에서만 빼요 */
    private val low = FloatArray(SIZE / 2 + 1) { ((it.toFloat() * rate / SIZE - 110f) / 90f).coerceIn(0f, 1f) }

    // ----- '탁' 하고 시작했는지: 북은 1~2ms 만에 커지고, ㅅ·ㅊ 발음은 천천히 커져요 -----
    private val kHigh = (1.0 - Math.exp(-2.0 * PI * 2500.0 / rate)).toFloat()
    private var hpA = 0f; private var hpB = 0f
    private var blockE = 0f; private var blockN = 0; private var calm = 0f
    private var sinceTap = 1 shl 20

    private fun listen(m: Float) {
        hpA += (m - hpA) * kHigh; val h = m - hpA
        hpB += (h - hpB) * kHigh; val x = h - hpB
        blockE += x * x; sinceTap++
        if (++blockN == TAP) {
            if (blockE > calm * 6f && blockE > TAP * 2500f) sinceTap = 0
            calm += (blockE - calm) * 0.25f
            blockE = 0f; blockN = 0
        }
    }

    // ----- 타악기 가려내기: 목소리는 시간으로 이어지고, 타악기는 주파수로 넓게 퍼져요 -----
    private val half = SIZE / 2 + 1
    private val past = Array(PAST) { FloatArray(half) }
    private var pastAt = 0
    private val hit = FloatArray(half)
    private val hitLo = (1500f * SIZE / rate).toInt(); private val hitHi = min(half, (9000f * SIZE / rate).toInt())
    private val sortT = FloatArray(PAST); private val sortF = FloatArray(WIDE)

    // ----- 얼마나 가운데에 있는 소리인지: 앞 두 조각, 옆 칸과 함께 봐야 물소리 같은 잡음이 안 생겨요 -----
    private val both = Array(3) { FloatArray(half) }; private val same = Array(3) { FloatArray(half) }
    private var ring = 0
    private val center = FloatArray(half)

    private fun findCenter(lv: Int) {
        val e = both[ring]; val c = same[ring]; ring = (ring + 1) % 3
        for (k in 0 until half) {
            val j = (SIZE - k) and (SIZE - 1)
            val lr = (re[k] + re[j]) * 0.5f; val li = (im[k] - im[j]) * 0.5f
            val rr = (im[k] + im[j]) * 0.5f; val ri = (re[j] - re[k]) * 0.5f
            e[k] = lr * lr + li * li + rr * rr + ri * ri; c[k] = 2f * (lr * rr + li * ri)
        }
        val from = nearFrom[lv]; val span = nearTo[lv] - from
        for (k in 0 until half) {
            var a = 1e-6f; var b = 0f
            for (i in max(0, k - 1)..min(half - 1, k + 1)) { a += both[0][i] + both[1][i] + both[2][i]; b += same[0][i] + same[1][i] + same[2][i] }
            center[k] = ((b / a - from) / span).coerceIn(0f, 1f)
        }
    }

    // ----- 음역 균형: 어느 음역이 더 많이 빠졌으면 그만큼 채우고, 덜 빠졌으면 줄이기 -----
    private val before = FloatArray(BANDS); private val after = FloatArray(BANDS)
    private var lowGain = 1f; private var loud = 1f
    private val gain = FloatArray(BANDS) { 1f }
    private val lift = FloatArray(half) { 1f }
    /** 200Hz부터 한 옥타브씩 */
    private val octave = FloatArray(half) { (kotlin.math.log2(max(1f, it.toFloat() * rate / SIZE) / 200f)).coerceIn(-1f, BANDS - 1f) }

    /** 원본이 모노라 목소리만 가려낼 수 없는 곡 */
    val monoSource: Boolean get() = sideRatio < 0.0015f

    fun reset() {
        inL.fill(0f); inR.fill(0f); outL.fill(0f); outR.fill(0f); fill = 0; sideRatio = 0.1f
        past.forEach { it.fill(0f) }; hit.fill(0f); before.fill(0f); after.fill(0f); lowGain = 1f; loud = 1f; both.forEach { it.fill(0f) }; same.forEach { it.fill(0f) }; gain.fill(1f); lift.fill(1f)
        hpA = 0f; hpB = 0f; blockE = 0f; blockN = 0; calm = 0f; sinceTap = 1 shl 20
    }

    /** 한 샘플 넣고 한 샘플 꺼내기. 결과는 [outA], [outB] */
    var outA = 0f; private set
    var outB = 0f; private set

    fun step(l: Float, r: Float) {
        inL[SIZE - HOP + fill] = l
        inR[SIZE - HOP + fill] = r
        listen((l + r) * 0.5f)
        outA = outL[fill]; outB = outR[fill]
        if (++fill == HOP) { fill = 0; frame() }
    }

    private fun median(a: FloatArray): Float {
        for (i in 1 until a.size) { val v = a[i]; var j = i - 1; while (j >= 0 && a[j] > v) { a[j + 1] = a[j]; j-- }; a[j + 1] = v }
        return a[a.size / 2]
    }

    private fun bin(hz: Float) = (hz * SIZE / rate).toInt().coerceIn(1, half - 1)

    /** 조금 전보다 얼마나 커졌는지 (이 음역 평균) */
    private fun rise(now: FloatArray, old: FloatArray, from: Float, to: Float): Float {
        val a = bin(from); val b = max(a + 1, bin(to)); var s = 0f
        for (k in a until b) s += max(0f, now[k] - old[k])
        return s / (b - a)
    }

    private fun level(x: FloatArray, from: Float, to: Float): Float {
        val a = bin(from); val b = max(a + 1, bin(to)); var s = 0f
        for (k in a until b) s += x[k]
        return s / (b - a)
    }

    /** 낮은 음역이 고르게 찼으면 1에 가깝고(북), 배음만 뾰족하면 작아요(노래) */
    private fun flat(now: FloatArray, old: FloatArray): Float {
        val a = bin(250f); val b = bin(1500f); var ln = 0f; var s = 0f
        for (k in a until b) { val v = max(now[k] * 0.1f, now[k] - old[k]); ln += kotlin.math.ln(v + 1e-3f); s += v }
        return kotlin.math.exp(ln / (b - a)) / (s / (b - a) + 1e-3f)
    }

    private fun findHits() {
        val now = past[pastAt]
        for (k in 0 until half) {
            val j = (SIZE - k) and (SIZE - 1)
            val sr = (re[k] + re[j] + im[k] + im[j]) * 0.5f; val si = (im[k] - im[j] + re[j] - re[k]) * 0.5f
            now[k] = sqrt(sr * sr + si * si)
        }
        pastAt = (pastAt + 1) % PAST
        var wide = 0f
        for (k in 0 until half) {
            // 넓게 본 값은 천천히 변해서 네 칸마다 한 번이면 충분해요
            if (k and 3 == 0) {
                for (i in 0 until WIDE) sortF[i] = now[(k + i - WIDE / 2).coerceIn(0, half - 1)]
                wide = median(sortF)
            }
            for (i in 0 until PAST) sortT[i] = past[i][k]
            val long = median(sortT) * 2f
            val p = wide * wide * wide * wide; val h = long * long
            hit[k] = p / (p + h * h + 1e-6f)
        }
        // 북은 높은 음까지 한꺼번에 울려요. 넓게 퍼지지 않았으면 목소리로 보고 남기지 않아요
        var sum = 0f
        for (k in hitLo until hitHi) sum += hit[k]
        val gate = ((sum / (hitHi - hitLo) - 0.35f) / 0.3f).coerceIn(0f, 1f)
        // 친 순간부터 약 0.1초 동안만
        val tap = (1f - (sinceTap - SIZE * 1.5f) / (SIZE * 1f)).coerceIn(0f, 1f)
        // 카·타 같은 소리도 '탁' 하고 시작해요. 하지만 2~5kHz에만 몰려 있어서,
        // 스네어(낮은 몸통이 고르게 같이 울림)나 하이햇(8kHz 위가 셈)과는 달라요
        val old = past[(pastAt + PAST - 5) % PAST]
        val mid = rise(now, old, 2000f, 5000f) + 1e-3f
        val body = rise(now, old, 200f, 1000f) / mid
        val top = rise(now, old, 8000f, 13000f) / mid
        // 이어지던 노래·랩은 빼고 새로 커진 소리만 봐요
        val snare = ((body - 0.25f) / 0.3f).coerceIn(0f, 1f) * ((flat(now, old) - 0.28f) / 0.14f).coerceIn(0f, 1f)
        // 킥: 목소리에는 없는 120Hz 아래가 같이 '쿵' 해요
        val sub = rise(now, old, 35f, 120f); val was = level(old, 35f, 120f)
        val kick = ((sub / (was + 1e-3f) - 0.5f) / 0.7f).coerceIn(0f, 1f) * ((sub / mid - 1.5f) / 2f).coerceIn(0f, 1f)
        val hat = ((top - 0.45f) / 0.35f).coerceIn(0f, 1f)
        for (k in 0 until half) {
            val up = ((k.toFloat() * rate / SIZE - 5000f) / 1500f).coerceIn(0f, 1f)
            hit[k] = max(hit[k] * gate * tap * max(snare, hat * up), hit[k] * kick * tap)
        }
    }

    private fun balance() {
        // 200Hz~6kHz가 평균 얼마나 남았는지를 기준으로
        var ln = 0f; var n = 0
        for (b in 1..5) if (before[b] > 1f) { ln += kotlin.math.ln((after[b] / before[b]).coerceIn(1e-4f, 1f)); n++ }
        val rest = if (n > 0) kotlin.math.exp(ln / n) else 1f
        for (b in 0 until BANDS) gain[b] = if (before[b] > 1f) sqrt(rest / (after[b] / before[b]).coerceIn(1e-4f, 1f)).coerceIn(0.5f, 2f) else 1f
        // 목소리 자리가 비면 저음만 도드라져서 먹먹하게 들려요. 비트가 약해지지 않을 만큼만 같이 낮추고, 전체를 그만큼 키워요
        lowGain = Math.pow(rest.toDouble(), 0.5 * bass).toFloat().coerceIn(0.75f, 1f); loud = 1f / lowGain
        for (k in 0 until half) {
            val o = octave[k]
            lift[k] = loud * if (o <= 0f) lowGain + (gain[0] - lowGain) * (o + 1f) else { val i = min(o.toInt(), BANDS - 2); gain[i] + (gain[i + 1] - gain[i]) * (o - i) }
        }
    }

    private fun frame() {
        for (i in 0 until SIZE) { re[i] = inL[i] * win[i]; im[i] = inR[i] * win[i] }
        fft(re, im, false)
        // 왼쪽을 실수, 오른쪽을 허수에 넣어 한 번에 변환했어요 → 둘로 나눠 처리하고 다시 합쳐요
        findHits()
        val lv = strength.coerceIn(0, 2)
        findCenter(lv)
        // 양쪽 차이가 거의 없는 곡은 가운데를 다 빼면 남는 게 없어서 조금 남겨요
        val keep = 0.35f * (1f - (sideRatio / 0.02f).coerceIn(0f, 1f))
        for (b in 0 until BANDS) { before[b] *= 0.988f; after[b] *= 0.988f }
        var sumE = 1e-9f; var difE = 0f
        val mono = monoSource
        for (k in 0..SIZE / 2) {
            val j = (SIZE - k) and (SIZE - 1)
            val lr = (re[k] + re[j]) * 0.5f; val li = (im[k] - im[j]) * 0.5f
            val rr = (im[k] + im[j]) * 0.5f; val ri = (re[j] - re[k]) * 0.5f
            val sr = lr + rr; val si = li + ri
            val dr = lr - rr; val di = li - ri
            sumE += sr * sr + si * si; difE += dr * dr + di * di
            val drum = 1f - drumKeep[lv] * hit[k]
            // 가운데 성분(두 귀의 평균)만 빼고 양옆 차이는 건드리지 않아요. 모노 곡은 이어지는 소리만 조금
            val cut = 0.5f * low[k] * drum * if (mono) 0.7f else depth[lv] * center[k] * (1f - keep)
            var nlr = lr - cut * sr; var nli = li - cut * si; var nrr = rr - cut * sr; var nri = ri - cut * si
            val o = octave[k]
            if (o >= -0.5f) { val i = min((o + 0.5f).toInt(), BANDS - 1); before[i] += lr * lr + li * li + rr * rr + ri * ri; after[i] += nlr * nlr + nli * nli + nrr * nrr + nri * nri }
            val up = lift[k]
            nlr *= up; nli *= up; nrr *= up; nri *= up
            re[k] = nlr - nri; im[k] = nli + nrr
            if (j != k) { re[j] = nlr + nri; im[j] = nrr - nli }
        }
        balance()
        sideRatio += (difE / sumE - sideRatio) * 0.02f
        fft(re, im, true)
        System.arraycopy(outL, HOP, outL, 0, SIZE - HOP); System.arraycopy(outR, HOP, outR, 0, SIZE - HOP)
        for (i in SIZE - HOP until SIZE) { outL[i] = 0f; outR[i] = 0f }
        for (i in 0 until SIZE) { outL[i] += re[i] * win[i] * 0.5f; outR[i] += im[i] * win[i] * 0.5f }
        System.arraycopy(inL, HOP, inL, 0, SIZE - HOP); System.arraycopy(inR, HOP, inR, 0, SIZE - HOP)
    }

    private fun fft(x: FloatArray, y: FloatArray, inverse: Boolean) {
        val n = SIZE
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val a = x[i]; x[i] = x[j]; x[j] = a; val b = y[i]; y[i] = y[j]; y[j] = b }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2; val st = n / len
            var i = 0
            while (i < n) {
                var t = 0
                for (k in i until i + half) {
                    val c = cosT[t]; val s = if (inverse) -sinT[t] else sinT[t]
                    val xr = x[k + half] * c - y[k + half] * s
                    val xi = x[k + half] * s + y[k + half] * c
                    x[k + half] = x[k] - xr; y[k + half] = y[k] - xi
                    x[k] += xr; y[k] += xi
                    t += st
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) { val g = 1f / n; for (i in 0 until n) { x[i] *= g; y[i] *= g } }
    }
}

/**
 * 8D: 소리가 머리 둘레를 한 바퀴씩 돌아요.
 * 좌우 크기만 바꾸면 약하게 들려서, 먼 쪽 귀에는 늦게(최대 0.7ms)·작게·먹먹하게 들리게 하고 뒤로 갈 때는 고음을 줄여요.
 * 저음은 가운데에 남겨 둬서 어지럽지 않아요.
 */
class Spin8D(private val rate: Int) {
    private val buf = FloatArray(8192)
    private var w = 0
    private var phase = 0.0
    private var low = 0f; private var lpL = 0f; private var lpR = 0f; private var bk = 0f
    private val kLow = k(140f); private val kFar = k(1500f); private val kBack = k(3200f)
    private fun k(hz: Float) = (1.0 - Math.exp(-2.0 * PI * hz / rate)).toFloat()

    var outA = 0f; private set
    var outB = 0f; private set

    fun reset() { buf.fill(0f); w = 0; phase = 0.0; low = 0f; lpL = 0f; lpR = 0f; bk = 0f }

    private fun at(delay: Float): Float {
        val i = delay.toInt(); val f = delay - i
        val m = buf.size - 1
        return buf[(w - i) and m] * (1f - f) + buf[(w - i - 1) and m] * f
    }

    /** level: 0 은은하게, 1 보통, 2 강하게 */
    fun step(l: Float, r: Float, level: Int) {
        val depth = when (level) { 0 -> 0.55f; 1 -> 0.80f; else -> 0.96f }
        val turn = when (level) { 0 -> 12.0; 1 -> 9.0; else -> 7.0 }
        val mid = (l + r) * 0.5f
        low += (mid - low) * kLow
        w = (w + 1) and (buf.size - 1)
        buf[w] = mid - low
        phase += 2.0 * PI / (turn * rate); if (phase > 2.0 * PI) phase -= 2.0 * PI
        val s = sin(phase).toFloat()          // -1 왼쪽 ~ 1 오른쪽
        val back = max(0f, -cos(phase).toFloat())
        val far = 0.0007f * rate * depth
        var a = at(1f + far * max(0f, s))     // 왼쪽 귀
        var b = at(1f + far * max(0f, -s))    // 오른쪽 귀
        lpL += (a - lpL) * kFar; lpR += (b - lpR) * kFar
        val sl = max(0f, s) * depth; val sr = max(0f, -s) * depth
        a += (lpL - a) * sl; b += (lpR - b) * sr            // 머리에 가려진 쪽은 먹먹하게
        a *= (1f - 0.88f * sl) * (1f + 0.30f * sr); b *= (1f - 0.88f * sr) * (1f + 0.30f * sl)
        // 뒤로 갈수록 고음이 줄고 살짝 멀어져요
        val avg = (a + b) * 0.5f
        bk += (avg - bk) * kBack
        val hush = 0.6f * back * depth
        a += (bk - avg) * hush; b += (bk - avg) * hush
        val dist = 1f - 0.18f * back * depth
        // 방 울림 한 번: 반대쪽에서 아주 작게
        val wall = at(0.019f * rate) * 0.16f * depth
        val keep = 1f - depth                                // 원래 스테레오를 조금 남겨요
        outA = low * 1.05f + (a * dist + wall * max(0f, s)) * 1.12f + (l - mid) * (0.12f + 0.4f * keep)
        outB = low * 1.05f + (b * dist + wall * max(0f, -s)) * 1.12f + (r - mid) * (0.12f + 0.4f * keep)
    }
}

/** 편안한 이어폰: 스피커로 들을 때처럼 반대쪽 소리를 조금 섞어서, 한쪽 귀에만 꽂히는 소리의 피로를 줄여요 */
class Crossfeed(rate: Int) {
    private val d = max(1, (0.0003f * rate).toInt())
    private val bl = FloatArray(64); private val br = FloatArray(64)
    private var w = 0
    private var fl = 0f; private var fr = 0f
    private val k = (1.0 - Math.exp(-2.0 * PI * 700.0 / rate)).toFloat()
    var outA = 0f; private set
    var outB = 0f; private set

    fun reset() { bl.fill(0f); br.fill(0f); fl = 0f; fr = 0f; w = 0 }

    fun step(l: Float, r: Float) {
        bl[w] = l; br[w] = r
        val i = (w - min(d, 63)) and 63
        fl += (bl[i] - fl) * k; fr += (br[i] - fr) * k
        w = (w + 1) and 63
        // 건너편 저음을 섞은 만큼 내 쪽 저음을 덜어요. 그래야 가운데 소리의 고음이 줄어 보이지 않아요
        outA = l + (fr - fl) * 0.3f
        outB = r + (fl - fr) * 0.3f
    }
}
