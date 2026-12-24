package com.example.ytplaylist

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * 음악만 나오는 YouTube Music 쪽 정보 (홈 추천·차트·가수·앨범·검색·라디오).
 * 공식으로 공개된 통로가 아니라 바뀔 수 있어요. 막히면 IOException 을 던지고, 부르는 쪽이 예전 방식으로 대신해요.
 * 네트워크 작업이라 IO 스레드에서 불러 주세요.
 */
object Ytm {
    enum class Kind { SONG, ALBUM, ARTIST, LIST }

    /** 화면에 놓이는 것 하나. 노래면 track, 나머지는 id 로 화면을 열어요 */
    data class Item(val kind: Kind, val id: String, val title: String, val sub: String, val art: String?, val track: Track? = null) {
        fun json(): JSONObject = JSONObject().put("k", kind.name).put("id", id).put("t", title).put("s", sub).put("i", art ?: "").also { o -> track?.let { o.put("tr", Store.trackToJson(it)) } }

        companion object {
            fun of(o: JSONObject): Item? = runCatching {
                Item(
                    Kind.valueOf(o.getString("k")), o.getString("id"), o.optString("t"), o.optString("s"), o.optString("i").ifBlank { null },
                    o.optJSONObject("tr")?.let { Store.parseTracks(JSONArray().put(it)).firstOrNull() }
                )
            }.getOrNull()

            fun list(s: String?): List<Item> = runCatching { JSONArray(s ?: "[]").let { a -> (0 until a.length()).mapNotNull { of(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
            fun save(l: List<Item>): String = JSONArray().apply { l.forEach { put(it.json()) } }.toString()
        }
    }

    data class Shelf(val title: String, val items: List<Item>)

    data class Page(val id: String, val kind: Kind, val title: String, val sub: String, val art: String?, val tracks: List<Track>, val shelves: List<Shelf>, val artist: String = "", /** 가수의 모든 노래 목록 */ val allId: String? = null)

    // ---------------- 요청 ----------------
    /** 같은 내용을 주는 주소들. 망에 따라 첫 주소가 막히기도 해서, 되는 곳을 찾아 기억해요 */
    private val HOSTS = listOf("music.youtube.com", "www.youtube.com", "youtubei.googleapis.com")
    @Volatile private var host = 0

    private fun post(path: String, body: JSONObject, query: String = ""): JSONObject {
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20241106.01.00").put("hl", "ko").put("gl", "KR")
        body.put("context", JSONObject().put("client", client))
        val start = host
        val why = ArrayList<String>()
        for (k in HOSTS.indices) {
            val i = (start + k) % HOSTS.size
            try {
                val j = JSONObject(Net.post("https://${HOSTS[i]}/youtubei/v1/$path?prettyPrint=false$query", body.toString(), mapOf("Origin" to "https://music.youtube.com", "Referer" to "https://music.youtube.com/", "User-Agent" to "Mozilla/5.0")))
                host = i
                return j
            } catch (e: IOException) { why += "${HOSTS[i].substringBefore('.')}: ${e.message ?: e.javaClass.simpleName}" }
            catch (e: org.json.JSONException) { why += "${HOSTS[i].substringBefore('.')}: 음악 정보가 아닌 응답" }
        }
        throw IOException(why.joinToString("\n"))
    }

    // ---------------- 유튜브 뮤직이 비면 일반 유튜브로 ----------------
    /** 시험용: 유튜브 뮤직이 막힌 것처럼 */
    @Volatile internal var webOnly = false
    private val good = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val bad = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** 한 번도 된 적이 없고 거푸 비었으면 이번에 앱을 켠 동안은 바로 일반 유튜브로 (기다리지 않게) */
    /** 노래 찾기를 일반 유튜브로 하고 있는지 */
    internal val songsBlocked: Boolean get() = webOnly || "songs" !in good
    private fun skip(kind: String) = webOnly || kind !in good && (bad[kind] ?: 0) >= 3
    /** 설정에 보여줄 말 */
    val state: String get() = if (good.isNotEmpty()) "유튜브 뮤직에 연결됐어요" else if (bad.isNotEmpty()) "유튜브 뮤직이 막혀 있어서 일반 유튜브로 받고 있어요" else "아직 확인하지 않았어요"

    private fun <T> orWeb(kind: String, web: () -> T, empty: (T) -> Boolean, ytm: () -> T): T {
        var why: IOException? = null
        var early: java.util.concurrent.Future<Result<T>>? = null
        if (!skip(kind)) try {
            // 아직 되는 곳인지 모르면 일반 유튜브에도 미리 보내 둬요. 막힌 곳에서 차례로 두 번 기다리지 않게
            if (kind !in good) early = ahead(web)
            val r = ytm()
            if (!empty(r)) { good += kind; return r }
            bad.merge(kind, 1, Int::plus)
        } catch (e: IOException) { why = e; bad.merge(kind, 1, Int::plus) }
        return try { early?.get()?.getOrThrow() ?: web() } catch (e: Exception) { throw why ?: (e as? IOException) ?: IOException(e.message, e) }
    }

    private fun walk(o: Any?, key: String, out: MutableList<Any>, max: Int) {
        if (out.size >= max) return
        when (o) {
            is JSONObject -> for (k in o.keys()) { val v = o.get(k); if (k == key) { out += v; if (out.size >= max) return } else walk(v, key, out, max) }
            is JSONArray -> for (i in 0 until o.length()) walk(o.get(i), key, out, max)
        }
    }

    private fun all(o: Any?, key: String, max: Int = Int.MAX_VALUE): List<Any> = ArrayList<Any>().also { walk(o, key, it, max) }
    private fun objs(o: Any?, key: String): List<JSONObject> = all(o, key).filterIsInstance<JSONObject>()
    private fun one(o: Any?, key: String): Any? = all(o, key, 1).firstOrNull()
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun runs(o: JSONObject?): List<JSONObject> = o?.optJSONArray("runs")?.objects().orEmpty()
    private fun text(o: JSONObject?): String = runs(o).joinToString("") { it.optString("text") }

    private val SIZE = Regex("=w\\d+-h\\d+.*$")

    /** 가장 큰 그림. 정사각형 앨범 그림은 544 크기로 통일 */
    private fun art(o: Any?, wide: Boolean = false): String? {
        val a = one(o, "thumbnails") as? JSONArray ?: return null
        val u = a.objects().lastOrNull()?.optString("url")?.ifBlank { null } ?: return null
        return when {
            u.contains("i.ytimg.com") -> u.substringBefore('?')
            wide -> SIZE.replace(u, "=w1600-h900-p-l90-rj")
            else -> SIZE.replace(u, "=w544-h544-l90-rj")
        }
    }

    private fun kindOf(id: String): Kind? = when {
        id.startsWith("MPRE") -> Kind.ALBUM
        id.startsWith("UC") || id.startsWith("MPLA") -> Kind.ARTIST
        id.startsWith("VL") -> Kind.LIST
        else -> null // 팟캐스트 등은 다루지 않아요
    }

    private val TIME = Regex("^\\d{1,2}(:\\d\\d){1,2}$")
    internal fun seconds(s: String): Long = if (!TIME.matches(s)) 0L else s.split(':').fold(0L) { a, p -> a * 60 + p.toLong() }
    private val SKIP = setOf("노래", "동영상", "앨범", "싱글", "EP", "아티스트", "재생목록", "•", "&", "")

    private fun artistOf(l: List<JSONObject>): String {
        val linked = l.filter { (one(it, "browseId") as? String)?.let { b -> kindOf(b) == Kind.ARTIST } == true }.map { it.optString("text") }
        if (linked.isNotEmpty()) return linked.joinToString(", ")
        return l.map { it.optString("text").trim() }.firstOrNull { it !in SKIP && !TIME.matches(it) && it != "•" }?.trim().orEmpty()
    }

    private fun song(vid: String, title: String, artist: String, art: String?, sec: Long, sub: String = artist) = Item(
        Kind.SONG, vid, title, sub, art, Track("https://www.youtube.com/watch?v=$vid", title, artist, art ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg", sec)
    )

    private fun notMusic(o: Any?) = (one(o, "musicVideoType") as? String)?.contains("PODCAST") == true

    /** 가로로 긴 줄 (검색 결과, 앨범·목록의 곡, 차트) */
    private fun line(r: JSONObject, dArt: String? = null, dArtist: String = ""): Item? {
        if (notMusic(r)) return null
        val cols = r.optJSONArray("flexColumns")?.objects().orEmpty().map { it.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text") }
        val title = text(cols.getOrNull(0)).ifBlank { return null }
        val by = runs(cols.getOrNull(1))
        val pic = art(r.optJSONObject("thumbnail")) ?: dArt
        val open = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        if (open.isNotEmpty()) return kindOf(open)?.let { k -> Item(k, open, title, by.joinToString("") { it.optString("text") }, pic) }
        val vid = r.optJSONObject("playlistItemData")?.optString("videoId")?.ifBlank { null } ?: one(r.optJSONObject("overlay"), "videoId") as? String ?: return null
        val times = r.optJSONArray("fixedColumns")?.objects().orEmpty().map { text(it.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")) } + by.map { it.optString("text") }
        return song(vid, title, artistOf(by).ifBlank { dArtist }, pic, times.firstNotNullOfOrNull { t -> seconds(t.trim()).takeIf { it > 0 } } ?: 0L)
    }

    /** 커버 아래 두 줄 글자가 있는 칸 */
    private fun cover(r: JSONObject): Item? {
        val title = text(r.optJSONObject("title")).ifBlank { return null }
        val sub = r.optJSONObject("subtitle")
        val nav = r.optJSONObject("navigationEndpoint")
        val pic = art(r)
        nav?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() }?.let { b -> return kindOf(b)?.let { Item(it, b, title, text(sub), pic) } }
        val vid = nav?.optJSONObject("watchEndpoint")?.optString("videoId")?.ifBlank { null } ?: return null
        return if (notMusic(nav)) null else song(vid, title, artistOf(runs(sub)), pic, 0L, artistOf(runs(sub)))
    }

    private fun shelves(j: Any?): List<Shelf> = objs(j, "musicCarouselShelfRenderer").mapNotNull { s ->
        val title = text(s.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")?.optJSONObject("title"))
        val items = s.optJSONArray("contents")?.objects().orEmpty().mapNotNull { c -> c.optJSONObject("musicTwoRowItemRenderer")?.let(::cover) ?: c.optJSONObject("musicResponsiveListItemRenderer")?.let { line(it) } }.distinctBy { it.kind.name + it.id }
        if (title.isBlank() || items.isEmpty() || title.contains("팟캐스트") || title.contains("에피소드")) null else Shelf(title, items)
    }

    private fun browse(id: String) = post("browse", JSONObject().put("browseId", id))

    // ---------------- 홈 ----------------
    fun home(): List<Shelf> = orWeb("home", { YtWeb.home() }, { it.isEmpty() }) { home0() }
    private fun home0(): List<Shelf> {
        val j = browse("FEmusic_home")
        val more = (objs(j, "nextContinuationData").firstOrNull()?.optString("continuation"))?.takeIf { it.isNotBlank() }?.let { c ->
            runCatching { shelves(post("browse", JSONObject(), "&ctoken=$c&continuation=$c&type=next")) }.getOrNull()
        }.orEmpty()
        return (shelves(j) + more).distinctBy { it.title }
    }

    fun newAlbums(): List<Item> = orWeb("new", { emptyList() }, { it.isEmpty() }) { newAlbums0() }
    private fun newAlbums0(): List<Item> = shelves(browse("FEmusic_new_releases")).firstOrNull { s -> s.items.all { it.kind == Kind.ALBUM } }?.items.orEmpty()

    /** 한국 인기 차트 */
    fun chart(): List<Track> = orWeb("chart", { YtWeb.chart() }, { it.isEmpty() }) { chart0() }
    private fun chart0(): List<Track> {
        val j = post("browse", JSONObject().put("browseId", "FEmusic_charts").put("formData", JSONObject().put("selectedValues", JSONArray().put("KR"))))
        val lists = shelves(j).flatMap { it.items }.filter { it.kind == Kind.LIST && !it.title.contains("라이브") }
        val id = (lists.firstOrNull { it.title.contains("Top") && it.title.contains("100") } ?: lists.firstOrNull())?.id ?: return emptyList()
        return page(id).tracks
    }

    // ---------------- 장르·분위기 ----------------
    data class Genre(val name: String, val params: String)

    /** 묶음 이름(분위기 및 상황, 장르) → 고를 것들 */
    fun genres(): List<Pair<String, List<Genre>>> = orWeb("genres", { YtWeb.genres() }, { it.isEmpty() }) { genres0() }
    private fun genres0(): List<Pair<String, List<Genre>>> = objs(browse("FEmusic_moods_and_genres"), "gridRenderer").map { g ->
        text(g.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")?.optJSONObject("title")) to objs(g, "musicNavigationButtonRenderer").mapNotNull { b ->
            val p = b.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")?.optString("params").orEmpty()
            text(b.optJSONObject("buttonText")).takeIf { it.isNotBlank() && p.isNotBlank() }?.let { Genre(it, p) }
        }
    }.filter { it.second.isNotEmpty() }

    fun genre(params: String, name: String): Page = if (YtWeb.isWebGenre(params)) YtWeb.genre(params, name) else orWeb("genre", { YtWeb.genre(params, name) }, { it.shelves.isEmpty() }) { genre0(params, name) }
    private fun genre0(params: String, name: String): Page {
        val j = post("browse", JSONObject().put("browseId", "FEmusic_moods_and_genres_category").put("params", params))
        val grids = objs(j, "gridRenderer").mapNotNull { g ->
            val l = objs(g, "musicTwoRowItemRenderer").mapNotNull(::cover).distinctBy { it.kind.name + it.id }
            if (l.isEmpty()) null else Shelf(text(g.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")?.optJSONObject("title")).ifBlank { name }, l)
        }
        return Page("genre:$params", Kind.LIST, name, "", null, emptyList(), shelves(j) + grids)
    }

    /** 영상 설명글과 유튜브가 나눠 둔 구간 */
    fun about(vid: String): Pair<String, List<Chapter>> {
        val b = JSONObject().put("videoId", vid).put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20241106.01.00").put("hl", "ko").put("gl", "KR")))
        val j = JSONObject(Net.post("https://www.youtube.com/youtubei/v1/next?prettyPrint=false", b.toString(), mapOf("User-Agent" to "Mozilla/5.0")))
        val desc = objs(j, "attributedDescription").firstOrNull()?.optString("content").orEmpty()
        val marks = objs(j, "macroMarkersListItemRenderer").mapNotNull { m ->
            val n = m.optJSONObject("title")?.optString("simpleText").orEmpty()
            val t = m.optJSONObject("timeDescription")?.optString("simpleText").orEmpty()
            if (n.isBlank() || !TIME.matches(t)) null else Chapter(seconds(t) * 1000, n)
        }.distinctBy { it.ms }.sortedBy { it.ms }
        return desc to marks
    }

    /** 공식 뮤직비디오 (팬이 올린 영상은 빼요). 없으면 null */
    fun video(t: Track): Track? = orWeb("video", {
        YtWeb.videos(TitleClean.title(t.title, t.artist).substringBefore('(') + " " + TitleClean.artist(t.artist) + " MV").take(8)
            .firstOrNull { !it.artist.endsWith("- Topic") && Regex("(?i)m/?v|official|뮤직비디오").containsMatchIn(it.title) && SongMatch.isMvOf(t, it) && it.durationSec in 60..600 }
    }, { it == null }) { video0(t) }
    private fun video0(t: Track): Track? = objs(post("search", JSONObject().put("query", TitleClean.title(t.title, t.artist).substringBefore('(') + " " + TitleClean.artist(t.artist) + " MV").put("params", Find.VIDEO.code + TAIL)), "musicResponsiveListItemRenderer").take(8)
        .firstNotNullOfOrNull { r ->
            val kind = one(r, "musicVideoType") as? String ?: ""
            if (!kind.endsWith("_OMV") && !kind.endsWith("OFFICIAL_SOURCE_MUSIC")) null else line(r)?.track?.takeIf { SongMatch.isMvOf(t, it) && it.durationSec in 60..600 }
        }

    /** 같은 노래의 라이브·커버·리믹스·연주곡 */
    fun versions(vid: String, title: String, artist: String): Page {
        val name = title.substringBefore('(').trim().ifBlank { title }
        val tab = runCatching { objs(post("next", JSONObject().put("videoId", vid)), "tabRenderer").firstNotNullOfOrNull { (one(it, "browseId") as? String)?.takeIf { b -> b.startsWith("MPTR") } } }.getOrNull()
        val other = tab?.let { runCatching { shelves(browse(it)) }.getOrNull() }?.firstOrNull { it.title.contains("공연") }?.items.orEmpty()
        fun kind(s: String): String? = s.lowercase().let { x ->
            when {
                Regex("remix|리믹스").containsMatchIn(x) -> "리믹스"
                Regex("\\binst|instrumental|piano|피아노|cello|violin|guitar|기타 |연주|\\bmr\\b|karaoke|노래방").containsMatchIn(x) -> "연주곡·반주"
                Regex("cover|커버|불러|부르는").containsMatchIn(x) -> "커버"
                Regex("live|라이브|콘서트|concert|무대|직캠|unplugged").containsMatchIn(x) -> "라이브"
                else -> null
            }
        }
        val by = SongMatch.names(artist).firstOrNull().orEmpty()
        val found = listOf("$name $artist 라이브" to Find.VIDEO, "$name 커버" to Find.VIDEO, "$name $artist 리믹스" to Find.SONG, "$name $artist inst" to Find.SONG)
            .flatMap { (q, f) -> runCatching { search(q, f) }.getOrDefault(emptyList()).take(14) }
            .filter { x -> x.track != null && x.id != vid && YtRepo.sameSong(x.title, name) && kind(x.title) != null && (by.isEmpty() || kind(x.title) == "커버" || (x.title + x.sub).lowercase().filter { it.isLetterOrDigit() }.contains(by)) }
        val all = (other.filter { it.track != null && it.id != vid } + found).distinctBy { it.id }
        val group = all.groupBy { kind(it.title) ?: "다른 무대" }
        return Page("ver:$vid", Kind.LIST, name, "", null, emptyList(), listOf("라이브", "커버", "리믹스", "연주곡·반주", "다른 무대").mapNotNull { k -> group[k]?.let { Shelf(k, it.take(16)) } })
    }

    /** 한 곡에서 시작하는 믹스 */
    fun mixPage(vid: String, name: String): Page {
        val l = radio(vid)
        return Page("mix:$vid", Kind.LIST, "$name 믹스", "비슷한 노래까지 이어져요", l.firstOrNull()?.thumb, l, emptyList())
    }

    // ---------------- 찾기 ----------------
    private const val TAIL = "AWoKEAkQBRAKEAMQBA%3D%3D"
    enum class Find(val label: String, val code: String) { SONG("노래", "EgWKAQII"), ARTIST("가수", "EgWKAQIg"), ALBUM("앨범", "EgWKAQIY"), VIDEO("뮤비·커버", "EgWKAQIQ") }

    /** 방금 찾은 것은 잠깐 들고 있어요 (노래·가수 칸을 오가거나 다시 찾을 때 바로) */
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Item>>>()
    fun search(q: String, f: Find): List<Item> {
        val key = "$webOnly|$f|$q"
        recent[key]?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000L }?.let { return it.second }
        return orWeb("search", { YtWeb.find(q, f) }, { it.isEmpty() }) { search0(q, f) }
            .also { if (it.isNotEmpty()) { if (recent.size > 40) recent.clear(); recent[key] = System.currentTimeMillis() to it } }
    }
    private fun search0(q: String, f: Find): List<Item> =
        objs(post("search", JSONObject().put("query", q).put("params", f.code + TAIL)), "musicResponsiveListItemRenderer").mapNotNull { line(it) }.distinctBy { it.id }

    fun suggest(q: String): List<String> =
        objs(post("music/get_search_suggestions", JSONObject().put("input", q)), "searchSuggestionRenderer").map { text(it.optJSONObject("suggestion")) }.filter { it.isNotBlank() }

    fun artistId(name: String): String? {
        val l = search(name, Find.ARTIST)
        return (l.firstOrNull { it.title.equals(name, true) } ?: l.firstOrNull())?.id
    }

    // ---------------- 비슷한 곡 ----------------
    private fun mix(vid: String): List<JSONObject> = if (skip("mix")) emptyList() else mixRaw(vid).also { if (it.isNotEmpty()) good += "mix" }
    private fun mixRaw(vid: String) = objs(post("next", JSONObject().put("videoId", vid).put("playlistId", "RDAMVM$vid").put("isAudioOnly", true)), "playlistPanelVideoRenderer")

    /** 비어 있을 때: 이 영상이 음악이 아니라서인지, 유튜브 뮤직이 막혀서인지 (늘 있는 노래로 확인) */
    @Synchronized private fun mixAlive(): Boolean {
        if (skip("mix")) return false
        if ("mix" in good) return true
        // 연결이 안 된 것은 막힌 것으로 치지 않아요
        val ok = runCatching { mixRaw("gdZLi9oWNZg").isNotEmpty() }.getOrNull() ?: return false
        if (ok) good += "mix" else bad["mix"] = 9
        return ok
    }

    /** 이 곡에서 이어지는 음악 라디오. 음악이 아닌 영상이면 빈 목록 */
    fun radio(vid: String): List<Track> = runCatching { mix(vid) }.getOrDefault(emptyList()).ifEmpty { return if (mixAlive()) emptyList() else YtWeb.mix(vid) }.filterNot(::notMusic).mapNotNull { r ->
        val id = r.optString("videoId")
        val t = text(r.optJSONObject("title"))
        val sec = seconds(text(r.optJSONObject("lengthText")).trim())
        if (id.isBlank() || id == vid || t.isBlank() || (sec != 0L && sec !in 45..900)) null else song(id, t, artistOf(runs(r.optJSONObject("longBylineText"))), art(r), sec).track
    }.distinctBy { it.url }

    /** 유튜브 뮤직이 알고 있는 이 영상의 진짜 곡명·가수. official 이면 공식 영상이라 그대로 믿어도 돼요 */
    class Known(val title: String, val artist: String, val artistIds: Set<String>, val official: Boolean)

    private fun artistIds(l: List<JSONObject>) = l.mapNotNull { one(it, "browseId") as? String }.filter { it.startsWith("UC") }.toSet()

    fun known(vid: String): Known? = (if ("mix" in good || mixAlive()) mix(vid) else emptyList()).firstOrNull { it.optString("videoId") == vid }?.let { r ->
        val by = runs(r.optJSONObject("longBylineText"))
        val kind = one(r, "musicVideoType") as? String ?: ""
        Known(text(r.optJSONObject("title")), artistOf(by), artistIds(by), kind.endsWith("_OMV") || kind.endsWith("OFFICIAL_SOURCE_MUSIC") || kind.endsWith("_ATV"))
    }

    /** 노래만 찾기 (가수 번호까지) */
    fun songs(q: String): List<Pair<Track, Set<String>>> = orWeb("songs", { YtWeb.songs(q).map { it to emptySet<String>() } }, { it.isEmpty() }) { songs0(q) }
    private fun songs0(q: String): List<Pair<Track, Set<String>>> =
        objs(post("search", JSONObject().put("query", q).put("params", Find.SONG.code + TAIL)), "musicResponsiveListItemRenderer").mapNotNull { r ->
            val t = line(r)?.track ?: return@mapNotNull null
            t to artistIds(r.optJSONArray("flexColumns")?.objects().orEmpty().drop(1).flatMap { runs(it.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")) })
        }.distinctBy { it.first.url }

    /** 이 영상이 음악인지 (새 노래 알림에서 예고편·브이로그를 걸러요) */
    fun isMusic(vid: String): Boolean = mix(vid).ifEmpty { return !mixAlive() }.firstOrNull { it.optString("videoId") == vid }?.let { !notMusic(it) } ?: false

    // ---------------- 가수 · 앨범 · 목록 ----------------
    fun page(id: String): Page = orWeb(if (id.startsWith("UC")) "artist" else "page", { YtWeb.page(id) }, { it.title.isBlank() || it.tracks.isEmpty() && it.shelves.isEmpty() }) { page0(id) }
    private fun page0(id: String): Page {
        val j = browse(id)
        val kind = kindOf(id) ?: Kind.LIST
        if (kind == Kind.ARTIST) {
            val h = j.optJSONObject("header")?.let { it.optJSONObject("musicImmersiveHeaderRenderer") ?: it.optJSONObject("musicVisualHeaderRenderer") }
            val name = text(h?.optJSONObject("title"))
            val pic = art(h, wide = true)
            val top = objs(j, "musicShelfRenderer").firstOrNull()?.optJSONArray("contents")?.objects().orEmpty()
                .mapNotNull { c -> c.optJSONObject("musicResponsiveListItemRenderer")?.let { line(it, pic, name) } }.mapNotNull { it.track }
            val fans = text(h?.optJSONObject("monthlyListenerCount")).ifBlank { (one(h, "subscriberCountText") as? JSONObject)?.let { "구독자 " + text(it) }.orEmpty() }
            val every = objs(j, "musicShelfRenderer").firstOrNull()?.optJSONObject("bottomEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.startsWith("VL") }
            return Page(id, kind, name, fans, pic, top, shelves(j), allId = every)
        }
        val h = objs(j, "musicResponsiveHeaderRenderer").firstOrNull() ?: objs(j, "musicDetailHeaderRenderer").firstOrNull()
        val pic = art(h)
        val by = text(h?.optJSONObject("straplineTextOne"))
        val body = objs(j, "musicPlaylistShelfRenderer").firstOrNull() ?: objs(j, "musicShelfRenderer").firstOrNull()
        val tracks = body?.optJSONArray("contents")?.objects().orEmpty().mapNotNull { c -> c.optJSONObject("musicResponsiveListItemRenderer")?.let { line(it, pic, by) } }.mapNotNull { it.track }
        return Page(id, kind, text(h?.optJSONObject("title")), text(h?.optJSONObject("subtitle")), pic, tracks, shelves(j), by)
    }
}
