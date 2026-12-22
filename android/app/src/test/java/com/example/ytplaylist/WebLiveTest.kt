package com.example.ytplaylist

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** 유튜브 뮤직이 막힌 곳에서도 모두 채워지는지 (일반 유튜브만으로) */
class WebLiveTest {
    @Before fun on() { assumeTrue(System.getenv("YTM_LIVE") != null); Ytm.webOnly = true }
    @After fun off() { Ytm.webOnly = false }
    private fun p(n: String, l: List<Any>) { println("[web] $n ${l.size} ${l.take(3).joinToString(" / ") { (it as? Track)?.let { t -> t.title + "|" + t.artist + "|" + t.durationSec } ?: (it as Ytm.Item).let { x -> x.title + "|" + x.sub + "|" + x.id } }}".take(330)) }
    @Test fun all() {
        val h = Ytm.home(); h.forEach { p(it.title, it.items) }; assertTrue(h.size >= 2)
        val pl = h[0].items.first { it.kind == Ytm.Kind.LIST }
        val g = Ytm.genres(); assertTrue(g.size == 2 && g[0].second.size >= 12)
        val gp = Ytm.genre(g[0].second[6].params, g[0].second[6].name); gp.shelves.forEach { p("장르 ${gp.title} ${it.title}", it.items) }; assertTrue(gp.shelves.isNotEmpty())
        val r = Ytm.radio("NnRjwEhFU70"); p("radio", r); assertTrue(r.size > 12)
        for (f in Ytm.Find.entries) { val l = Ytm.search("아이유", f); p("찾기 ${f.label}", l); assertTrue(l.isNotEmpty()) }
        val a = Ytm.page(Ytm.artistId("아이유")!!); p("가수 ${a.title}", a.tracks); a.shelves.forEach { p("  ${it.title}", it.items) }; assertTrue(a.tracks.size >= 5)
        p("영상", listOfNotNull(Ytm.video(Track("https://www.youtube.com/watch?v=HaEYUJ2aRHs", "Dynamite", "BTS", null, 200))))
        Ytm.versions("NnRjwEhFU70", "밤편지", "아이유(IU)").shelves.forEach { p("버전 ${it.title}", it.items) }
        println("[web] list id ${pl.id}")
    }
    @Test fun lists() {
        org.schabi.newpipe.extractor.NewPipe.init(NewPipeDownloader(), org.schabi.newpipe.extractor.localization.Localization("ko", "KR"), org.schabi.newpipe.extractor.localization.ContentCountry("KR"))
        val c = Ytm.chart(); p("chart", c); assertTrue(c.size > 20)
    }
}
