package com.example.ytplaylist

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 모델 파일 하나를 열어 돌려요. 기기 안에서만 돌고 소리를 어디로 보내지 않아요 */
class OnnxNet(file: File, private val part: Separate.Part, threads: Int) : Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(threads)
        // 큰 메모리를 미리 잡아 두지 않게
        o.setCPUArenaAllocator(false); o.setMemoryPatternOptimization(false)
        env.createSession(file.path, o)
    }
    private val name = session.inputNames.first()
    private val shape = longArrayOf(1, 4, part.bins.toLong(), part.times.toLong())
    private val size = 4 * part.bins * part.times
    private val input = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val out = FloatArray(size)

    fun run(x: FloatArray): FloatArray {
        input.clear(); input.put(x); input.flip()
        OnnxTensor.createTensor(env, input, shape).use { t ->
            session.run(mapOf(name to t)).use { r -> (r[0] as OnnxTensor).floatBuffer.get(out) }
        }
        return out
    }

    override fun close() = session.close()
}
