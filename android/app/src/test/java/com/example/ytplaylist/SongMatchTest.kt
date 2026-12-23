package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 음원 찾기의 고르는 부분 (인터넷 없이) */
class SongMatchTest {
    private fun t(id: String, title: String, artist: String, sec: Long) = Track("https://www.youtube.com/watch?v=$id", title, artist, null, sec)
    private val found = listOf(
        t("aaaaaaaaaa1", "Marigold", "あいみょん - Topic", 307),
        t("aaaaaaaaaa2", "Marigold (Instrumental)", "あいみょん - Topic", 307),
        t("aaaaaaaaaa3", "Harunohi", "あいみょん - Topic", 327),
        t("aaaaaaaaaa4", "MARIGORUDO", "KAWAII BOX - Topic", 308),
    )
    private val video = t("vvvvvvvvvvv", "아이묭 - 메리골드 가사 해석", "가사채널", 308)

    /** 원곡은 일본어·영어, 영상은 한글 제목 */
    @Test fun koreanTitleFindsForeignSong() {
        val lead = SongMatch.lead(found)!!
        assertNull(SongMatch.rate(video, null, found[0], emptySet(), 0))
        val hit = SongMatch.cross(video, found[0], setOf(lead), 0)!!
        assertFalse(hit.sure) // 길이만 보고 고른 건 알아서 바꾸지 않아요
        assertNull(SongMatch.cross(video, found[1], setOf(lead), 1)) // 반주
        assertNull(SongMatch.cross(video, found[2], setOf(lead), 2)) // 길이가 다름
        assertNull(SongMatch.cross(video, found[3], setOf(lead), 3)) // 다른 가수
    }

    @Test fun noLeadWhenArtistsDiffer() = assertNull(SongMatch.lead(listOf(t("a", "x", "가 - Topic", 1), t("b", "y", "나 - Topic", 1), t("c", "z", "Release - Topic", 1), t("d", "w", "Release - Topic", 1))))

    @Test fun karaokeGoesLast() {
        val k = t("kkkkkkkkkkk", "밤편지 (Karaoke Version)", "Release - Topic", 260)
        val s = t("sssssssssss", "밤편지", "아이유 - Topic", 254)
        assertEquals(listOf(s, k), SongMatch.order("아이유 밤편지", listOf(k, s), emptyList()))
    }
}
