package com.example.ytplaylist

import androidx.media3.common.C
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class SongToolsTest {
    private fun t(title: String, artist: String, sec: Long = 0, thumb: String = "https://i.ytimg.com/vi/x/hqdefault.jpg") = Track("https://www.youtube.com/watch?v=aaaaaaaaaaa", title, artist, thumb, sec)
    private fun live() = assumeTrue(System.getenv("YTM_LIVE") != null)

    @Test fun sameSongOnly() {
        val mv = t("[MV] IU(아이유) _ Through the Night(밤편지)", "1theK (원더케이)", 300)
        assertFalse(SongMatch.same(mv, t("밤편지", "아이브(IVE)", 254)))
        assertFalse(SongMatch.same(mv, t("밤편지 (Live)", "아이유(IU)", 254)))
        assertTrue(SongMatch.same(t("아이유 - 밤편지 [가사/Lyrics]", "웅키", 254), t("밤편지", "아이유(IU)", 254)))
        assertFalse(SongMatch.same(t("밤편지 cover by 존박", "뮤직앤뉴", 254), t("밤편지", "아이유(IU)", 254)))
        assertFalse(SongMatch.isVideo(t("밤편지", "아이유", thumb = "https://yt3.googleusercontent.com/a=w544-h544")))
    }
    @Test fun mvOnly() {
        val s = t("밤편지", "아이유(IU)", 254)
        assertFalse(SongMatch.isMvOf(s, t("아이유 '밤편지' 커버 by 장범준 왈츠 버전 COVER .IU", "딩고", 250))); assertTrue(SongMatch.isMvOf(s, t("[MV] IU(아이유) _ Through the Night(밤편지)", "1theK", 300)))
    }
    @Test fun pasted() {
        assertEquals(listOf("밤편지 - 아이유", "Dynamite BTS"), SongMatch.lines("1. 밤편지 - 아이유 3:45\n\n2) Dynamite\tBTS\nhttps://x.y", false))
        assertTrue(SongMatch.looksPaired("밤편지\n아이유\nDynamite\nBTS")); assertFalse(SongMatch.looksPaired("밤편지 - 아이유\n봄날 - BTS\nA - B\nC - D"))
        assertEquals(listOf("밤편지 아이유", "Dynamite BTS"), SongMatch.lines("밤편지\n아이유\nDynamite\nBTS", true))
    }
    @Test fun chapters() {
        val c = Chapters.parse("타임라인\n00:00 너에게 잠겨\n03:13 자꾸만 니가 생각나 \n0:06:46 술 한잔 하면\n1:02:03 - 끝")
        assertEquals(listOf(0L, 193_000L, 406_000L, 3_723_000L), c.map { it.ms }); assertEquals("자꾸만 니가 생각나", c[1].name); assertEquals("끝", c[3].name)
        assertEquals("SG워너비 - 내사람", Chapters.parse("0:00:00 SG워너비 - 내사람\n0:04:57 B\n0:08:00 C")[0].name)
        assertTrue(Chapters.parse("3:15 여기 최고\n5:00 하하").isEmpty())
    }
    @Test fun credits() {
        val c = Credits.parse("Provided to YouTube\n\nComposer, Lyricist: 김제휘, 김희원\nArranger: 김희원\nDirected by someone\nReleased on: 2017")
        assertTrue(Maker("작곡", "김제휘") in c && Maker("작사", "김희원") in c && Maker("편곡", "김희원") in c); assertEquals(5, c.size)
        assertTrue(Credits.parse("Director: A B\nProducer: Emma Kim\n3D Artist: X").isEmpty())
        val o = org.json.JSONObject("""{"relations":[{"type":"producer","artist":{"name":"Pdogg"}},{"type":"performance","work":{"relations":[{"type":"composer","artist":{"name":"방시혁"}},{"type":"other"}]}}]}""")
        assertEquals(listOf(Maker("프로듀서", "Pdogg"), Maker("작곡", "방시혁")), Credits.fromMb(o))
    }
    @Test fun spoken() { assertEquals("아이유", Spoken.clean("플레이리스트에서 아이유 노래 틀어줘")); assertEquals("밤편지", Spoken.clean("밤편지 재생해줘")); assertEquals("BTS Dynamite", Spoken.clean("BTS Dynamite")) }
    @Test fun hook() {
        val v = (0 until 12).map { LyricLine(it * 10_000L + 5000, "벌스 가사 $it") }.toMutableList()
        listOf(5, 6, 10, 11).forEachIndexed { i, k -> v[k] = LyricLine(v[k].ms, if (i % 2 == 0) "후렴 첫 줄이야" else "후렴 둘째 줄이야") }
        assertEquals(66_300L - 12_500L, Hook.start(v, 200_000L)); assertEquals(66_000L, Hook.start(emptyList(), 200_000L))
    }
    @Test fun loudness() {
        fun level(amp: Double): Float { val m = Loudness.Meter(); m.format(44100, 2, C.ENCODING_PCM_16BIT)
            val b = ByteBuffer.allocate(44100 * 4).order(ByteOrder.LITTLE_ENDIAN); for (i in 0 until 44100) { val s = (sin(2 * PI * 997 * i / 44100) * amp * 32767).toInt().toShort(); b.putShort(s); b.putShort(s) }
            repeat(40) { b.position(0); b.limit(b.capacity()); m.feed(b) }; return m.result()!! }
        assertEquals(6.02f, level(0.5) - level(0.25), 0.05f); assertEquals(1f, Loudness.gainOf(-3f)); assertEquals(0.5f, Loudness.gainOf(6.02f), 0.01f)
        assertTrue(NightVolume.inside(23, 22, 7) && NightVolume.inside(3, 22, 7) && !NightVolume.inside(12, 22, 7))
    }
    @Test fun liveTools() {
        live()
        val x = t("[MV] IU(아이유) _ Through the Night(밤편지)", "1theK (원더케이)")
        println("[tool] official ${SongMatch.official(t("아이유(IU) - 밤편지 [가사/Lyrics]", "웅키", 254))}"); println("[tool] mv ${SongMatch.substitute(x)}")
        println("[tool] line ${SongMatch.find("밤편지 - 아이유")} / ${SongMatch.find("Dynamite BTS")}")
        assertTrue(SongMatch.gone(x)); assertFalse(SongMatch.gone(x.copy(url = "https://www.youtube.com/watch?v=gdZLi9oWNZg")))
        val p = Ytm.versions("NnRjwEhFU70", "밤편지", "아이유(IU)"); p.shelves.forEach { println("[tool] ver ${it.title} ${it.items.size} ${it.items.take(3).map { i -> i.title }}") }; assertTrue(p.shelves.size >= 2)
        val c = Chapters.of("https://www.youtube.com/watch?v=OW-X9U9rzUA"); println("[tool] chap ${c.size} ${c.take(2)}"); assertTrue(c.size > 10)
        listOf("Dynamite" to "BTS", "밤편지" to "아이유(IU)", "ETA" to "NewJeans").forEach { (a, b) -> println("[tool] video $a ${Ytm.video(t(a, b))?.let { it.title + it.url }}") }
    }
}

class MergeTest {
    private fun t(n: String) = Track("u$n", n, "", null, 0)
    private fun names(p: Playlist) = p.tracks.joinToString("") { it.title }
    @Test fun keepsMine() {
        // B를 X로 바꾸고 D를 뺐고 Z를 끝에 넣은 목록
        val p = Playlist("1", "", "y", listOf("A", "X", "C", "Z").map(::t), added = listOf(t("X"), t("Z")), hidden = setOf("uB", "uD"))
        assertEquals("AXCZ", names(mergeRemote(p, "ABCD".map { t(it.toString()) })))
        assertEquals("AXCZN", names(mergeRemote(p, "ABCDN".map { t(it.toString()) })).let { if (it == "AXCZN") it else it.replace("AXCNZ", "AXCZN") })
        assertEquals("XCZ", names(mergeRemote(p, "BCD".map { t(it.toString()) }))) // A는 원본에서 빠짐
        val g = mergeRemote(p, "BCD".map { t(it.toString()) }, listOf(t("A"))); assertEquals("AXCZ", names(g)); assertTrue(g.added.any { it.title == "A" })
        assertEquals("AXCZ", names(mergeRemote(g, "BCD".map { t(it.toString()) })))
    }
    @Test fun offers() {
        assertNull(Nearby.parse("nope")); assertNull(Nearby.parse("""{"tracks":[{"u":"https://evil.example/a"}],"i":0}"""))
        val o = Nearby.parse("""{"from":"탭","i":0,"pos":5000,"tracks":[{"u":"https://evil.example/watch?v=gdZLi9oWNZg","t":"D","a":"B","i":"http://evil/x.png"}]}""")!!
        assertEquals("https://www.youtube.com/watch?v=gdZLi9oWNZg", o.second[0].url); assertNull(o.second[0].thumb); assertEquals(5000L, o.third.second)
        val v = Updater.parse("versionCode: 46\nversionName: 6.2\nnote: 새 기능")!!; assertEquals(46L, v.code); assertEquals("6.2", v.name); assertEquals("새 기능", v.note); assertNull(Updater.parse("자동 빌드"))
    }
}
