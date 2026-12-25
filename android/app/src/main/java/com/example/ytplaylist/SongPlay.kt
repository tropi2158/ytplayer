package com.example.ytplaylist

import android.content.Context
import android.content.SharedPreferences

/** 말로 틀기: "아이유 노래 틀어줘" */
object Spoken {
    internal fun clean(q: String) = q.replace(Regex("(플레이리스트|playlist)(에서|로)\\s*", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*(좀\\s*)?(틀어|재생|들려|켜)\\s*(줘|해|해줘|주세요|해 줘)?[.!?]*\\s*$"), "").replace(Regex("\\s*(의\\s*)?(노래|음악|곡)$"), "").trim()

    /** (목록 id, 곡들, 시작 자리). 못 찾으면 null */
    fun find(ctx: Context, p: SharedPreferences, raw: String): Triple<String, List<Track>, Int>? {
        val q = clean(raw)
        val lists = Store.load(p).filter { it.tracks.isNotEmpty() }
        if (q.isEmpty()) return lists.randomOrNull()?.let { l -> Triple(l.id, l.tracks.shuffled(), 0) }
        if (q == "좋아요") lists.firstOrNull { it.id == FAV_ID }?.let { return Triple(it.id, it.tracks.shuffled(), 0) }
        lists.firstOrNull { it.shownName().equals(q, true) }?.let { return Triple(it.id, it.tracks, 0) }
        val all = lists.flatMap { it.tracks }.distinctBy { it.url }
        val by = all.filter { t -> SongMatch.names(t.artist).any { it == q.lowercase().filter(Char::isLetterOrDigit) } }
        fun local(): Triple<String, List<Track>, Int>? {
            if (by.isNotEmpty()) return Triple(SEARCH_PID, by.shuffled(), 0)
            lists.firstOrNull { l -> l.tracks.any { it.title.contains(q, true) } }?.let { l -> return Triple(l.id, l.tracks, l.tracks.indexOfFirst { it.title.contains(q, true) }) }
            return lists.firstOrNull { it.shownName().contains(q, true) }?.let { Triple(it.id, it.tracks, 0) }
        }
        if (DataGuard.noNet || DataGuard.saving && by.isNotEmpty() || by.size >= 5) return local()
        return runCatching {
            val artist = Ytm.search(q, Ytm.Find.ARTIST).firstOrNull()?.takeIf { a -> SongMatch.names(a.title).any { it == q.lowercase().filter(Char::isLetterOrDigit) } }
            val l = if (artist != null) Ytm.page(artist.id).tracks else Ytm.search(q, Ytm.Find.SONG).firstNotNullOfOrNull { it.track }?.let { listOf(it) + Ytm.radio(videoIdOf(it.url)!!) }.orEmpty()
            if (l.isEmpty()) null else Triple(SEARCH_PID, l, 0)
        }.getOrNull() ?: local()
    }
}

/** 훑어듣기에서 들려줄 자리: 가장 많이 되풀이되는 가사(후렴)가 처음 나오는 곳 */
object Hook {
    fun start(lines: List<LyricLine>, durMs: Long): Long {
        val guess = if (durMs <= 0) 45_000L else (durMs * 0.33).toLong()
        val key = lines.map { l -> l.text.lowercase().filter { it.isLetterOrDigit() } }
        val n = key.filter { it.length >= 3 }.groupingBy { it }.eachCount()
        var best = -1; var top = 0
        for (i in lines.indices) {
            if (lines[i].ms < 15_000L || (durMs > 0 && lines[i].ms > durMs - 25_000L)) continue
            val s = (i until minOf(i + 4, lines.size)).sumOf { ((n[key[it]] ?: 1) - 1).coerceAtMost(5) }
            if (s > top && (n[key[i]] ?: 1) > 1) { top = s; best = i }
        }
        return if (best < 0 || top < 2) guess else (lines[best].ms - 1200L).coerceAtLeast(0L)
    }
}
