@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ytplaylist

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 진짜 재생기에 여러 곡을 넣고, 나눠 둔 곡만 제자리에서 바뀌는지 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.LEGACY)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.LEGACY)
class StemPlaybackTest {
    private val rate = 44100
    private fun wav(f: File, pcm: Pcm): File {
        val n = pcm.frames.toInt(); val b = ByteBuffer.allocate(44 + n * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(n * 4)
        val l = FloatArray(n); val r = FloatArray(n); pcm.read(0, n, l, r); for (i in 0 until n) { b.putShort(l[i].toInt().toShort()); b.putShort(r[i].toInt().toShort()) }
        f.writeBytes(b.array()); return f
    }

    @Test fun rightSongRightPlace() {
        val ctx = RuntimeEnvironment.getApplication() as Context
        val dir = File(ctx.cacheDir, "t").apply { mkdirs() }; val n = rate * 6
        // 반주는 시간이 갈수록 높아져서, 자리가 어긋나면 바로 드러나요
        fun back(i: Int) = 5000 * sin(2 * PI * (300 * (i / rate.toDouble()) + 40 * (i / rate.toDouble()) * (i / rate.toDouble())))
        val v = FloatArray(n) { (5000 * sin(2 * PI * 2000 * it / rate)).toFloat() }; val b = FloatArray(n) { back(it).toFloat() }
        val mix = FloatArray(n) { v[it] + b[it] }
        fun pcm(name: String, x: FloatArray) = Pcm(File(dir, name).also { it.delete() }, rate).also { it.append(x, x, n) }
        val song = pcm("m.pcm", mix); val file = wav(File(dir, "m.wav"), song)
        val stems = File(ctx.filesDir, "stems").apply { mkdirs() }
        Separate.pack(song, listOf(pcm("v.pcm", v)), File(stems, "AAAAAAAAAAA.stm")) {}
        Stems.load(ctx); repeat(100) { if (Stems.fileFor("AAAAAAAAAAA") == null || Stems.version == 0) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) } }
        assertEquals(2, Stems.ready["AAAAAAAAAAA"])
        SoundFx.updateKaraoke(true)

        class Got(val pts: Long, val offset: Long, val x: ShortArray)
        val got = ArrayList<Got>(); var pos = 0L; var offset = 0L
        val fake = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, m, a ->
            when (m.name) {
                "supportsFormat" -> true
                "getFormatSupport" -> 2
                "setOutputStreamOffsetUs" -> { offset = a[0] as Long; null }
                "handleBuffer" -> { val buf = a[0] as ByteBuffer; val s = ShortArray(buf.remaining() / 2); buf.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s); synchronized(got) { got += Got(a[1] as Long, offset, s) }; pos = (a[1] as Long) + s.size / 2 * 1_000_000L / rate; buf.position(buf.limit()); true }
                "getCurrentPositionUs" -> pos
                "hasPendingData" -> false
                "isEnded" -> true
                "getPlaybackParameters" -> androidx.media3.common.PlaybackParameters.DEFAULT
                "getFormatOffloadSupport" -> androidx.media3.exoplayer.audio.AudioOffloadSupport.DEFAULT_UNSUPPORTED
                else -> when (m.returnType) { java.lang.Boolean.TYPE -> false; java.lang.Integer.TYPE -> 0; java.lang.Long.TYPE -> 0L; else -> null }
            }
        } as AudioSink
        val f = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioRenderers(context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector, enableDecoderFallback: Boolean, audioSink: AudioSink, eventHandler: android.os.Handler, eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener, out: ArrayList<androidx.media3.exoplayer.Renderer>) {
                out.add(SongAudioRenderer(context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, StemSink(fake)))
            }
        }
        val p = ExoPlayer.Builder(ctx, f).setUsePlatformDiagnostics(false).build()
        fun item(id: String, k: Int) = MediaItem.Builder().setMediaId("$k|https://www.youtube.com/watch?v=$id").setUri(Uri.fromFile(file)).build()
        p.setMediaItems(listOf(item("BBBBBBBBBBB", 0), item("AAAAAAAAAAA", 1), item("CCCCCCCCCCC", 2))); p.prepare(); p.play()
        fun until(what: String, ok: () -> Boolean) { val t = System.currentTimeMillis(); while (!ok()) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10)); Thread.sleep(3); p.playerError?.let { throw it }; if (System.currentTimeMillis() - t > 40_000) throw AssertionError("$what: ${p.playbackState} ${p.currentMediaItemIndex} ${p.currentPosition} 받은 조각 ${got.size}") } }
        until("끝까지") { p.playbackState == Player.STATE_ENDED }
        fun voice(g: Got): Double { var c = 0.0; var s = 0.0; val m = g.x.size / 2; for (i in 0 until m) { c += g.x[i * 2] * cos(2 * PI * 2000 * i / rate); s += g.x[i * 2] * sin(2 * PI * 2000 * i / rate) }; return hypot(c, s) * 2 / m }
        val all = synchronized(got) { got.toList() }.filter { it.x.size > 1000 }
        val songs = all.groupBy { it.offset }.values.toList(); assertEquals(3, songs.size)
        println("목소리 크기: " + songs.map { s -> s.drop(8).map(::voice).average().toInt() })
        assertTrue(songs[0].map(::voice).average() > 4500); assertTrue(songs[2].map(::voice).average() > 4500)
        assertTrue(songs[1].drop(8).map(::voice).average() < 60)
        // 나눈 곡의 반주가 원래 자리와 같은지 (1ms 안쪽)
        fun off(g: Got): Double { val at = ((g.pts - g.offset) * rate / 1e6).toInt(); var e = 0.0; for (i in 0 until g.x.size / 2) { val d = g.x[i * 2] - back(at + i); e += d * d }; return Math.sqrt(e / (g.x.size / 2)) }
        println("반주 자리 오차 " + songs[1].drop(8).dropLast(1).map(::off).max()); assertTrue(songs[1].drop(8).dropLast(1).map(::off).max() < 300)
        // 가운데로 건너뛰어도
        synchronized(got) { got.clear() }; p.seekTo(1, 3000); until("건너뛰기") { synchronized(got) { got.count { it.x.size > 1000 } } > 20 }
        val s = synchronized(got) { got.toList() }.filter { it.x.size > 1000 }; val first = s.first().offset
        val t = s.filter { it.offset == first }.drop(8).take(8); assertTrue(t.map(::voice).average() < 60); assertTrue(t.map(::off).max() < 300)
        // 다시 켜면 원래 노래
        SoundFx.updateKaraoke(false); synchronized(got) { got.clear() }; p.seekTo(1, 1000); until("다시 켜기") { synchronized(got) { got.count { it.x.size > 1000 } } > 20 }
        assertTrue(synchronized(got) { got.toList() }.filter { it.x.size > 1000 }.drop(8).take(8).map(::voice).average() > 4500)
        // 악기 볼륨은 그 곡에만: 가운데 곡의 목소리만 끄기
        // (WAV는 되감으면 재생기가 곡 바뀜을 늦게 알려서 새로 틀어요. 유튜브 노래처럼 압축된 소리는 괜찮아요)
        Stems.updateVolume("AAAAAAAAAAA", 0, 0f); p.stop(); synchronized(got) { got.clear() }; p.seekTo(0, 0); p.prepare(); until("곡마다 볼륨") { p.playbackState == Player.STATE_ENDED }
        val each = synchronized(got) { got.toList() }.filter { it.x.size > 1000 }.groupBy { it.offset }.values.map { s -> s.drop(8).map(::voice).average() }
        println("곡마다 목소리 크기: " + each.map { it.toInt() })
        assertEquals(3, each.size); assertTrue(each[0] > 4500); assertTrue(each[1] < 60); assertTrue(each[2] > 4500)
        Stems.resetVolume("AAAAAAAAAAA"); assertTrue(Stems.mix.isEmpty())
        p.release()
    }
}
