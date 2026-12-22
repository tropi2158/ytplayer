package com.example.ytplaylist

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.random.Random

class TasteTest {
    private fun t(n: Int, a: String) = Track("u$a$n", "노래$n", a, null, 200)
    @Test fun picks() {
        val a = Taste.Pool((0 until 60).map { t(it, "가수${it % 20}") to 1 }); val b = Taste.Pool((0 until 60).map { t(it, "밴드${it % 20}") to 1 })
        val l = Taste.pick(listOf(a, b), 20, emptyMap(), setOf("u가수00"), Random(1))
        assertEquals(20, l.size); assertEquals(10, l.count { it.artist.startsWith("가수") }); assertTrue(l.none { it.url == "u가수00" }); assertTrue(l.groupBy { it.artist }.all { it.value.size <= 2 })
        // 자주 듣는 가수와 여러 목록에 나온 곡이 더 자주 뽑혀요
        val love = mapOf("가수3" to 7_200_000L)
        fun hits(p: Taste.Pool, m: Map<String, Long>, f: (Track) -> Boolean) = (0 until 300).sumOf { s -> Taste.pick(listOf(p), 10, m, emptySet(), Random(s)).count(f) }
        assertTrue(hits(a, love) { it.artist == "가수3" } > 1.5 * hits(a, emptyMap()) { it.artist == "가수3" })
        val c = Taste.Pool(a.songs.mapIndexed { i, x -> x.first to if (i == 7) 4 else 1 }); assertTrue(hits(c, emptyMap()) { it.url == "u가수77" } > 2 * hits(a, emptyMap()) { it.url == "u가수77" })
    }
    @Test fun live() {
        assumeTrue(System.getenv("YTM_LIVE") != null)
        org.schabi.newpipe.extractor.NewPipe.init(NewPipeDownloader(), org.schabi.newpipe.extractor.localization.Localization("ko", "KR"), org.schabi.newpipe.extractor.localization.ContentCountry("KR"))
        val thin = ArrayList<String>()
        for (k in Taste.ALL) {
            val p = Taste.pool(k); if (p.songs.size < 40) thin += k.name
            println("[taste] ${k.name} ${p.songs.size} 겹침 ${p.songs.count { it.second > 1 }} | ${Taste.pick(listOf(p), 7, emptyMap(), emptySet()).joinToString(" / ") { it.shownTitle.take(26) + "·" + it.shownArtist.take(12) }}")
        }
        println("[taste] 적은 장르 $thin"); assertTrue(thin.size <= 2)
    }
}
