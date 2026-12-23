package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class SeparateTest {
    private fun tmp(n: String) = File.createTempFile("sep$n", ".bin").also { it.deleteOnExit() }
    private fun song(rate: Int, sec: Int, f: (Int) -> Pair<Double, Double>): Pcm {
        val n = rate * sec; val l = FloatArray(n); val r = FloatArray(n)
        for (i in 0 until n) { val (a, b) = f(i); l[i] = a.toFloat(); r[i] = b.toFloat() }
        return Pcm(tmp("song").also { it.delete() }, rate).also { it.append(l, r, n) }
    }

    @Test fun fftMatches() {
        for (n in listOf(1024, 6144)) {
            val rnd = java.util.Random(1); val x = FloatArray(n) { rnd.nextFloat() - .5f }; val y = FloatArray(n) { rnd.nextFloat() - .5f }
            val a = x.copyOf(); val b = y.copyOf(); val f = Fft(n); f.forward(a, b)
            for (k in listOf(0, 1, 7, n / 3, n - 5)) {
                var re = 0.0; var im = 0.0
                for (i in 0 until n) { val w = -2 * PI * (i.toLong() * k % n) / n; re += x[i] * cos(w) - y[i] * sin(w); im += x[i] * sin(w) + y[i] * cos(w) }
                assertEquals(re, a[k].toDouble(), 0.01); assertEquals(im, b[k].toDouble(), 0.01)
            }
            f.inverse(a, b); for (i in 0 until n) { assertEquals(x[i], a[i], 1e-4f); assertEquals(y[i], b[i], 1e-4f) }
        }
    }

    @Test fun resampleKeepsPlace() {
        val s = song(48000, 2) { i -> val v = 8000 * sin(2 * PI * 3000 * i / 48000.0); v to -v }
        val a = FloatArray(4410); val b = FloatArray(4410); Resampled(s, 44100).read(20000, 4410, a, b)
        for (i in 0 until 4410) assertEquals(8000 * sin(2 * PI * 3000 * (20000 + i) / 44100.0), a[i].toDouble(), 40.0)
    }

    /** 모델이 아무것도 안 바꾸면 나온 소리도 그대로여야 해요 */
    @Test fun mdxRoundTrip() {
        for (p in listOf(Separate.VOCALS, Separate.DRUMS, Separate.BASS)) {
            val s = song(44100, 14) { i -> 6000 * sin(2 * PI * 440 * i / 44100.0) to 3000 * sin(2 * PI * 1000 * i / 44100.0) }
            val o = Separate.pick(s, p, tmp("o"), { it.copyOf() }) {}
            assertEquals(s.frames, o.frames)
            val a = FloatArray(20000); val b = FloatArray(20000); val c = FloatArray(20000); val d = FloatArray(20000)
            for (at in listOf(9000L, 240000L, s.frames - 29000)) {
                s.read(at, 20000, a, b); o.read(at, 20000, c, d)
                for (i in 0 until 20000) { assertEquals(a[i] * p.scale, c[i], 12f); assertEquals(b[i] * p.scale, d[i], 12f) }
            }
        }
    }

    @Test fun packKeepsSound() {
        val rnd = java.util.Random(2); var y = 0.0
        val s = song(48000, 20) { i -> y += (rnd.nextGaussian() * 9000 - y) * 0.12; val beat = Math.exp(-(i % 24000) / 3000.0); val t = 5000 * sin(2 * PI * 220 * i / 48000.0); (y * beat + t) to (y * beat - t * 0.3) }
        val v = song(44100, 20) { i -> val t = 3000 * sin(2 * PI * 700 * i / 44100.0); t to t }
        val f = tmp("pack"); Separate.pack(s, listOf(v), f) {}
        val r = StemPack.Reader(f); assertEquals(2, r.stems); assertEquals(s.frames, r.frames)
        val out = Array(4) { FloatArray(StemPack.BLOCK) }; val a = FloatArray(StemPack.BLOCK); val b = FloatArray(StemPack.BLOCK)
        var e = 0.0; var q = 0.0; val t = System.nanoTime()
        for (i in 0 until r.blocks - 1) { r.block(i, out); s.read(i.toLong() * StemPack.BLOCK, StemPack.BLOCK, a, b); for (j in a.indices) { val d = out[0][j] + out[2][j] - a[j]; e += d.toDouble() * d; q += a[j].toDouble() * a[j] } }
        val snr = 10 * log10(q / e); val mb = f.length() / 1048576.0 * 12
        println("저장 뒤 차이 -$snr dB, 4분이면 %.0fMB, 꺼내기 %.1f배속".format(mb, 20.0 / ((System.nanoTime() - t) / 1e9)))
        assertTrue(snr > 34)
    }

    /** 만드는 중에 읽어도, 다 만든 뒤와 똑같아야 해요 */
    @Test fun readsWhileWriting() {
        val s = song(48000, 20) { i -> val x = 5000 * sin(2 * PI * 300 * i / 48000.0); x to -x }
        val v = song(44100, 20) { i -> val x = 3000 * sin(2 * PI * 700 * i / 44100.0); x to x }
        val part = Pcm(tmp("part").also { it.delete() }, 44100)
        val f = tmp("live"); val w = StemPack.Writer(f, s.rate, 2, s.frames)
        val p = Separate.Packer(s, listOf(part), w)
        val l = FloatArray(44100); val r = FloatArray(44100)
        for (sec in 0 until 10) { v.read(sec * 44100L, 44100, l, r); part.append(l, r, 44100) }
        p.write(false)
        assertTrue(w.done > 0 && w.done < w.capacity)
        val live = StemPack.Reader(f, w)
        assertTrue(live.has(0)); assertTrue(!live.has(w.capacity - 1))
        val early = Array(4) { FloatArray(StemPack.BLOCK) }; live.block(3, early)
        for (sec in 10 until 20) { v.read(sec * 44100L, 44100, l, r); part.append(l, r, 44100) }
        p.write(true); assertEquals(w.capacity, w.done); w.close()
        val done = StemPack.Reader(f); assertEquals(s.frames, done.frames); assertEquals(w.capacity, done.blocks)
        val whole = tmp("whole"); Separate.pack(s, listOf(v), whole) {}
        val a = Array(4) { FloatArray(StemPack.BLOCK) }; val b = Array(4) { FloatArray(StemPack.BLOCK) }
        for (i in 0 until done.blocks) { done.block(i, a); StemPack.Reader(whole).use { it.block(i, b) }; for (k in 0..3) assertTrue("조각 $i", a[k].contentEquals(b[k])) }
        done.block(3, a); for (k in 0..3) assertTrue(a[k].contentEquals(early[k]))
    }

    @Test fun mixerSwapsSmoothly() {
        val s = song(48000, 6) { i -> val a = 4000 * sin(2 * PI * 300 * i / 48000.0); val b = 4000 * sin(2 * PI * 1100 * i / 48000.0); (a + b) to (a + b) }
        val v = song(44100, 6) { i -> val b = 4000 * sin(2 * PI * 1100 * i / 44100.0); b to b }
        val f = tmp("mix"); Separate.pack(s, listOf(v), f) {}
        val m = StemMixer(StemPack.Reader(f)); val n = 1000; val a = FloatArray(n); val b = FloatArray(n)
        val out = FloatArray(48000 * 5); var at = 0
        while (at < out.size) {
            s.read(at.toLong(), n, a, b)
            val i = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN); val o = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (k in 0 until n) { i.putShort(a[k].toInt().toShort()); i.putShort(b[k].toInt().toShort()) }; i.flip()
            m.mix(i, o, at.toLong(), n, if (at in 48000 until 144000) floatArrayOf(0f, 1f) else floatArrayOf(1f, 1f)); o.flip()
            for (k in 0 until n) { out[at + k] = o.short.toFloat(); o.short }; at += n
        }
        fun level(hz: Double, from: Int): Double { var c = 0.0; var d = 0.0; for (i in from until from + 48000) { c += out[i] * cos(2 * PI * hz * i / 48000); d += out[i] * sin(2 * PI * hz * i / 48000) }; return 20 * log10(Math.hypot(c, d) / 24000 / 4000 + 1e-9) }
        println("목소리 켬 ${level(1100.0, 0)} 끔 ${level(1100.0, 72000)} 다시 ${level(1100.0, 180000)} / 반주 ${level(300.0, 72000)}")
        assertTrue(level(1100.0, 72000) < -30); assertEquals(0.0, level(300.0, 72000), 0.3); assertEquals(0.0, level(1100.0, 180000), 0.3)
        for (i in 1 until out.size) assertTrue(abs(out[i] - out[i - 1]) < 1200) // 켜고 끌 때 '틱' 소리 없이
    }

    @Test fun threadPickChoosesFastest() {
        val p = ThreadPick(listOf(4, 3, 2), 0)
        for (t in listOf(900L, 500L, 900L, 300L, 100L, 400L)) p.took(t) // 수마다 첫 값은 버려요
        assertEquals(3, p.best); assertEquals(3, p.now)
        assertEquals(2, ThreadPick(listOf(4, 3, 2), 2).now)
    }

    /** 앱이 쓰는 주소에서 앱의 코드로 받아 보기. 주소나 확인용 값을 바꾸면 꼭 돌리기: YTM_LIVE=1 */
    @Test fun modelsDownload() {
        assumeTrue(System.getenv("YTM_LIVE") != null)
        val dir = File.createTempFile("models", "").also { it.delete(); it.mkdirs() }
        for (m in Stems.models) {
            Stems.fetch(dir, m) {}
            val f = File(dir, m.file); assertTrue(m.file, f.exists())
            println("받기 ${m.file} ${f.length() / 1048576}MB"); f.delete()
        }
    }

    /** 진짜 모델로: AI_DIR에 모델과 mix.wav(목소리+반주), inst.wav(반주만)를 두고 */
    @Test fun realModel() {
        val dir = System.getenv("AI_DIR"); assumeTrue(dir != null)
        fun wav(n: String): Pcm { val b = File(dir, n).readBytes(); val f = tmp("w"); f.writeBytes(b.copyOfRange(44, b.size)); return Pcm(f, 44100) }
        val mix = wav("mix.wav"); val inst = wav("inst.wav")
        val t = System.nanoTime()
        val net = OnnxNet(File(dir, "UVR_MDXNET_9482.onnx"), Separate.VOCALS, 2)
        val v = net.use { Separate.pick(mix, Separate.VOCALS, tmp("v"), it::run) {} }
        val sec = (System.nanoTime() - t) / 1e9
        val f = tmp("p"); Separate.pack(mix, listOf(v), f) {}
        val r = StemPack.Reader(f); val o = Array(4) { FloatArray(StemPack.BLOCK) }; val a = FloatArray(StemPack.BLOCK); val b = FloatArray(StemPack.BLOCK)
        var e = 0.0; var q = 0.0
        for (i in 0 until r.blocks - 1) { r.block(i, o); inst.read(i.toLong() * StemPack.BLOCK, StemPack.BLOCK, a, b); for (j in a.indices) { val d = (o[2][j] - a[j]).toDouble(); e += d * d; q += a[j].toDouble() * a[j] } }
        println("진짜 모델: 반주 SDR %.1f dB, %.2f배 시간, 4분이면 %.0fMB".format(10 * log10(q / e), sec / (mix.frames / 44100.0), f.length() / 1048576.0 * 240 / (mix.frames / 44100.0)))
        assertTrue(10 * log10(q / e) > 14)
    }
}
