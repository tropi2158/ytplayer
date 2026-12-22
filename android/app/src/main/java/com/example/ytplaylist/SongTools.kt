package com.example.ytplaylist

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** 같은 노래의 다른 영상을 찾는 일: 음원으로 바꾸기, 사라진 곡 대신하기, 글로 적힌 목록 옮기기 */
object SongMatch {
    private val OTHER = listOf("cover", "커버", "live", "라이브", "remix", "리믹스", "inst", "instrumental", "karaoke", "노래방", "mr", "sped up", "slowed", "nightcore", "8d", "piano", "피아노", "reaction", "teaser", "티저", "직캠", "fancam", "연속", "모음", "playlist")
    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun words(s: String) = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase()).map { it.value }.toSet()
    private fun flags(s: String): Set<String> { val w = words(s); val low = s.lowercase(); return OTHER.filter { if (it.all { c -> c in 'a'..'z' }) it in w else low.contains(it) }.toSet() }

    /** 가수 이름의 여러 표기: "아이유(IU)" → 아이유, iu */
    internal fun names(artist: String) = TitleClean.artist(artist).split('(', ')', ',', '&', '/', '·').map(::plain).filter { it.length >= 2 }

    /** 공식 영상 mv 가 이 노래(t)의 원곡 영상인지: 커버·라이브가 아니고 같은 가수 */
    fun isMvOf(t: Track, mv: Track): Boolean {
        val all = plain(mv.title + " " + mv.artist)
        return YtRepo.sameSong(mv.title, t.title) && flags(mv.title) == flags(t.title) && names(t.artist).any { all.contains(it) }
    }

    /** hit 가 t 와 같은 노래의 같은 버전인지 */
    fun same(t: Track, hit: Track, loose: Boolean = false): Boolean {
        val song = hit.title.substringBefore('(').substringBefore('[').trim().ifBlank { hit.title }
        if (!YtRepo.sameSong(t.title, song)) return false
        // 라이브·커버·리믹스 여부가 다르면 다른 노래로 봐요
        if (flags(hit.title) != flags(t.title)) return false
        val here = plain(t.title + " " + t.artist)
        if (names(hit.artist).none { here.contains(it) }) return false
        return loose || t.durationSec <= 0 || hit.durationSec <= 0 || abs(t.durationSec - hit.durationSec) <= 60
    }

    /** 영상으로 담긴 곡인지 (음원은 앨범 그림을 써요) */
    fun isVideo(t: Track) = t.thumb?.contains("ytimg") != false && !t.artist.endsWith("- Topic")

    private fun query(t: Track): String {
        val name = TitleClean.title(t.title, t.artist).replace(Regex("[\\[【(（].*?[\\]】)）]"), " ").trim().ifBlank { t.title }
        return (name + " " + TitleClean.artist(t.artist)).take(90)
    }

    fun official(t: Track): Track? = Ytm.search(query(t), Ytm.Find.SONG).mapNotNull { it.track }.take(8).firstOrNull { it.url != t.url && same(t, it) }

    fun substitute(t: Track): Track? = official(t)
        ?: Ytm.search(query(t), Ytm.Find.VIDEO).mapNotNull { it.track }.take(10).firstOrNull { it.url != t.url && same(t, it, loose = true) }

    /** 유튜브에서 볼 수 없게 됐는지. 확실할 때만 true (인터넷 문제면 false) */
    fun gone(t: Track): Boolean = Net.status("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(t.url, "UTF-8")).let { it == 400 || it == 403 || it == 404 }

    // ----- 글로 적힌 목록 -----
    private val LEAD = Regex("^\\s*(?:\\d{1,3}\\s*[.)\\]:]\\s*|\\d{1,3}\\t+|[-•*·♪]\\s+)")
    private val TAIL = Regex("\\s*[(\\[]?\\d{1,2}:\\d{2}[)\\]]?\\s*$")

    /** 붙여넣은 글 → 찾을 말. pairs 면 두 줄(제목, 가수)이 한 곡 */
    fun lines(text: String, pairs: Boolean): List<String> {
        val l = text.lines().map { it.replace(LEAD, "").replace(TAIL, "").replace('\t', ' ').replace(Regex("\\s{2,}"), " ").trim() }
            .filter { it.length >= 2 && !it.startsWith("http") && it.any(Char::isLetterOrDigit) }
        return (if (pairs) l.chunked(2) { it.joinToString(" ") } else l).take(300)
    }

    /** 가수와 제목이 따로 줄에 있는 글처럼 보이는지 */
    fun looksPaired(text: String): Boolean = lines(text, false).let { l -> l.size >= 4 && l.size % 2 == 0 && l.count { it.contains(" - ") || it.contains(" – ") } < l.size / 4 && text.lines().none { it.contains('\t') } }

    fun find(line: String): Track? = Ytm.search(line.replace(" - ", " ").replace(" – ", " ").take(100), Ytm.Find.SONG).firstNotNullOfOrNull { x ->
        x.track?.takeIf { t -> val h = plain(line); names(t.artist).any { h.contains(it) } || h.contains(plain(t.title.substringBefore('('))) }
    }
}

/** 긴 영상 속 곡 구간 */
data class Chapter(val ms: Long, val name: String)

object Chapters {
    @Volatile var dir: java.io.File? = null
    private val cache = ConcurrentHashMap<String, List<Chapter>>()
    private val STAMP = Regex("(?<![\\d:])((?:\\d{1,2}:)?\\d{1,2}:\\d{2})(?![\\d:])")

    /** 설명란의 "03:13 곡 이름" 줄들. 세 곡보다 적으면 곡 목록으로 보지 않아요 */
    fun parse(text: String): List<Chapter> {
        val out = text.lines().mapNotNull { l ->
            val m = STAMP.find(l) ?: return@mapNotNull null
            val name = STAMP.replace(l, " ").replace(Regex("^[\\s\\p{Punct}~–—•·♪|]+|[\\s\\-~–—|:]+$"), "").replace(Regex("^\\d{1,3}[.)]\\s*"), "").trim()
            if (name.isBlank()) null else Chapter(Ytm.seconds(m.value) * 1000, name)
        }.distinctBy { it.ms }.sortedBy { it.ms }
        return if (out.size >= 3 && out[0].ms < 120_000L) out else emptyList()
    }

    fun of(url: String): List<Chapter> {
        val id = videoIdOf(url) ?: return emptyList()
        cache[id]?.let { return it }
        val f = dir?.let { java.io.File(it, id) }
        if (f?.exists() == true) return f.readText().lines().mapNotNull { l -> l.substringBefore('\t').toLongOrNull()?.let { Chapter(it, l.substringAfter('\t')) } }.also { cache[id] = it }
        if (DataGuard.savedOnly) return emptyList()
        val about = Ytm.about(id)
        val l = parse(about.first).ifEmpty { about.second }.let { if (it.size >= 3) it else emptyList() }
        cache[id] = l
        runCatching { f?.parentFile?.mkdirs(); f?.writeText(l.joinToString("\n") { "${it.ms}\t${it.name}" }) }
        return l
    }
}

/** 노래를 만든 사람 */
data class Maker(val role: String, val name: String)

object Credits {
    private val ROLES = listOf(
        Regex("^(composer|composed by|music by|작곡|작곡가|曲)\\b.*", RegexOption.IGNORE_CASE) to "작곡",
        Regex("^(lyricist|lyrics by|lyrics|written by|작사|작사가|詞)\\b.*", RegexOption.IGNORE_CASE) to "작사",
        Regex("^(arranger|arranged by|편곡|편곡자)\\b.*", RegexOption.IGNORE_CASE) to "편곡",
        Regex("^(producer|produced by|프로듀서)\\b.*", RegexOption.IGNORE_CASE) to "프로듀서"
    )

    private fun role(s: String): String? = s.trim().let { x -> ROLES.firstOrNull { (r, _) -> r.matches(x) || r.pattern.contains("|" + x.lowercase() + "|") }?.second }

    /** 설명란의 "Composer: 이름", "작사 이름" 줄. 뮤직비디오 제작진(감독 등)은 빼요 */
    fun parse(text: String): List<Maker> {
        val film = Regex("director|photography|camera|vfx|gaffer|editor|감독|촬영", RegexOption.IGNORE_CASE).containsMatchIn(text)
        return text.lines().flatMap { l ->
            val cut = l.indexOf(':').takeIf { it in 1..40 } ?: l.indexOf(" by ", ignoreCase = true).takeIf { it in 1..20 }?.plus(3) ?: return@flatMap emptyList()
            val who = l.substring(cut + 1).split(',', '/', '、').map { it.replace(Regex("\\(.*?\\)"), "").trim() }.filter { it.length in 2..40 }.take(8)
            l.substring(0, cut).split(',', '/', '&', '·').mapNotNull(::role).filterNot { film && it == "프로듀서" }.flatMap { r -> who.map { Maker(r, it) } }
        }.distinct()
    }

    /** 공개 음악 자료(MusicBrainz)의 곡 정보에서 만든 사람 */
    internal fun fromMb(o: JSONObject): List<Maker> {
        val names = mapOf("composer" to "작곡", "lyricist" to "작사", "writer" to "작사·작곡", "arranger" to "편곡", "producer" to "프로듀서")
        fun pull(a: JSONArray?): List<Maker> = (0 until (a?.length() ?: 0)).flatMap { i ->
            val r = a!!.getJSONObject(i)
            listOfNotNull(names[r.optString("type")]?.let { n -> r.optJSONObject("artist")?.optString("name")?.takeIf { it.isNotBlank() }?.let { Maker(n, it) } }) +
                (r.optJSONObject("work")?.let { pull(it.optJSONArray("relations")) } ?: emptyList())
        }
        return pull(o.optJSONArray("relations")).distinct()
    }

    fun of(t: Track): List<Maker> {
        val id = videoIdOf(t.url) ?: return emptyList()
        parse(Ytm.about(id).first).takeIf { it.isNotEmpty() }?.let { return it }
        val name = TitleClean.title(t.title, t.artist).substringBefore('(').trim()
        val who = SongMatch.names(t.artist).firstOrNull() ?: return emptyList()
        fun q(s: String) = URLEncoder.encode(s, "UTF-8")
        val found = Net.get("https://musicbrainz.org/ws/2/recording?fmt=json&limit=1&query=" + q("recording:\"$name\" AND artist:\"$who\"")) ?: return emptyList()
        val rec = JSONObject(found).optJSONArray("recordings")?.optJSONObject(0)?.takeIf { it.optInt("score") >= 90 }?.optString("id") ?: return emptyList()
        Thread.sleep(1100) // 1초에 한 번만 물어보는 게 그쪽 규칙이에요
        return Net.get("https://musicbrainz.org/ws/2/recording/$rec?fmt=json&inc=artist-rels+work-rels+work-level-rels")?.let { fromMb(JSONObject(it)) } ?: emptyList()
    }
}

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
        if (DataGuard.savedOnly || by.size >= 5) return local()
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
