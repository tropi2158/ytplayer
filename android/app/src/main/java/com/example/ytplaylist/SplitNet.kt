package com.example.ytplaylist

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 모델 파일 하나를 MNN 엔진으로 열어 돌려요 (tools/native/split.cpp). 기기 안에서만 돌고 소리를 어디로 보내지 않아요 */
class SplitNet(file: File, part: Separate.Part, threads: Int) : Closeable {
    private val size = 4 * part.bins * part.times
    private fun buffer() = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder())
    private val inBytes = buffer(); private val outBytes = buffer()
    private val out = FloatArray(size)
    private var handle = open(file.path, part.bins, part.times, threads)

    init { if (handle == 0L) throw IOException("AI 모델을 열지 못했어요. 설정에서 AI 모델을 지우고 다시 해 주세요") }

    fun run(x: FloatArray): FloatArray {
        inBytes.asFloatBuffer().put(x)
        check(run(handle, inBytes, outBytes) == 0) { "모델 실행 실패" }
        outBytes.asFloatBuffer().get(out)
        return out
    }

    override fun close() { if (handle != 0L) close(handle); handle = 0L }

    private companion object {
        init { System.loadLibrary("c++_shared"); System.loadLibrary("MNN"); System.loadLibrary("split") }
        @JvmStatic external fun open(path: String, bins: Int, times: Int, threads: Int): Long
        @JvmStatic external fun run(handle: Long, input: ByteBuffer, output: ByteBuffer): Int
        @JvmStatic external fun close(handle: Long)
    }
}
