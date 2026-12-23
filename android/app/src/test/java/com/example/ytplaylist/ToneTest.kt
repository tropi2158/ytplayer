package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class ToneTest {
    private val rate = 48000
    private fun gain(c: ToneChain, hz: Double, amp: Double = 3000.0): Double {
        var a = 0.0; var b = 0.0; val n = rate * 2
        for (i in 0 until n) { val x = (amp * sin(2 * PI * hz * i / rate)).toFloat(); c.step(x, x); if (i >= n / 2) { a += c.outA * cos(2 * PI * hz * i / rate); b += c.outA * sin(2 * PI * hz * i / rate) } }
        return 20 * log10(Math.hypot(a, b) / (n / 4) / amp)
    }

    @Test fun filtersHitTheirMark() {
        fun one(b: Band, pre: Float = 0f) = ToneChain(rate).apply { set(listOf(b), listOf(b), pre) }
        assertEquals(6.0, gain(one(Band('p', 1000f, 6f, 1f)), 1000.0), 0.1)
        assertEquals(0.0, gain(one(Band('p', 1000f, 6f, 2f)), 60.0), 0.1)
        assertEquals(6.0, gain(one(Band('l', 110f, 6f, .7f)), 25.0), 0.4); assertEquals(0.0, gain(one(Band('l', 110f, 6f, .7f)), 3000.0), 0.1)
        assertEquals(-5.0, gain(one(Band('h', 6000f, -5f, .7f)), 18000.0), 0.4); assertEquals(0.0, gain(one(Band('h', 6000f, -5f, .7f)), 200.0), 0.1)
        assertEquals(-4.0, gain(one(Band('p', 1000f, 0f, 1f), -4f), 300.0), 0.05)
    }

    @Test fun neverClips() {
        val c = ToneChain(rate); val b = listOf(Band('l', 110f, 9f, .7f)); c.set(b, b, -3f); val rnd = java.util.Random(1); var top = 0f
        for (i in 0 until rate * 3) { val x = ((if (i / 4000 % 2 == 0) 30000 else 3000) * sin(2 * PI * 60 * i / rate) + rnd.nextGaussian() * 1500).toFloat().coerceIn(-32768f, 32767f); c.step(x, -x); top = maxOf(top, abs(c.outA), abs(c.outB)) }
        println("리미터 최대 $top"); assertTrue(top <= 32767f)
    }

    @Test fun earFitsOnlyTheDips() {
        val ref = listOf(18f, 11f, 5.5f, 4.5f, 9.5f, 17.5f, 27f).map { it - 75 }
        assertTrue(Tone.fit(ref, ref + ref).all { abs(it) < 0.01f })
        val loud = ref.map { it + 12 }; assertTrue(Tone.fit(loud, loud + loud).all { abs(it) < 0.01f }) // 음량만 다른 건 그대로
        val dip = ref.mapIndexed { i, v -> if (i >= 5) v + 20 else v }; val g = Tone.fit(dip, dip + ref); println("8k·12k만 20dB 덜 들리면 $g"); assertTrue(g[6] > 6 && g[2] < 1f && g.max() <= 9f)
    }

    @Test fun quietGetsFuller() { assertEquals(0f, Tone.fill(0).first, 0f); assertTrue(Tone.fill(30).first > 2.5f); assertTrue(Tone.fill(30).second > 2f); assertTrue(Tone.fill(60).first <= 9f) }

    /** 원래 소리와 비교할 때 크기를 맞추는 값 */
    @Test fun loudnessFollowsFilters() {
        assertEquals(0f, Tone.loudness(emptyList()).let { if (it.isNaN()) 0f else it }, 0.01f)
        assertEquals(1.8f, Tone.loudness(listOf(Band('p', 1000f, 6f, 1f))), 0.3f) // 1kHz에서 6dB, 양옆 옥타브에서 2dB쯤
        assertTrue(Tone.loudness(listOf(Band('l', 8000f, 6f, .7f))) > 4.5f)
    }

    @Test fun guessesOnlyWhenSure() {
        val all = GZIPInputStream(File("src/main/assets/earphones.bin").inputStream()).bufferedReader().readLines().map { Earphone.parse(it)!! }
        for ((n, want) in listOf("Galaxy Buds3 Pro (1A2B)" to "Galaxy Buds3 Pro", "민수의 Galaxy Buds2 Pro" to "Galaxy Buds2 Pro", "Minsu's AirPods Pro" to "AirPods Pro", "WH-1000XM5" to "WH-1000XM5", "WF-1000XM4" to "WF-1000XM4")) {
            val e = Tone.guess(all, n); println("$n → ${e?.name}"); assertTrue(n, e != null && e.name.replace(" ", "").endsWith(want.replace(" ", "")))
        }
        for (n in listOf("AirPods", "BT Speaker", "블루투스", "JBL Flip", "Car Audio", "유선 이어폰", "스피커")) assertEquals(n, null, Tone.guess(all, n)?.name)
    }

    @Test fun phonesAreFound() {
        val all = GZIPInputStream(File("src/main/assets/earphones.bin").inputStream()).bufferedReader().readLines().map { Earphone.parse(it)!! }
        assertTrue(all.size > 6000 && all.all { it.bands.isNotEmpty() || it.pre == 0f })
        for ((q, want) in listOf("버즈3 프로" to "Galaxy Buds3 Pro", "에어팟 프로 2" to "AirPods Pro 2", "WH-1000XM5" to "WH-1000XM5", "Galaxy Buds2 Pro" to "Galaxy Buds2 Pro", "소니 xm4" to "XM4")) {
            val r = Tone.find(all, q); println("$q → ${r.take(3).map { it.name }}"); assertTrue(q, r.isNotEmpty() && r.take(4).any { want.replace(" ", "") in it.name.replace(" ", "") })
        }
    }
}
