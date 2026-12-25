package com.example.playlist

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.ytplaylist.Pcm
import com.example.ytplaylist.Resampled
import com.example.ytplaylist.Separate
import com.example.ytplaylist.ThreadPick
import com.example.ytplaylist.VocalRemover
import net.sourceforge.jaad.aac.Decoder
import net.sourceforge.jaad.aac.Receiver
import okhttp3.OkHttpClient
import okhttp3.Request
import org.mp4parser.boxes.iso14496.part1.objectdescriptors.ESDescriptor
import org.mp4parser.boxes.iso14496.part14.ESDescriptorBox
import org.mp4parser.boxes.sampleentry.AudioSampleEntry
import org.mp4parser.muxer.container.mp4.MovieCreator
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.min

/**
 * 목소리를 뺀 노래 파일(wav) 만들기. PC 재생기(JavaFX)는 재생 중에 소리를 만질 수 없어서 미리 만들어 두고 그 파일을 틀어요.
 * 계산은 안드로이드와 같은 코드(VocalRemover, Separate)예요. 화면에 기대지 않아요.
 */
object BackingMaker {
    /** 안드로이드가 쓰는 목소리 모델의 원본 (PC는 ONNX로 돌려요) */
    private const val MODEL_URL = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR_MDXNET_9482.onnx"
    private const val MODEL_SHA = "f4f365207c56deb115bceedff3ad8fe98a751c745f9e370cecec6226b8b47184"

    class Stopped : Exception()

    /** m4a(AAC) → 16비트 스테레오 PCM */
    fun decode(src: File, out: File, on: (Float) -> Unit): Pcm {
        val track = MovieCreator.build(src.path).tracks.firstOrNull { it.handler == "soun" } ?: throw IOException("소리가 없는 파일이에요")
        val esds = (track.sampleEntries.first() as AudioSampleEntry).getBoxes(ESDescriptorBox::class.java).firstOrNull() ?: throw IOException("열 수 없는 소리 형식이에요")
        val dec = Decoder.create((esds.descriptor as ESDescriptor).decoderConfigDescriptor.audioSpecificInfo.configBytes)
        out.delete()
        var pcm: Pcm? = null
        val take = Receiver { ch, n, rate ->
            val p = pcm ?: Pcm(out, rate).also { pcm = it }
            p.append(ch[0], ch.getOrElse(1) { ch[0] }, n)
        }
        try {
            val list = track.samples; val last = list.size.coerceAtLeast(1)
            list.forEachIndexed { i, s ->
                val b = s.asByteBuffer(); val x = ByteArray(b.remaining()); b.get(x)
                dec.decodeFrame(x, take)
                if (i % 200 == 0) on(i.toFloat() / last)
            }
            return pcm ?: throw IOException("빈 파일이에요")
        } catch (e: Throwable) { pcm?.close(); throw e }
    }

    /** 바로 빼기 (AI 없이, 몇 초) */
    fun karaoke(song: Pcm, level: Int, out: File, on: (Float) -> Unit) = Wav(out, song.rate).use { w ->
        val v = VocalRemover(song.rate).apply { strength = level }
        val n = 8192; val l = FloatArray(n); val r = FloatArray(n)
        var at = 0L
        // 결과가 SIZE 만큼 늦게 나와서 앞은 버리고 뒤를 더 밀어 넣어요
        var drop = VocalRemover.SIZE
        while (at < song.frames + VocalRemover.SIZE) {
            val c = min(n.toLong(), song.frames + VocalRemover.SIZE - at).toInt()
            song.read(at, c, l, r)
            var m = 0
            for (i in 0 until c) { v.step(l[i], r[i]); if (drop > 0) drop-- else { l[m] = v.outA * 1.12f; r[m] = v.outB * 1.12f; m++ } }
            w.write(l, r, m); at += c
            on(at.toFloat() / song.frames)
        }
    }

    /** AI로 목소리를 골라내서 원래 노래에서 빼기 */
    fun ai(song: Pcm, model: File, temp: File, out: File, stop: () -> Boolean, on: (Float) -> Unit) {
        val cores = Runtime.getRuntime().availableProcessors()
        val pick = ThreadPick(listOf(cores, cores / 2, cores / 4).map { it.coerceIn(1, 12) }.distinct(), 0)
        var net: Net? = null; var using = 0
        fun run(x: FloatArray): FloatArray {
            if (stop()) throw Stopped()
            if (pick.now != using) { net?.close(); net = null; net = Net(model, Separate.VOCALS, pick.now); using = pick.now }
            val from = System.nanoTime()
            return net!!.run(x).also { pick.took(System.nanoTime() - from) }
        }
        try {
            Separate.pick(song, Separate.VOCALS, temp, ::run) { on(it * 0.97f) }.use { voice ->
                val src = Resampled(voice, song.rate)
                val n = 16384; val l = FloatArray(n); val r = FloatArray(n); val vl = FloatArray(n); val vr = FloatArray(n)
                Wav(out, song.rate).use { w ->
                    var at = 0L
                    while (at < song.frames) {
                        val c = min(n.toLong(), song.frames - at).toInt()
                        song.read(at, c, l, r); src.read(at, c, vl, vr)
                        for (i in 0 until c) { l[i] -= vl[i]; r[i] -= vr[i] }
                        w.write(l, r, c); at += c
                    }
                }
            }
        } finally { net?.close() }
    }

    fun fetchModel(to: File, on: (Float) -> Unit) {
        if (to.exists()) return
        to.parentFile.mkdirs()
        val part = File(to.path + ".part"); val sum = MessageDigest.getInstance("SHA-256")
        OkHttpClient().newCall(Request.Builder().url(MODEL_URL).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("AI 모델을 받지 못했어요 (${r.code})")
            val body = r.body!!; val all = body.contentLength().coerceAtLeast(1); var got = 0L; val b = ByteArray(1 shl 16)
            part.outputStream().use { o -> body.byteStream().use { i -> while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); sum.update(b, 0, n); got += n; on(got.toFloat() / all) } } }
        }
        if (sum.digest().joinToString("") { "%02x".format(it) } != MODEL_SHA) { part.delete(); throw IOException("받은 AI 모델이 온전하지 않아요. 다시 해 주세요") }
        if (!part.renameTo(to)) throw IOException("AI 모델을 저장하지 못했어요")
    }

    /** 모델 돌리기 */
    private class Net(file: File, part: Separate.Part, threads: Int) : Closeable {
        private val env = OrtEnvironment.getEnvironment()
        private val session: OrtSession = OrtSession.SessionOptions().use { o ->
            o.setIntraOpNumThreads(threads)
            env.createSession(file.path, o)
        }
        private val name = session.inputNames.first()
        private val shape = longArrayOf(1, 4, part.bins.toLong(), part.times.toLong())
        private val size = 4 * part.bins * part.times
        private val input = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private val out = FloatArray(size)

        fun run(x: FloatArray): FloatArray {
            input.clear(); input.put(x); input.flip()
            OnnxTensor.createTensor(env, input, shape).use { t -> session.run(mapOf(name to t)).use { r -> (r[0] as OnnxTensor).floatBuffer.get(out) } }
            return out
        }

        override fun close() = session.close()
    }

    /** 16비트 스테레오 wav 쓰기 */
    private class Wav(file: File, private val rate: Int) : Closeable {
        private val f = RandomAccessFile(file, "rw").also { it.setLength(0); it.write(ByteArray(44)) }
        private var bytes = 0L
        private var buf = ByteArray(0)

        fun write(l: FloatArray, r: FloatArray, n: Int) {
            if (buf.size < n * 4) buf = ByteArray(n * 4)
            val b = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until n) { b.putShort(l[i].coerceIn(-32768f, 32767f).toInt().toShort()); b.putShort(r[i].coerceIn(-32768f, 32767f).toInt().toShort()) }
            f.write(buf, 0, n * 4); bytes += n * 4
        }

        override fun close() {
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt((36 + bytes).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
                .putInt(rate).putInt(rate * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(bytes.toInt())
            f.seek(0); f.write(h.array()); f.close()
        }
    }
}
