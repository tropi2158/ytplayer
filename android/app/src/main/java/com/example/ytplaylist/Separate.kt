package com.example.ytplaylist

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * AI 반주의 계산 부분. 안드로이드에 기대지 않아서 단위 시험으로 확인해요 (SeparateTest).
 * 노래(PCM) → Mdx(모델 하나가 소리 하나를 골라냄) → StemPack(작게 저장) → StemMixer(재생 중에 섞기)
 */

/** 계산을 여러 코어에 나눠 해요. [work](몇 번째 일꾼, 시작, 끝). 한 번에 한 곳(나누는 일)에서만 불러요 */
object Cores {
    val n = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(max(1, n - 1)) { Thread(it, "split").apply { isDaemon = true } }
    fun each(count: Int, work: (Int, Int, Int) -> Unit) {
        val per = (count + n - 1) / n
        val jobs = (1 until n).filter { it * per < count }.map { w -> pool.submit { work(w, w * per, min(count, (w + 1) * per)) } }
        try { work(0, 0, min(count, per)) } finally { jobs.forEach { j -> try { j.get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e } } }
    }
}

/** 길이가 2의 거듭제곱이거나 그 세 배인 복소수 FFT */
class Fft(val n: Int) {
    private val m = if (n % 3 == 0) n / 3 else n
    private val cosT = FloatArray(m / 2) { cos(2.0 * PI * it / m).toFloat() }
    private val sinT = FloatArray(m / 2) { -sin(2.0 * PI * it / m).toFloat() }
    private val rev = IntArray(m).also { r -> var j = 0; for (i in 1 until m) { var b = m shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j xor b; r[i] = j } }
    private val pr = Array(3) { FloatArray(if (m == n) 0 else m) }
    private val pi = Array(3) { FloatArray(if (m == n) 0 else m) }
    private val wr = FloatArray(if (m == n) 0 else n) { cos(2.0 * PI * it / n).toFloat() }
    private val wi = FloatArray(if (m == n) 0 else n) { -sin(2.0 * PI * it / n).toFloat() }

    init { require(m and (m - 1) == 0) }

    private fun pow2(x: FloatArray, y: FloatArray) {
        for (i in 0 until m) { val j = rev[i]; if (i < j) { val a = x[i]; x[i] = x[j]; x[j] = a; val b = y[i]; y[i] = y[j]; y[j] = b } }
        var len = 2
        while (len <= m) {
            val h = len / 2; val st = m / len; var i = 0
            while (i < m) {
                var t = 0
                for (k in i until i + h) {
                    val c = cosT[t]; val s = sinT[t]; val a = x[k + h]; val b = y[k + h]
                    val xr = a * c - b * s; val xi = a * s + b * c
                    x[k + h] = x[k] - xr; y[k + h] = y[k] - xi; x[k] += xr; y[k] += xi
                    t += st
                }
                i += len
            }
            len = len shl 1
        }
    }

    fun forward(x: FloatArray, y: FloatArray) {
        if (m == n) { pow2(x, y); return }
        for (r in 0..2) { val a = pr[r]; val b = pi[r]; for (i in 0 until m) { a[i] = x[3 * i + r]; b[i] = y[3 * i + r] }; pow2(a, b) }
        for (k in 0 until n) {
            val q = k % m; val k2 = 2 * k % n
            val ar = pr[1][q] * wr[k] - pi[1][q] * wi[k]; val ai = pr[1][q] * wi[k] + pi[1][q] * wr[k]
            val br = pr[2][q] * wr[k2] - pi[2][q] * wi[k2]; val bi = pr[2][q] * wi[k2] + pi[2][q] * wr[k2]
            x[k] = pr[0][q] + ar + br; y[k] = pi[0][q] + ai + bi
        }
    }

    fun inverse(x: FloatArray, y: FloatArray) { forward(y, x); val g = 1f / n; for (i in 0 until n) { x[i] *= g; y[i] *= g } }
}

/** 16비트 스테레오 PCM 파일. 범위를 벗어난 곳은 조용해요 */
class Pcm(private val file: File, val rate: Int) : Closeable {
    private val f = RandomAccessFile(file, "rw")
    var frames = f.length() / 4; private set
    private var buf = ByteArray(0)

    fun append(b: ByteArray, len: Int) { f.seek(frames * 4); f.write(b, 0, len); frames += len / 4 }

    fun append(l: FloatArray, r: FloatArray, n: Int) {
        if (buf.size < n * 4) buf = ByteArray(n * 4)
        val b = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) { b.putShort(l[i].roundToInt().coerceIn(-32768, 32767).toShort()); b.putShort(r[i].roundToInt().coerceIn(-32768, 32767).toShort()) }
        append(buf, n * 4)
    }

    fun read(from: Long, n: Int, l: FloatArray, r: FloatArray) {
        l.fill(0f, 0, n); r.fill(0f, 0, n)
        val a = max(0L, from); val e = min(frames, from + n)
        if (e <= a) return
        val c = (e - a).toInt(); if (buf.size < c * 4) buf = ByteArray(c * 4)
        f.seek(a * 4); f.readFully(buf, 0, c * 4)
        val b = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN); val o = (a - from).toInt()
        for (i in 0 until c) { l[o + i] = b.short.toFloat(); r[o + i] = b.short.toFloat() }
    }

    override fun close() = f.close()
}

/** 파일을 다른 샘플레이트로 읽기 (어느 자리든 바로) */
class Resampled(private val src: Pcm, private val to: Int) {
    private val g = gcd(src.rate, to)
    private val up = to / g; private val down = src.rate / g
    private val half = 24
    private val cut = min(1.0, to.toDouble() / src.rate) * 0.96
    private val taps = if (up == down) null else Array(up) { p ->
        val frac = p.toDouble() / up
        val h = DoubleArray(half * 2) { i -> val x = i - half + 1 - frac; val w = 0.5 + 0.5 * cos(PI * x / (half + 0.5)); (if (abs(x) < 1e-9) cut else sin(PI * cut * x) / (PI * x)) * w }
        val s = h.sum(); FloatArray(h.size) { (h[it] / s).toFloat() }
    }
    private var tl = FloatArray(0); private var tr = FloatArray(0)
    val frames: Long get() = src.frames * up / down

    fun read(from: Long, n: Int, l: FloatArray, r: FloatArray) {
        if (taps == null) { src.read(from, n, l, r); return }
        val first = Math.floorDiv(from * down, up.toLong()) - half
        val need = ((from + n) * down / up - first + half + 2).toInt()
        if (tl.size < need) { tl = FloatArray(need); tr = FloatArray(need) }
        src.read(first, need, tl, tr)
        fun fill(a0: Int, b0: Int) { for (i in a0 until b0) {
            val pos = (from + i) * down
            val base = (Math.floorDiv(pos, up.toLong()) - first).toInt() - half + 1
            val h = taps[Math.floorMod(pos, up.toLong()).toInt()]
            var a = 0f; var b = 0f
            for (k in h.indices) { a += tl[base + k] * h[k]; b += tr[base + k] * h[k] }
            l[i] = a; r[i] = b
        } }
        if (n > 20_000) Cores.each(n) { _, x, y -> fill(x, y) } else fill(0, n)
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}

/**
 * MDX-Net 모델 하나 돌리기: 노래를 스펙트럼으로 바꿔 모델에 넣고, 골라낸 소리를 되돌려요.
 * [net]은 (1, 4, bins, times) 크기의 입력을 받아 같은 크기를 돌려줘요. 순서는 왼쪽 실수·허수, 오른쪽 실수·허수.
 */
class Mdx(private val nfft: Int, private val bins: Int, private val times: Int, private val scale: Float, private val net: (FloatArray) -> FloatArray) {
    private val hop = 1024
    private val len = hop * (times - 1)
    private val trim = nfft / 2
    /** 한 번에 얻는 샘플 수 */
    val step = len - 2 * trim
    private val win = FloatArray(nfft) { (0.5 - 0.5 * cos(2.0 * PI * it / nfft)).toFloat() }
    /** 일꾼마다 따로 쓰는 자리 */
    private inner class Work { val fft = Fft(nfft); val re = FloatArray(nfft); val im = FloatArray(nfft); val ol = FloatArray(len + nfft); val or = FloatArray(len + nfft) }
    private val works by lazy { Array(Cores.n) { Work() } }
    private val l = FloatArray(len); private val r = FloatArray(len)
    private val ol = FloatArray(len + nfft); private val or = FloatArray(len + nfft)
    private val env = FloatArray(len + nfft).also { e -> for (t in 0 until times) for (i in 0 until nfft) e[t * hop + i] += win[i] * win[i] }
    private val x = FloatArray(4 * bins * times)

    private fun at(i: Int): Int { val k = i - trim; return if (k < 0) -k else if (k >= len) 2 * len - 2 - k else k }

    /** [src]의 [from]부터 [step]개를 골라내서 [a], [b]에 */
    fun run(src: Resampled, from: Long, a: FloatArray, b: FloatArray) {
        src.read(from - trim, len, l, r)
        Cores.each(times) { w, first, end -> with(works[w]) { for (t in first until end) {
            for (i in 0 until nfft) { val k = at(t * hop + i); re[i] = l[k] / 32768f * win[i]; im[i] = r[k] / 32768f * win[i] }
            fft.forward(re, im)
            for (k in 0 until bins) {
                val j = if (k == 0) 0 else nfft - k
                x[k * times + t] = (re[k] + re[j]) * 0.5f; x[(bins + k) * times + t] = (im[k] - im[j]) * 0.5f
                x[(2 * bins + k) * times + t] = (im[k] + im[j]) * 0.5f; x[(3 * bins + k) * times + t] = (re[j] - re[k]) * 0.5f
            }
        } } }
        val y = net(x)
        works.forEach { it.ol.fill(0f); it.or.fill(0f) }
        Cores.each(times) { w, first, end -> with(works[w]) { for (t in first until end) {
            re.fill(0f); im.fill(0f)
            for (k in 0 until bins) {
                val lr = y[k * times + t]; val li = if (k == 0) 0f else y[(bins + k) * times + t]
                val rr = y[(2 * bins + k) * times + t]; val ri = if (k == 0) 0f else y[(3 * bins + k) * times + t]
                re[k] = lr - ri; im[k] = li + rr
                if (k > 0) { re[nfft - k] = lr + ri; im[nfft - k] = rr - li }
            }
            fft.inverse(re, im)
            for (i in 0 until nfft) { ol[t * hop + i] += re[i] * win[i]; or[t * hop + i] += im[i] * win[i] }
        } } }
        for (w in 1 until works.size) { val a0 = works[0]; val o = works[w]; for (i in a0.ol.indices) { a0.ol[i] += o.ol[i]; a0.or[i] += o.or[i] } }
        val ol = works[0].ol; val or = works[0].or
        for (i in 0 until step) { val k = 2 * trim + i; val g = 32768f * scale / max(env[k], 1e-6f); a[i] = ol[k] * g; b[i] = or[k] * g }
    }
}

/**
 * 나눈 소리를 작게 저장하는 파일. 85ms씩 끊어서 어느 자리든 바로 꺼낼 수 있어요.
 * 앞 소리로 다음을 짐작하고(LPC) 어긋난 만큼만, 소리 크기에 맞춘 굵기로 적어요.
 */
object StemPack {
    const val BLOCK = 4096
    private const val MAGIC = 0x53544D31
    private const val ORDER = 8

    /** [expected]를 알려 주면 다 쓰기 전에도 [Reader]가 쓴 곳까지 읽을 수 있어요 */
    class Writer(file: File, val rate: Int, val stems: Int, expected: Long = 0L) : Closeable {
        private val f = RandomAccessFile(file, "rw").also { it.setLength(0); it.write(ByteArray(32)) }
        private val at = ArrayList<Long>(); private var total = 0L
        val frames = expected
        val capacity = ((expected + BLOCK - 1) / BLOCK).toInt()
        internal val starts = LongArray(capacity); internal val sizes = IntArray(capacity)
        /** 다 적은 조각 수 */
        @Volatile var done = 0; private set
        private class Work { val m = FloatArray(BLOCK); val s = FloatArray(BLOCK); val bits = BitsOut() }
        private val works by lazy { Array(Cores.n) { Work() } }

        /** 소리마다 왼쪽·오른쪽. 끝이 모자라면 0으로 채워서 [n]에 진짜 길이를 */
        fun block(lr: Array<Pair<FloatArray, FloatArray>>, n: Int) = blocks(listOf(lr), intArrayOf(n))

        /** 여러 조각을 여러 코어로 줄여서 차례대로 적어요 */
        fun blocks(list: List<Array<Pair<FloatArray, FloatArray>>>, n: IntArray) {
            val made = arrayOfNulls<ByteArray>(list.size)
            Cores.each(list.size) { w, first, end -> for (i in first until end) made[i] = squeeze(works[w], list[i], n[i]) }
            made.forEachIndexed { i, x ->
                val here = f.filePointer
                f.write(x!!); at += here; total += n[i]
                if (at.size <= capacity) { starts[at.size - 1] = here; sizes[at.size - 1] = x.size; done = at.size }
            }
        }

        private fun squeeze(w: Work, lr: Array<Pair<FloatArray, FloatArray>>, n: Int): ByteArray {
            w.bits.clear()
            for ((l, r) in lr) {
                for (i in 0 until BLOCK) { w.m[i] = if (i < n) (l[i] + r[i]) * 0.5f else 0f; w.s[i] = if (i < n) (l[i] - r[i]) * 0.5f else 0f }
                val q = grain(w.m, w.s)
                encode(w.m, q, w.bits); encode(w.s, q, w.bits)
            }
            val size = w.bits.finish()
            return w.bits.bytes.copyOf(size)
        }

        override fun close() {
            val idx = f.filePointer
            val b = ByteBuffer.allocate(at.size * 8); at.forEach { b.putLong(it) }; f.write(b.array())
            f.seek(0); f.write(ByteBuffer.allocate(32).putInt(MAGIC).putInt(rate).putInt(stems).putInt(at.size).putLong(total).putLong(idx).array())
            f.close()
        }
    }

    /** [growing]을 주면 아직 쓰고 있는 파일을 읽어요 */
    class Reader(file: File, private val growing: Writer? = null) : Closeable {
        private val f = RandomAccessFile(file, "r")
        val rate: Int; val stems: Int; val blocks: Int; val frames: Long
        private val at: LongArray
        private var buf = ByteArray(0)
        private val m = FloatArray(BLOCK); private val s = FloatArray(BLOCK)

        init {
            if (growing != null) { rate = growing.rate; stems = growing.stems; blocks = growing.capacity; frames = growing.frames; at = LongArray(0) }
            else {
                val h = ByteArray(32); f.readFully(h); val b = ByteBuffer.wrap(h)
                require(b.int == MAGIC); rate = b.int; stems = b.int; blocks = b.int; frames = b.long; val idx = b.long
                val x = ByteArray(blocks * 8); f.seek(idx); f.readFully(x)
                val y = ByteBuffer.wrap(x); at = LongArray(blocks + 1) { if (it < blocks) y.long else idx }
            }
        }

        /** 그 조각이 벌써 만들어졌는지 */
        fun has(i: Int) = growing == null || i < growing.done

        /** out[소리 * 2 + (0 왼쪽, 1 오른쪽)] */
        fun block(i: Int, out: Array<FloatArray>) {
            if (i !in 0 until blocks || !has(i)) { out.forEach { it.fill(0f) }; return }
            val start = if (growing != null) growing.starts[i] else at[i]
            val n = if (growing != null) growing.sizes[i] else (at[i + 1] - at[i]).toInt()
            if (buf.size < n + 8) buf = ByteArray(n + 8)
            f.seek(start); f.readFully(buf, 0, n); buf.fill(0, n, n + 8)
            val b = BitsIn(buf)
            for (k in 0 until stems) {
                decode(b, m); decode(b, s)
                val l = out[k * 2]; val r = out[k * 2 + 1]
                for (j in 0 until BLOCK) { l[j] = m[j] + s[j]; r[j] = m[j] - s[j] }
            }
        }

        override fun close() = f.close()
    }

    private fun rms(x: FloatArray, a: Int, b: Int): Float { var e = 0f; for (i in a until b) e += x[i] * x[i]; return sqrt(e / (b - a)) }

    /** 적는 굵기: 전체 크기보다 42dB 아래, 조용한 틈이 있으면 거기서도 안 들리게 더 곱게 */
    private fun grain(m: FloatArray, s: FloatArray): Float {
        val all = sqrt(rms(m, 0, BLOCK).let { it * it } + rms(s, 0, BLOCK).let { it * it })
        var quiet = Float.MAX_VALUE
        for (k in 0 until 8) quiet = min(quiet, max(rms(m, k * 512, k * 512 + 512), rms(s, k * 512, k * 512 + 512)))
        val noise = min(all * 0.008f, max(quiet * 0.05f, all * 0.002f))
        return max(1f, noise * 3.46f)
    }

    private fun encode(x: FloatArray, q: Float, o: BitsOut) {
        if (rms(x, 0, BLOCK) < 0.4f) { o.put(0, 1); return }
        o.put(1, 1); o.put(q.toRawBits(), 32)
        // 자기상관 → LPC
        val r = DoubleArray(ORDER + 1) { k -> var e = 0.0; for (i in k until BLOCK) e += x[i].toDouble() * x[i - k]; e }
        r[0] = r[0] * 1.0001 + 1.0
        val a = DoubleArray(ORDER + 1); var err = r[0]
        for (i in 1..ORDER) {
            var acc = r[i]; for (j in 1 until i) acc -= a[j] * r[i - j]
            val k = acc / err; val old = a.copyOf(); a[i] = k
            for (j in 1 until i) a[j] = old[j] - k * old[i - j]
            err *= 1 - k * k
        }
        val c = IntArray(ORDER) { (a[it + 1] * 2048).roundToInt().coerceIn(-32768, 32767) }
        c.forEach { o.put(it and 0xFFFF, 16) }
        val w = FloatArray(ORDER) { c[it] / 2048f }
        val y = FloatArray(BLOCK); val d = IntArray(BLOCK); var sum = 0L
        for (i in 0 until BLOCK) {
            val p = guess(y, i, w); val v = ((x[i] - p) / q).roundToInt()
            d[i] = v; y[i] = p + v * q; sum += abs(v)
        }
        var k = 0; while (k < 24 && (BLOCK.toLong() shl k) < sum * 2) k++
        k = max(0, k - 1).let { if (sum * 2 > BLOCK) it else 0 }
        o.put(k, 5)
        for (v in d) {
            val z = (v shl 1) xor (v shr 31); val h = z ushr k
            if (h < 24) { o.ones(h); o.put(0, 1); if (k > 0) o.put(z and ((1 shl k) - 1), k) } else { o.ones(24); o.put(z, 32) }
        }
    }

    private fun decode(b: BitsIn, y: FloatArray) {
        if (b.get(1) == 0) { y.fill(0f); return }
        val q = Float.fromBits(b.get(32))
        val w = FloatArray(ORDER) { b.get(16).toShort() / 2048f }
        val k = b.get(5)
        for (i in 0 until BLOCK) {
            var h = 0; while (h < 24 && b.get(1) == 1) h++
            val z = if (h == 24) b.get(32) else (h shl k) or (if (k > 0) b.get(k) else 0)
            y[i] = guess(y, i, w) + ((z ushr 1) xor -(z and 1)) * q
        }
    }

    private fun guess(y: FloatArray, i: Int, w: FloatArray): Float { var p = 0f; for (k in 0 until min(ORDER, i)) p += w[k] * y[i - 1 - k]; return p }

    private class BitsOut {
        var bytes = ByteArray(1 shl 16); private var n = 0; private var acc = 0L; private var have = 0
        fun clear() { n = 0; acc = 0; have = 0 }
        fun put(v: Int, c: Int) {
            acc = (acc shl c) or (v.toLong() and ((1L shl c) - 1)); have += c
            while (have >= 8) { have -= 8; if (n == bytes.size) bytes = bytes.copyOf(n * 2); bytes[n++] = (acc shr have).toByte() }
        }
        fun ones(c: Int) { if (c > 0) put((1 shl c) - 1, c) }
        fun finish(): Int { if (have > 0) put(0, 8 - have); return n }
    }

    private class BitsIn(private val b: ByteArray) {
        private var p = 0; private var acc = 0L; private var have = 0
        fun get(c: Int): Int {
            while (have < c) { acc = (acc shl 8) or (if (p < b.size) b[p].toLong() and 0xFF else 0L); p++; have += 8 }
            have -= c
            return ((acc ushr have) and ((1L shl c) - 1)).toInt()
        }
    }
}

/** 재생 중에 원래 소리를 나눈 소리들로 바꿔 끼우기. 크기와 켜고 끄기는 0.03초에 걸쳐 부드럽게 */
class StemMixer(private val pack: StemPack.Reader, before: StemMixer? = null) {
    val rate get() = pack.rate
    val stems get() = pack.stems
    private var cached = -1
    private val cur = Array(pack.stems * 2) { FloatArray(StemPack.BLOCK) }
    private val g: FloatArray = FloatArray(pack.stems) { before?.g?.getOrNull(it) ?: 1f }
    private var wet: Float = before?.wet ?: 0f
    private val k = 1f / (0.03f * pack.rate)
    /** 지금 나눈 소리가 나가고 있는지 */
    val live: Boolean get() = wet > 0f

    private fun toward(v: Float, to: Float) = if (v < to) min(to, v + k) else max(to, v - k)

    /** [n]개를 [from] 자리부터. gain이 모두 1이거나 null이면 원래 소리로 돌아가요 */
    fun mix(src: ByteBuffer, dst: ByteBuffer, from: Long, n: Int, gain: FloatArray?) {
        val on = gain != null && (0 until stems).any { abs(gain[it] - 1f) > 0.01f }
        if (!on && wet == 0f) { dst.put(src); return }
        val to = if (on) 1f else 0f
        for (i in 0 until n) {
            var l = src.short.toFloat(); var r = src.short.toFloat()
            val at = from + i; val b = (at / StemPack.BLOCK).toInt(); val o = (at % StemPack.BLOCK).toInt()
            val inside = at in 0 until pack.frames && pack.has(b)
            if (!pack.has(b)) wet = 0f // 아직 안 만든 곳은 원래 소리
            wet = toward(wet, if (inside) to else 0f)
            if (wet > 0f && at >= 0) {
                if (b != cached) { pack.block(b, cur); cached = b }
                var x = 0f; var y = 0f
                for (s in 0 until stems) { if (gain != null) g[s] = toward(g[s], gain[s]); x += cur[s * 2][o] * g[s]; y += cur[s * 2 + 1][o] * g[s] }
                l += (x - l) * wet; r += (y - r) * wet
            }
            dst.putShort(l.coerceIn(-32768f, 32767f).toInt().toShort()); dst.putShort(r.coerceIn(-32768f, 32767f).toInt().toShort())
        }
    }

    fun close() = pack.close()
}

/** 처음 몇 조각의 시간을 재서 이 기기에서 가장 빠른 스레드 수를 골라요. 칩마다 많다고 빠르지 않아요 */
class ThreadPick(private val choices: List<Int>, saved: Int) {
    private val time = LongArray(choices.size)
    private var n = 0
    /** 고른 수. 아직 재는 중이면 0 */
    var best = if (saved in choices) saved else 0; private set
    val now: Int get() = if (best > 0) best else choices[n / 2]
    /** [now]로 한 조각 돌리는 데 걸린 시간. 수마다 첫 조각은 데우는 것이라 버려요 */
    fun took(nanos: Long) {
        if (best > 0) return
        if (n % 2 == 1) time[n / 2] = nanos
        if (++n == choices.size * 2) best = choices[time.indices.minBy { time[it] }]
    }
}

/** 노래 하나를 처음부터 끝까지 나누기 */
object Separate {
    const val RATE = 44100

    /** 어떤 소리를 골라내는 모델인지 */
    class Part(val name: String, val nfft: Int, val bins: Int, val times: Int, val scale: Float)
    val VOCALS = Part("vocals", 6144, 2048, 256, 1.035f)
    val DRUMS = Part("drums", 4096, 2048, 128, 1f)
    val BASS = Part("bass", 16384, 2048, 256, 1f)

    /** 모델 하나로 노래 전체에서 소리 하나를 골라 [out]에 (44.1kHz). [onPart]는 한 토막 적을 때마다 */
    fun pick(song: Pcm, part: Part, out: File, net: (FloatArray) -> FloatArray, onPart: (Pcm) -> Unit = {}, onStep: (Float) -> Unit): Pcm {
        val src = Resampled(song, RATE); val m = Mdx(part.nfft, part.bins, part.times, part.scale, net)
        val a = FloatArray(m.step); val b = FloatArray(m.step)
        out.delete(); val o = Pcm(out, RATE); var at = 0L
        while (at < src.frames) {
            m.run(src, at, a, b)
            o.append(a, b, min(m.step.toLong(), src.frames - at).toInt())
            at += m.step; onPart(o); onStep((at.toFloat() / src.frames).coerceAtMost(1f))
        }
        return o
    }

    /** 골라낸 소리들 + 나머지(원래 노래에서 뺀 것)를 [writer]에. 골라낸 데까지만 먼저 적을 수 있어요 */
    class Packer(private val song: Pcm, private val parts: List<Pcm>, private val writer: StemPack.Writer) {
        private val src = parts.map { Resampled(it, song.rate) }
        private var at = 0L

        /** 그 자리까지 골라냈는지. 샘플레이트를 바꿀 때 뒤의 몇 개가 더 필요해요 */
        private fun ready() = parts.all { it.frames >= (at + StemPack.BLOCK) * it.rate / song.rate + 64 }

        fun write(all: Boolean, onStep: (Float) -> Unit = {}) {
            val n = StemPack.BLOCK
            while (at < song.frames && (all || ready())) {
                val batch = ArrayList<Array<Pair<FloatArray, FloatArray>>>(); val size = ArrayList<Int>()
                while (batch.size < 16 && at < song.frames && (all || ready())) {
                    val x = Array(parts.size + 1) { FloatArray(n) to FloatArray(n) }
                    val rest = x.last(); val c = min(n.toLong(), song.frames - at).toInt()
                    song.read(at, n, rest.first, rest.second)
                    src.forEachIndexed { k, s ->
                        val (l, r) = x[k]; s.read(at, n, l, r)
                        for (i in 0 until n) { rest.first[i] -= l[i]; rest.second[i] -= r[i] }
                    }
                    batch += x; size += c; at += c
                }
                writer.blocks(batch, size.toIntArray())
                onStep(at.toFloat() / song.frames)
            }
        }
    }

    fun pack(song: Pcm, parts: List<Pcm>, out: File, onStep: (Float) -> Unit) {
        StemPack.Writer(out, song.rate, parts.size + 1).use { Packer(song, parts, it).write(true, onStep) }
    }
}
