package com.example.ytplaylist

// 안드로이드에서 가져다 쓰는 음원 찾기 코드가 기대하는 것들을 PC 쪽에 이어 줘요

import org.json.JSONArray

typealias Track = com.example.playlist.Track

object Store {
    fun trackToJson(t: Track) = com.example.playlist.Store.trackToJson(t)
    fun parseTracks(a: JSONArray) = com.example.playlist.Store.parseTracks(a)
}

object YtRepo {
    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    internal fun sameSong(video: String, song: String): Boolean { val v = plain(video); val g = plain(song.substringBefore('(')); return g.length >= 2 && v.contains(g) }

    private val MUSIC = Regex("""m/?v\b|official|audio|lyric|가사|뮤직비디오|feat\.|ft\.|live clip|performance""", RegexOption.IGNORE_CASE)
    internal fun looksMusic(t: Track) = t.artist.endsWith("- Topic") || t.artist.endsWith("VEVO", true) || MUSIC.containsMatchIn(t.title)

    fun loadPlaylist(url: String) = com.example.playlist.YtRepo.loadPlaylist(url)
}

/** PC에는 데이터 아끼기가 없어요 */
object DataGuard {
    const val savedOnly = false
    const val noNet = false
    fun allowed(url: String) = true
}
