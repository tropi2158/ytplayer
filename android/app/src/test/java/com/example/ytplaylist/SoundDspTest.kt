package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

class SoundDspTest {
    private val rate = 44100
    private val n = rate * 4

    private fun tone(hz: Double, i: Int) = (6000 * sin(2 * PI * hz * i / rate)).toFloat()

    /** 끝부분에서 이 주파수가 얼마나 남았는지 (dB, 원래 크기 기준) */
    private fun level(x: FloatArray, hz: Double): Double {
        var c = 0.0; var s = 0.0
        val from = n / 2
        for (i in from until n) { c += x[i] * Math.cos(2 * PI * hz * i / rate); s += x[i] * sin(2 * PI * hz * i / rate) }
        val amp = 2 * Math.hypot(c, s) / (n - from)
        return 20 * log10(amp / 6000 + 1e-9)
    }

    @Test fun karaokeRemovesCenterKeepsRest() {
        val v = VocalRemover(rate)
        val a = FloatArray(n); val b = FloatArray(n)
        for (i in 0 until n) {
            val voice = tone(1000.0, i); val bass = tone(60.0, i)
            v.step(voice + bass + tone(2500.0, i), voice + bass + tone(3700.0, i))
            a[i] = v.outA; b[i] = v.outB
        }
        println("목소리 L ${level(a, 1000.0)} R ${level(b, 1000.0)} / 베이스 ${level(a, 60.0)} / 왼쪽 악기 ${level(a, 2500.0)} (오른쪽으로 샘 ${level(b, 2500.0)}) / 오른쪽 악기 ${level(b, 3700.0)}")
        println("가운데 목소리 ${level(a, 1000.0)} dB"); assertTrue(level(a, 1000.0) < -18 && level(b, 1000.0) < -18)
        assertEquals(0.0, level(a, 60.0), 4.5) // 균형을 맞추느라 저음을 조금 낮출 수 있어요
        assertEquals(0.0, level(a, 2500.0), 4.5)
        assertEquals(0.0, level(b, 3700.0), 4.5)
        assertTrue(!v.monoSource)
    }

    /** 가운데 드럼까지 빼면 이어폰에서 먹먹해져요 */
    @Test fun karaokeKeepsCenterDrums() {
        val v = VocalRemover(rate); val rnd = java.util.Random(3)
        val drum = FloatArray(n) { (rnd.nextGaussian() * 9000 * Math.exp(-(it % (rate / 2)) / (rate * 0.04))).toFloat() }
        var c = 0.0; var q = 0.0
        val out = FloatArray(n)
        for (i in 0 until n) { v.step(drum[i] + tone(700.0, i) + tone(2500.0, i), drum[i] + tone(700.0, i) + tone(3700.0, i)); out[i] = v.outA }
        for (i in n / 3 until n - VocalRemover.SIZE) { c += out[i + VocalRemover.SIZE] * drum[i].toDouble(); q += drum[i].toDouble() * drum[i] }
        val db = 20 * log10(c / q)
        println("가운데 드럼 $db dB, 목소리 ${level(out, 700.0)} dB")
        assertTrue(db > -7)
        assertTrue(level(out, 700.0) < -15)
    }

    /** ㅅ(천천히 커지는 높은 소리)와 카(탁 터지는 2~4kHz)를 드럼으로 착각하면 목소리가 남아요 */
    @Test fun karaokeRemovesConsonants() {
        val rnd = java.util.Random(5)
        fun noise(lo: Double, hi: Double): FloatArray {
            val a = 1 - Math.exp(-2 * PI * hi / rate); val b = 1 - Math.exp(-2 * PI * lo / rate); var x = 0.0; var y = 0.0
            return FloatArray(n) { x += (rnd.nextGaussian() - x) * a; y += (x - y) * b; (x - y).toFloat() }
        }
        val high = noise(5000.0, 14000.0); val mid = noise(2200.0, 3600.0)
        val sounds = mapOf(
            "ㅅ" to FloatArray(n) { val u = (it % (rate / 2)).toDouble() / rate; (high[it] * 7000 * minOf(1.0, u / .025) * minOf(1.0, maxOf(0.0, .11 - u) / .03)).toFloat() },
            "카" to FloatArray(n) { val u = (it % (rate / 2)).toDouble() / rate; (mid[it] * 26000 * minOf(1.0, u / .002) * Math.exp(-u / .018)).toFloat() }
        )
        for ((name, x) in sounds) {
            val v = VocalRemover(rate); var c = 0.0; var q = 0.0; val out = FloatArray(n)
            for (i in 0 until n) { v.step(x[i] + tone(500.0, i), x[i] + tone(900.0, i)); out[i] = v.outA }
            for (i in n / 3 until n - VocalRemover.SIZE) { c += out[i + VocalRemover.SIZE] * x[i].toDouble(); q += x[i].toDouble() * x[i] }
            val db = 20 * log10(Math.abs(c / q) + 1e-9)
            println("발음 $name $db dB")
            assertTrue(db < -9)
        }
    }

    /** 목소리를 뺀 뒤에도 고음과 중음이 똑같이 줄어야 해요. 고음만 줄면 먹먹해져요 */
    @Test fun karaokeStaysBright() {
        for (lv in 0..2) {
            val rnd = java.util.Random(7); val v = VocalRemover(rate).apply { strength = lv }
            fun k(hz: Double) = 1 - Math.exp(-2 * PI * hz / rate)
            val a = FloatArray(n); val x = FloatArray(n); var ph = 0.0
            for (i in 0 until n) {
                ph += 2 * PI * 300 * (1 + 0.015 * sin(2 * PI * 5.5 * i / rate)) / rate
                var voice = 0.0; for (h in 1..36) voice += sin(ph * h) / h * 2500
                val c = (voice + 5000 * sin(2 * PI * 65 * i / rate)).toFloat()
                val l = c + (rnd.nextGaussian() * 700).toFloat(); val r = c + (rnd.nextGaussian() * 700).toFloat()
                x[i] = l; v.step(l, r); a[i] = v.outA
            }
            /** 3kHz 위와 300~2000Hz의 크기 차이 */
            fun tilt(s: FloatArray): Double {
                var y = 0.0; var z = 0.0; var w = 0.0; var mid = 0.0; var hi = 0.0
                for (i in 0 until n) { y += (s[i] - y) * k(300.0); z += (s[i] - y - z) * k(2000.0); w += (s[i] - w) * k(3000.0); if (i > n / 2) { mid += z * z; hi += (s[i] - w) * (s[i] - w) } }
                return 10 * log10(hi / mid)
            }
            val d = tilt(a) - tilt(x)
            println("고음-중음 변화 (세기 $lv) $d dB")
            assertTrue(Math.abs(d) < 3)
        }
    }

    /** 편안한 이어폰: 가운데 소리의 높낮이 균형은 그대로, 양옆 저음만 가까워져요 */
    @Test fun crossfeedKeepsBalance() {
        fun g(hz: Double, side: Boolean): Double {
            val c = Crossfeed(rate); val a = FloatArray(n)
            for (i in 0 until n) { val x = tone(hz, i); c.step(x, if (side) -x else x); a[i] = c.outA }
            return level(a, hz)
        }
        println("편안한 이어폰 가운데 ${listOf(80.0, 500.0, 2000.0, 9000.0).map { g(it, false) }}")
        for (hz in listOf(80.0, 300.0, 1000.0, 3000.0, 9000.0)) assertEquals(0.0, g(hz, false), 0.3)
        assertTrue(g(80.0, true) < -5); assertEquals(0.0, g(9000.0, true), 0.5)
    }

    /** 진짜 노래로 재기: REAL_DIR 안의 *.mix(44.1kHz 스테레오 16비트)를 세기마다 처리해 *.lv0~2.out으로. 점수는 tools/karaoke/score.py */
    @Test fun karaokeOnRealSongs() {
        val dir = System.getenv("REAL_DIR")?.let { java.io.File(it) }; org.junit.Assume.assumeTrue(dir != null)
        for (f in dir!!.listFiles()!!.filter { it.name.endsWith(".mix") }) {
            val sb = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer(); val m = sb.remaining() / 2
            for (lv in 0..2) {
                val v = VocalRemover(44100).apply { strength = lv }; val r = java.nio.ByteBuffer.allocate(m * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until m) { v.step(sb.get(i * 2).toFloat(), sb.get(i * 2 + 1).toFloat()); r.putShort(v.outA.coerceIn(-32768f, 32767f).toInt().toShort()); r.putShort(v.outB.coerceIn(-32768f, 32767f).toInt().toShort()) }
                java.io.File(dir, f.name.removeSuffix(".mix") + ".lv$lv.out").writeBytes(r.array())
            }
        }
    }

    /** 랩 비트: 킥과 808은 그대로 있어야 해요 */
    @Test fun karaokeKeepsKick() {
        val v = VocalRemover(rate); val rnd = java.util.Random(9); val out = FloatArray(n)
        val kick = FloatArray(n) { val u = (it % (rate * 2 / 3)).toDouble() / rate; (15000 * sin(2 * PI * (50 * u + 3.2 * (1 - Math.exp(-u * 30)))) * Math.exp(-u * 9)).toFloat() }
        for (i in 0 until n) { val c = kick[i] + tone(700.0, i) + tone(1400.0, i) * 0.5f; v.step(c + (rnd.nextGaussian() * 400).toFloat(), c + (rnd.nextGaussian() * 400).toFloat()); out[i] = v.outA }
        var c = 0.0; var q = 0.0
        for (i in n / 3 until n - VocalRemover.SIZE) { c += out[i + VocalRemover.SIZE] * kick[i].toDouble(); q += kick[i].toDouble() * kick[i] }
        val db = 20 * log10(c / q)
        println("킥 $db dB")
        assertTrue(db > -2)
    }

    @Test fun karaokeDetectsMono() {
        val v = VocalRemover(rate)
        for (i in 0 until n) v.step(tone(1000.0, i), tone(1000.0, i))
        assertTrue(v.monoSource)
    }

    @Test fun spinMovesStrongly() {
        for (lv in 0..2) {
            val s = Spin8D(rate)
            val m = rate * 12
            val block = rate / 10
            var most = 0.0; var least = 0.0; var peak = 0f
            var el = 0.0; var er = 0.0
            for (i in 0 until m) {
                val x = tone(1000.0, i) + tone(4000.0, i) * 0.5f
                s.step(x, x, lv)
                el += s.outA * s.outA; er += s.outB * s.outB
                peak = maxOf(peak, Math.abs(s.outA), Math.abs(s.outB))
                if ((i + 1) % block == 0) {
                    val d = 10 * log10((er + 1) / (el + 1)); most = maxOf(most, d); least = minOf(least, d); el = 0.0; er = 0.0
                }
            }
            println("8D 세기 $lv: 좌우 차이 ${least} ~ ${most} dB, 최대 ${peak}")
            if (lv == 2) assertTrue(most > 18 && least < -18)
        }
    }

    @Test fun speed() {
        val v = VocalRemover(rate); val s = Spin8D(rate)
        val t = System.nanoTime()
        for (i in 0 until rate * 30) { v.step(i % 997f, i % 787f); s.step(v.outA, v.outB, 2) }
        println("30초 처리에 ${(System.nanoTime() - t) / 1_000_000}ms")
    }
}
