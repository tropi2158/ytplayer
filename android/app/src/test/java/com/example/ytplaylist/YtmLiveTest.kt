package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 진짜 서버에 물어보는 시험이라 평소엔 건너뛰어요. YTM_LIVE=1 gradle testDebugUnitTest */
class YtmLiveTest {
    private fun live() = assumeTrue(System.getenv("YTM_LIVE") != null)
    private fun show(n: String, l: List<Any?>) = println("[$n] ${l.size} " + l.take(3).joinToString(" / ") { it.toString().take(210) })

    @Test fun home() { live(); val h = Ytm.home(); h.forEach { println("[home] ${it.title} ${it.items.size} ${it.items[0].kind} ${it.items[0].title} | ${it.items[0].sub}") }; assertTrue(h.isNotEmpty()) }
    @Test fun chart() { live(); val c = Ytm.chart(); show("chart", c); assertTrue(c.size > 50); assertTrue(c.all { it.artist.isNotBlank() && it.durationSec > 0 }) }
    @Test fun albums() { live(); val a = Ytm.newAlbums(); show("new", a); assertTrue(a.size > 5) }
    @Test fun find() {
        live()
        for (f in Ytm.Find.entries) { val r = Ytm.search("아이유", f); show("find ${f.label}", r); assertTrue(r.size > (if (f == Ytm.Find.ARTIST) 0 else 3)) } // 가수는 서버가 몇 명만 줄 때가 있어요
        show("suggest", Ytm.suggest("아이"))
        assertEquals("UCTUR0sVEkD8T5MlSHqgaI_Q", Ytm.artistId("아이유"))
    }
    @Test fun radio() {
        live()
        val r = Ytm.radio("gdZLi9oWNZg"); show("radio", r); assertTrue(r.size > 20); assertTrue(r.none { it.url.endsWith("gdZLi9oWNZg") })
        assertTrue(Ytm.radio("jNQXAc9IVRw").isEmpty()); assertTrue(Ytm.isMusic("9bZkp7q19f0")); assertTrue(!Ytm.isMusic("jNQXAc9IVRw"))
    }
    @Test fun pages() {
        live()
        val a = Ytm.page("UCTUR0sVEkD8T5MlSHqgaI_Q"); show("artist ${a.title} ${a.sub} ${a.art?.take(60)}", a.tracks); a.shelves.forEach { println("   - ${it.title} ${it.items.size} ${it.items[0]}".take(220)) }
        val al = Ytm.page(a.shelves.first { it.title == "앨범" }.items[0].id); show("album ${al.title} | ${al.sub} | ${al.artist}", al.tracks)
        assertTrue(al.tracks.size > 5 && al.tracks.all { it.artist.isNotBlank() && it.thumb != null && it.durationSec > 0 })
    }
    @Test fun genres() {
        live()
        val g = Ytm.genres(); g.forEach { println("[genre] ${it.first} ${it.second.size}") }
        val p = Ytm.genre(g[0].second[1].params, g[0].second[1].name); println("[genre] ${p.title} ${p.shelves.map { it.title + it.items.size }}"); assertTrue(p.shelves.isNotEmpty())
        val all = Ytm.page("UCTUR0sVEkD8T5MlSHqgaI_Q").allId!!; show("all songs", Ytm.page(all).tracks); assertTrue(Ytm.page(all).tracks.size > 30)
        assertTrue(Ytm.mixPage("gdZLi9oWNZg", "BTS").tracks.size > 20)
    }
    @Test fun time() { assertEquals(224L, Ytm.seconds("3:44")); assertEquals(3724L, Ytm.seconds("1:02:04")); assertEquals(0L, Ytm.seconds("2.4억회")) }
}
