package com.example.ytplaylist

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** 실제 영상 제목으로 음원 찾기 성적 재기: YTM_BENCH=파일.json ([[영상 id, 제목, 올린이, 초], …]) */
class MatchBench {
    @Test fun run() {
        val f = System.getenv("YTM_BENCH"); assumeTrue(f != null)
        Ytm.webOnly = System.getenv("YTM_WEB") != null
        val a = org.json.JSONArray(java.io.File(f!!).readText())
        val l = (0 until a.length()).map { a.getJSONArray(it).let { x -> Track("https://www.youtube.com/watch?v=" + x.getString(0), x.getString(1), x.getString(2), "https://i.ytimg.com/vi/x/hqdefault.jpg", x.getLong(3)) } }
        val ex = Executors.newFixedThreadPool(6)
        val r = l.map { t -> ex.submit(Callable {
            val old = runCatching { Ytm.search((TitleClean.title(t.title, t.artist).replace(Regex("[\\[【(（].*?[\\]】)）]"), " ").trim() + " " + TitleClean.artist(t.artist)).take(90), Ytm.Find.SONG).mapNotNull { it.track }.take(8).firstOrNull { SongMatch.same(t, it) } }.getOrNull()
            Triple(t, old, SongMatch.songsOf(t))
        }) }.map { it.get() }
        println("[bench] old ${r.count { it.second != null }} sure ${r.count { it.third.firstOrNull()?.sure == true }} maybe ${r.count { it.third.isNotEmpty() && !it.third[0].sure }} none ${r.count { it.third.isEmpty() }} / ${r.size}")
        r.forEach { (t, o, n) -> val h = n.firstOrNull(); println("[bench] ${if (h == null) "X" else if (h.sure) "O" else "?"}${if (o != null) "o" else " "} ${t.title.take(60)} (${t.durationSec}) => ${h?.track?.let { "${it.title} / ${it.artist} (${it.durationSec})" }}") }
    }
}
