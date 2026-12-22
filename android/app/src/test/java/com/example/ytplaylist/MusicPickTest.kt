package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPickTest {
    private fun t(title: String, artist: String) = Track("u$title", title, artist, null, 200)

    @Test fun `제목이 맞는 노래만 이어 붙여요`() {
        assertTrue(YtRepo.sameSong("[MV] 아이유(IU) - 밤편지", "밤편지"))
        assertFalse(YtRepo.sameSong("제주도 3박 4일 브이로그", "밤편지"))
    }

    @Test fun `음악처럼 보이는 영상만 골라요`() {
        assertTrue(YtRepo.looksMusic(t("Dynamite Official MV", "HYBE")))
        assertTrue(YtRepo.looksMusic(t("라일락", "아이유 - Topic")))
        assertFalse(YtRepo.looksMusic(t("먹방 브이로그", "누군가")))
    }

    @Test fun `같은 가수가 많은 목록이 먼저 와요`() {
        val a = Playlist("a", "a", "", listOf(t("1", "X")))
        val b = Playlist("b", "b", "", listOf(t("2", "Y"), t("3", "Y")))
        assertEquals(listOf("b", "a"), matchLists(listOf(a, b), listOf(t("4", "Y"))).map { it.id })
        assertEquals(listOf("a", "b"), matchLists(listOf(a, b), listOf(t("4", "Z"))).map { it.id })
    }
}
