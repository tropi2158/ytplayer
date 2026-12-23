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
    private val OTHER = listOf("cover", "커버", "live", "라이브", "remix", "리믹스", "inst", "instrumental", "karaoke", "노래방", "mr", "sped up", "slowed", "nightcore", "8d", "piano", "피아노", "reaction", "teaser", "티저", "직캠", "fancam", "연속", "모음", "playlist", "acoustic", "a cappella", "acapella", "japanese", "english", "demo", "originally", "tribute", "voice memo", "female version", "male version", "남자키", "여자키", "orgel", "오르골", "noraebang", "국악", "orchestral", "오케스트라", "melody", "멜로디 버전")
    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun words(s: String) = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase()).map { it.value }.toSet()
    internal fun flags(s: String): Set<String> { val w = words(s); val low = s.lowercase(); return OTHER.filter { if (it.all { c -> c in 'a'..'z' }) it in w else low.contains(it) }.toSet() }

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
    fun isVideo(t: Track) = t.thumb?.contains("ytimg") != false && !t.artist.endsWith("- Topic") && !t.artist.endsWith("- 주제")

    // ----- 음원 찾기 -----
    /** sure = 자신 있음(바로 체크), 아니면 확인이 필요한 후보 */
    class Hit(val track: Track, val sure: Boolean, val score: Double)

    private fun nfkc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
    private val BRACKET = Regex("[\\[【(（〈<].*?[\\]】)）〉>]")
    private val QUOTED = Regex("['‘\"“「『《]([^'’\"”」』》]{1,60})['’\"”」』》]")
    private val NOISE = Regex("(?i)official|music video|lyric video|lyrics?|\\bm/?v\\b|\\baudio\\b|visuali[sz]er|performance|\\bver\\.?\\b|\\bclip\\b|\\b4k\\b|\\bhd\\b|60fps|가사|해석|번역|발음|독음|자막|한글|뮤직비디오|풀버전|\\bfull\\b|\\bop\\b|\\bed\\b|\\bost\\b|오프닝|엔딩|copyright free music|\\bncs\\b|세로라이브|딩고뮤직")
    private val SPLIT = Regex("\\s[-–—_|ㅣ｜/:]+\\s|[ㅣ｜|]|_|\\s-|-\\s|/ | /")

    /** 제목을 뜻 있는 조각으로: 따옴표 안, 괄호 안, 구분선 사이 */
    internal fun pieces(raw: String): List<String> {
        val s = nfkc(raw)
        val out = LinkedHashSet<String>()
        QUOTED.findAll(s).forEach { out += it.groupValues[1] }
        s.split(SPLIT).forEach { p -> out += BRACKET.replace(p, " "); out += p }
        Regex("[(（\\[【]([^)）\\]】]{2,60})[)）\\]】]").findAll(s).forEach { out += it.groupValues[1] }
        return out.map { NOISE.replace(it, " ").replace(Regex("[\\[\\]【】()（）「」『』'‘’\"“”<>]|[\\p{So}\\p{Cs}]"), " ").replace(Regex("\\s{2,}"), " ").trim(' ', '-', '_', '.', ',', '!') }
            .filter { it.any(Char::isLetterOrDigit) }.distinct()
    }

    /** 노래 제목의 여러 표기: "밤편지 (Through the Night)" → 둘 다 */
    private fun variants(title: String): List<String> {
        val s = nfkc(title)
        val inside = Regex("[(（\\[]([^)）\\]]{2,60})[)）\\]]").findAll(s).map { it.groupValues[1] }.filterNot { Regex("(?i)^(feat|ft|prod|with)\\b|ver\\.?$|version|remix|live|inst|remaster").containsMatchIn(it.trim()) }
        return (sequenceOf(BRACKET.replace(s, " ")) + inside).map(::plain).filter { it.isNotEmpty() }.toList().ifEmpty { listOf(plain(s)) }
    }

    /** 검색 결과 위쪽에 몰려 나온 가수. 한글로 '아이묭'을 찾으면 あいみょん 곡이 몰려 나오는 것처럼, 다른 글자로 적힌 같은 가수를 알 수 있어요 */
    internal fun lead(found: List<Track>): String? = found.take(5).map { plain(TitleClean.artist(it.artist)) }.filter { it.isNotEmpty() && it != "release" && it != "variousartists" }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key

    /** 글자가 안 맞아도(원곡은 영어·일본어, 영상은 한글 제목) 검색이 그 가수를 가리키고 길이가 같으면 후보. 알아서 체크하지는 않아요 */
    internal fun cross(t: Track, song: Track, leads: Set<String>, rank: Int): Hit? {
        if (plain(TitleClean.artist(song.artist)) !in leads || t.durationSec <= 0 || abs(t.durationSec - song.durationSec) > 3) return null
        if (flags(nfkc(song.title)) != flags(nfkc(t.title))) return null
        return Hit(song, false, 5.0 - 0.1 * rank - 0.1 * abs(t.durationSec - song.durationSec))
    }

    /** 찾기 화면의 순서: 음원 먼저(가수가 몰리지 않으면 영상과 번갈아), 말하지 않은 커버·반주는 뒤로 */
    internal fun order(q: String, songs: List<Track>, videos: List<Track>): List<Track> {
        val main = if (lead(songs) != null) songs + videos else (0 until maxOf(songs.size, videos.size)).flatMap { listOfNotNull(videos.getOrNull(it), songs.getOrNull(it)) }
        val asked = flags(q)
        return main.distinctBy { it.url }.sortedBy { if (asked.containsAll(flags(it.title + " " + it.artist))) 0 else 1 }
    }

    internal fun rate(t: Track, known: Ytm.Known?, song: Track, ids: Set<String>, rank: Int, alias: String? = null): Hit? {
        val all = plain(nfkc(t.title + " " + t.artist))
        val mine = pieces(t.title).map(::plain).toSet()
        val real = known?.takeIf { it.official }
        val title = variants(song.title).maxOf { v ->
            when {
                real != null && variants(real.title).any { it == v } -> 1.0
                v in mine -> 1.0
                v.length >= (if (v.all { it in 'a'..'z' || it in '0'..'9' }) 4 else 2) && (all.contains(v) || real != null && plain(real.title).contains(v)) -> 0.6 + minOf(0.3, v.length.toDouble() / all.length)
                else -> 0.0
            }
        }
        if (title == 0.0) return null
        val who = alias == plain(TitleClean.artist(song.artist)) || (real != null && ids.any { it in real.artistIds }) || names(nfkc(song.artist)).any { all.contains(it) } ||
            (real != null && names(nfkc(real.artist)).let { r -> names(nfkc(song.artist)).any { it in r } })
        val gap = if (t.durationSec <= 0 || song.durationSec <= 0) -1L else abs(t.durationSec - song.durationSec)
        val time = when { gap < 0 -> 0.4; gap <= 3 -> 1.0; gap <= 10 -> 0.8; gap <= 30 -> 0.5; gap <= 90 -> 0.3; else -> 0.0 }
        val alike = flags(nfkc(song.title)) == flags(nfkc(t.title))
        // 영상을 그대로 다시 올린 것, 다른 사람이 부른 것((By 원곡 가수))은 음원으로 치지 않아요
        val fake = Regex("(?i)official\\s*(mv|m/v|video|music video)|\\(by |performed by").containsMatchIn(song.title)
        if (fake && Regex("(?i)official").containsMatchIn(song.title)) return null
        val byId = real != null && ids.any { it in real.artistIds }
        val sure = alike && !fake && ((who && title >= 0.6 && (time > 0 || byId)) || (title == 1.0 && gap in 0..3 && rank < 3))
        // 가수도 길이도 안 맞으면 제목만 같은 다른 노래예요
        if (!sure && !who && gap !in 0..10) return null
        return Hit(song, sure, 3 * title + (if (who) 3 else 0) + 2 * time - (if (alike) 0 else 3) - 0.1 * rank)
    }

    /** 같은 노래의 음원 후보. 가장 그럴듯한 것부터 다섯 개까지 */
    fun songsOf(t: Track): List<Hit> {
        val vid = videoIdOf(t.url)
        fun songs(q: String) = runCatching { Ytm.songs(q) }.getOrDefault(emptyList())
        val plainQ = queries(t, null).firstOrNull() ?: return emptyList()
        // 유튜브가 소리로 알아낸 곡명·가수와, 제목 그대로 찾기를 한꺼번에
        var known: Ytm.Known? = null; var first = emptyList<Pair<Track, Set<String>>>()
        par(listOf<() -> Unit>(
            { known = vid?.let { runCatching { Ytm.known(it) }.getOrNull() }?.takeIf { it.official }
                ?: vid?.let { runCatching { YtWeb.credit(it) }.getOrNull() }?.let { (n, a) -> Ytm.Known(n, a, emptySet(), true) } },
            { first = songs(plainQ) }
        ))
        val qs = queries(t, known)
        val credit = if (known != null) qs.first().let { if (it == plainQ) first else songs(it) } else emptyList()
        val alias = lead(credit.map { it.first })
        val found = arrayListOf(credit, first)
        fun judge(): List<Hit> {
            val leads = found.mapNotNull { l -> lead(l.map { it.first }) }.toSet()
            val best = LinkedHashMap<String, Hit>()
            for (l in found) l.take(10).forEachIndexed { i, (s, ids) ->
                if (videoIdOf(s.url) == vid) return@forEachIndexed
                (rate(t, known, s, ids, i, alias) ?: cross(t, s, leads, i))?.let { h -> val old = best[s.url]; if (old == null || (!old.sure && h.sure) || (old.sure == h.sure && old.score < h.score)) best[s.url] = h }
            }
            return best.values.sortedWith(compareByDescending<Hit> { it.sure }.thenByDescending { it.score }).take(5)
        }
        // 가수까지 맞은 게(6점부터) 있으면 바로. 제목과 길이만 같으면 같은 제목의 다른 노래일 수 있어 더 찾아요
        judge().let { r -> if (r.firstOrNull()?.let { it.sure && it.score >= 6 } == true) return r }
        // 자신 있는 게 없으면 다른 말들과 '곡명+가수'를 한꺼번에 더 찾아요
        val more = qs.filter { it != plainQ && (known == null || it != qs.first()) }.take(2).map { q -> { songs(q) } } +
            pairs(t, known).take(4).map { (n, a) -> { runCatching { YtWeb.exact(n, a) }.getOrDefault(emptyList()).map { it to emptySet<String>() } } }
        found += par(more).filterNotNull()
        return judge()
    }

    /** 제목에서 짐작한 (곡명, 가수) 짝들. 그럴듯한 것부터 */
    internal fun pairs(t: Track, known: Ytm.Known?): List<Pair<String, String>> {
        val s = nfkc(t.title)
        fun tidy(x: String) = NOISE.replace(x, " ").replace(Regex("[\\[\\]【】()（）「」『』‘’“”\"<>《》|]|[\\p{So}\\p{Cs}]"), " ").replace(Regex("\\s{2,}"), " ").trim(' ', '-', '_', '.', ',', '\'', ':', '/')
        /** "IVE 아이브", "IU(아이유)" → 한글 이름과 영어 이름 따로 */
        fun people(x: String): List<String> = tidy(x).let { p -> (Regex("[\\p{IsHangul}][\\p{IsHangul}0-9 ]*").findAll(p).map { it.value.trim() } + Regex("[A-Za-z0-9&*.'][A-Za-z0-9&*.' -]*").findAll(p).map { it.value.trim() } + sequenceOf(p)).filter { it.length in 2..40 }.distinct().sortedByDescending { it.length < p.length }.toList() }
        fun songs(x: String): List<String> = (listOf(tidy(x.replace(Regex("(?i)[(\\[]\\s*(feat|ft|prod|with).*?[)\\]]|(?i)\\s(feat|ft)\\..*$"), " ").let { BRACKET.replace(it, " ") })) + Regex("[(\\[]([^)\\]]{2,50})[)\\]]").findAll(x).map { tidy(it.groupValues[1]) }).filter { it.isNotBlank() && it.length <= 60 }
        val out = LinkedHashSet<Pair<String, String>>()
        known?.let { k -> people(k.artist).take(2).forEach { a -> songs(k.title).take(2).forEach { out += it to a } } }
        QUOTED.find(s)?.let { m ->
            val before = s.substring(0, m.range.first).ifBlank { t.artist }
            people(before.replace(Regex("^\\s*[\\[【][^\\]】]*[\\]】]"), " ")).take(3).forEach { a -> songs(m.groupValues[1]).take(2).forEach { out += it to a } }
        }
        val body = s.replace(Regex("^\\s*[\\[【(](?i:m/?v|가사|lyrics?|한글자막|official.*?|4k.*?)[\\]】)]\\s*"), "")
        Regex("\\s[-–—_/]\\s|_|\\s?[-–—]\\s|\\s[-–—]").split(body.split('|', 'ㅣ', '｜')[0], 2).takeIf { it.size == 2 }?.let { (l, r) ->
            songs(r).take(2).forEach { n -> people(l).take(2).forEach { out += n to it } }
            songs(l).take(1).forEach { n -> people(r).take(2).forEach { out += n to it } }
        }
        Regex("^\\s*【([^】]+)】(.+)$").find(s)?.let { m -> songs(m.groupValues[2]).take(2).forEach { out += it to tidy(m.groupValues[1]) } }
        if (out.isEmpty()) songs(body).take(2).forEach { out += it to TitleClean.artist(t.artist) }
        return out.filter { it.first.isNotBlank() && it.second.isNotBlank() }.take(7)
    }

    internal fun queries(t: Track, known: Ytm.Known?): List<String> {
        val s = nfkc(t.title)
        val whole = NOISE.replace(BRACKET.replace(s, " "), " ").replace(Regex("[^\\p{L}\\p{N}&'*]+"), " ").trim()
        val full = NOISE.replace(s, " ").replace(Regex("[^\\p{L}\\p{N}&'*]+"), " ").trim()
        val quoted = QUOTED.find(s)?.groupValues?.get(1)
        val before = quoted?.let { s.substringBefore(it).let { b -> NOISE.replace(b, " ").replace(Regex("[^\\p{L}\\p{N}&]+"), " ").trim() } }
        return listOfNotNull(
            known?.takeIf { it.official }?.let { BRACKET.replace(nfkc(it.title), " ").trim().ifBlank { it.title } + " " + it.artist },
            quoted?.takeIf { !before.isNullOrBlank() }?.let { "$before $it" },
            whole, full, "$whole ${TitleClean.artist(t.artist)}"
        ).map { it.replace(Regex("\\s{2,}"), " ").trim().take(90) }.filter { it.length >= 2 }.distinct().take(5)
    }

    fun official(t: Track): Track? = songsOf(t).firstOrNull { it.sure }?.track

    fun substitute(t: Track): Track? = official(t)
        ?: Ytm.search(queries(t, null).first(), Ytm.Find.VIDEO).mapNotNull { it.track }.take(10).firstOrNull { it.url != t.url && same(t, it, loose = true) }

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

    fun find(line: String): Track? {
        val l = Ytm.search(line.replace(" - ", " ").replace(" – ", " ").take(100), Ytm.Find.SONG).mapNotNull { it.track }
        val h = plain(line)
        // 글자가 하나도 안 맞으면(한글로 적힌 외국 곡) 검색이 가리키는 가수의 첫 곡
        return l.firstOrNull { t -> names(t.artist).any { h.contains(it) } || h.contains(plain(t.title.substringBefore('('))) }
            ?: lead(l)?.let { a -> l.firstOrNull { plain(TitleClean.artist(it.artist)) == a && flags(it.title) == flags(line) } }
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
        if (DataGuard.savedOnly && (DataGuard.noNet || !DataGuard.allowed(url))) return emptyList()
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
