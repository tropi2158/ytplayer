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
        assertTrue(level(a, 1000.0) < -25 && level(b, 1000.0) < -25)
        assertEquals(0.0, level(a, 60.0), 1.0)
        assertEquals(0.0, level(a, 2500.0), 1.5)
        assertEquals(0.0, level(b, 3700.0), 1.5)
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
        assertTrue(db > -3)
        assertTrue(level(out, 700.0) < -15)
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
