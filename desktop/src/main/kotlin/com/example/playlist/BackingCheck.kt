package com.example.playlist

import java.io.File

/** 윈도우 빌드에서 반주 만들기가 진짜로 되는지 확인: m4a 풀기 → 바로 빼기 → AI (.github/workflows/desktop.yml) */
fun main(args: Array<String>) {
    val d = File(args[1]).apply { mkdirs() }
    BackingMaker.decode(File(args[0]), File(d, "song.pcm")) {}.use { song ->
        check(song.frames > song.rate * 5L)
        BackingMaker.karaoke(song, 1, File(d, "quick.wav")) {}
        val model = File(d, "vocals.onnx")
        BackingMaker.fetchModel(model) {}
        val from = System.nanoTime()
        BackingMaker.ai(song, model, File(d, "voice.pcm"), File(d, "ai.wav"), { false }) {}
        println("AI ${(System.nanoTime() - from) / 1_000_000}ms, 노래 ${song.frames / song.rate}초")
        val want = 44 + song.frames * 4
        listOf("quick.wav", "ai.wav").forEach { check(File(d, it).length() == want) { "$it 길이가 달라요" } }
    }
    println("BACKING OK")
    System.exit(0)
}
