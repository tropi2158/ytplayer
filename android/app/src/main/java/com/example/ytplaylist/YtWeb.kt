package com.example.ytplaylist

import org.json.JSONArray
import org.json.JSONObject

/**
 * 일반 유튜브로 음악 찾기. 유튜브 뮤직이 빈 내용을 줄 때(한국에서 로그인 없이는 막히는 듯해요) 대신 써요.
 * 정식 음원은 '- Topic' 채널이나 "Provided to YouTube by" 설명으로 알아봐요.
 */
object YtWeb {
    private const val VIDEO = "EgIQAQ%3D%3D"
    private const val CHANNEL = "EgIQAg%3D%3D"
    private const val LIST = "EgIQAw%3D%3D"

    /** 한꺼번에 너무 많이 보내면 유튜브가 거절해요 */
    private val gate = java.util.concurrent.Semaphore(8)

    private fun post(path: String, b: JSONObject): JSONObject {
        b.put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20241106.01.00").put("hl", "ko").put("gl", "KR")))
        gate.acquireUninterruptibly()
        try { return JSONObject(Net.post("https://www.youtube.com/youtubei/v1/$path?prettyPrint=false", b.toString(), mapOf("User-Agent" to "Mozilla/5.0", "Origin" to "https://www.youtube.com"))) }
        finally { gate.release() }
    }

    private fun walk(o: Any?, key: String, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> for (k in o.keys()) { val v = o.get(k); if (k == key && v is JSONObject) out += v else walk(v, key, out) }
            is JSONArray -> for (i in 0 until o.length()) walk(o.get(i), key, out)
        }
    }
    private fun objs(o: Any?, key: String): List<JSONObject> = ArrayList<JSONObject>().also { walk(o, key, it) }
    private fun text(o: JSONObject?): String = o?.optString("simpleText")?.ifBlank { null } ?: o?.optJSONArray("runs")?.let { a -> (0 until a.length()).joinToString("") { a.getJSONObject(it).optString("text") } }.orEmpty()

    private fun track(r: JSONObject, owner: String): Track? {
        val id = r.optString("videoId")
        val t = text(r.optJSONObject("title"))
        val sec = Ytm.seconds(text(r.optJSONObject("lengthText")).trim())
        if (id.length != 11 || t.isBlank() || sec == 0L) return null
        val by = text(r.optJSONObject(owner))
        val official = by.endsWith("- Topic") || by.endsWith("- 주제") || r.toString().contains("Provided to YouTube by")
        return Track("https://www.youtube.com/watch?v=$id", t, if (official) by.removeSuffix("- Topic").removeSuffix("- 주제").trim() + " - Topic" else by, "https://i.ytimg.com/vi/$id/hqdefault.jpg", sec)
    }

    private fun search(q: String, params: String) = post("search", JSONObject().put("query", q).put("params", params))

    fun videos(q: String): List<Track> = objs(search(q, VIDEO), "videoRenderer").mapNotNull { track(it, "ownerText") }.distinctBy { it.url }

    /** 정식 음원만 */
    fun songs(q: String): List<Track> {
        var why: Throwable? = null
        val r = par(listOf({ official("$q $PROOF") }, { runCatching { official("$q topic") }.onFailure { why = it }.getOrThrow() }))
        if (r.all { it == null }) throw why ?: java.io.IOException("인터넷 연결을 확인해 주세요")
        return r.filterNotNull().flatten().distinctBy { it.url }
    }

    /** 곡명과 가수를 알 때: 정식 음원 설명글에 둘 다 적힌 것만 */
    fun exact(name: String, artist: String): List<Track> = official("\"$name\" \"$artist\" $PROOF")

    private const val PROOF = "\"Provided to YouTube by\""
    private fun official(q: String) = videos(q).filter { it.artist.endsWith("- Topic") && it.durationSec in 40..1200 }

    /** '이 동영상의 음악' 칸: 유튜브가 소리로 알아낸 곡명과 가수 */
    fun credit(vid: String): Pair<String, String>? = objs(post("next", JSONObject().put("videoId", vid)), "videoAttributeViewModel")
        .map { it.optString("title") to it.optString("subtitle") }.filter { it.first.isNotBlank() && it.second.isNotBlank() }.singleOrNull()

    /** 이 곡에서 이어지는 유튜브 믹스 */
    fun mix(vid: String): List<Track> {
        val j = post("next", JSONObject().put("videoId", vid).put("playlistId", "RD$vid"))
        val l = objs(j, "playlistPanelVideoRenderer").mapNotNull { track(it, "longBylineText") }.filter { !it.url.endsWith(vid) && it.durationSec in 60..600 }.distinctBy { it.url }
        // 음악이 아닌 영상에서 시작하면 잡다한 영상이 섞여 나와서 통째로 버려요
        val seed = Track("", text(objs(j, "videoPrimaryInfoRenderer").firstOrNull()?.optJSONObject("title")), text(objs(j, "videoOwnerRenderer").firstOrNull()?.optJSONObject("title")), null, 0L)
        val music = YtRepo.looksMusic(seed) || j.toString().contains("Provided to YouTube by") || objs(j, "videoAttributeViewModel").any { it.optString("subtitle").isNotBlank() } || l.count(YtRepo::looksMusic) * 4 >= l.size
        return if (music) l else emptyList()
    }

    fun lists(q: String): List<Ytm.Item> = objs(search(q, LIST), "lockupViewModel").mapNotNull { l ->
        val id = l.optString("contentId").takeIf { it.startsWith("PL") || it.startsWith("OLAK") } ?: return@mapNotNull null
        val name = l.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")?.optJSONObject("title")?.optString("content").orEmpty()
        val pic = objs(l, "image").firstNotNullOfOrNull { it.optJSONArray("sources")?.let { a -> if (a.length() > 0) a.getJSONObject(a.length() - 1).optString("url").ifBlank { null } else null } }
        val n = objs(l, "thumbnailBadgeViewModel").firstNotNullOfOrNull { it.optString("text").takeIf { t -> t.any(Char::isDigit) } }?.filter { it.isDigit() }.orEmpty()
        if (name.isBlank()) null else Ytm.Item(Ytm.Kind.LIST, "VL$id", name, if (n.isEmpty()) "" else "${n}곡", pic?.substringBefore('?'))
    }.distinctBy { it.id }

    private fun channels(q: String): List<Ytm.Item> = objs(search(q, CHANNEL), "channelRenderer").mapNotNull { c ->
        val pic = objs(c, "thumbnail").firstNotNullOfOrNull { it.optJSONArray("thumbnails")?.let { a -> if (a.length() > 0) a.getJSONObject(a.length() - 1).optString("url") else null } }?.let { if (it.startsWith("//")) "https:$it" else it }
        val n = text(c.optJSONObject("title"))
        if (n.isBlank()) null else Ytm.Item(Ytm.Kind.ARTIST, c.optString("channelId"), n, "가수", pic)
    }

    /** 가수: 음원만 모인 '주제' 채널을 먼저 */
    fun artists(q: String): List<Ytm.Item> = channels(q).sortedByDescending { it.title.endsWith("- 주제") || it.title.endsWith("- Topic") }.map { it.copy(title = TitleClean.artist(it.title)) }.distinctBy { it.title.lowercase() }

    fun find(q: String, f: Ytm.Find): List<Ytm.Item> {
        fun item(t: Track) = Ytm.Item(Ytm.Kind.SONG, videoIdOf(t.url)!!, t.title, TitleClean.artist(t.artist), t.thumb, t)
        return when (f) {
            Ytm.Find.SONG -> {
                var why: Throwable? = null
                val (a, b) = par(listOf({ songs(q) }, { runCatching { videos(q) }.onFailure { why = it }.getOrThrow() })).also { r -> if (r.all { it == null }) throw why ?: java.io.IOException("인터넷 연결을 확인해 주세요") }.map { it.orEmpty() }
                SongMatch.order(q, a, b.filter { it.durationSec in 60..600 }.filter(YtRepo::looksMusic)).map(::item)
            }
            Ytm.Find.VIDEO -> videos(q).map(::item)
            Ytm.Find.ALBUM -> lists("$q 앨범")
            Ytm.Find.ARTIST -> artists(q)
        }
    }

    fun page(id: String): Ytm.Page {
        if (id.startsWith("VL")) {
            val (name, l) = YtRepo.loadPlaylist("https://www.youtube.com/playlist?list=" + id.removePrefix("VL"))
            return Ytm.Page(id, Ytm.Kind.LIST, name, "", l.firstOrNull()?.thumb, l.filter { it.durationSec != 0L }, emptyList())
        }
        if (!id.startsWith("UC")) throw java.io.IOException("이 화면은 지금 불러올 수 없어요")
        val m = objs(post("browse", JSONObject().put("browseId", id)), "channelMetadataRenderer").firstOrNull() ?: throw java.io.IOException("가수를 찾지 못했어요")
        val name = TitleClean.artist(m.optString("title")).replace(Regex("\\s*[\\[(].*?(official|공식).*?[])]", RegexOption.IGNORE_CASE), "").trim()
        val pic = m.optJSONObject("avatar")?.optJSONArray("thumbnails")?.let { a -> if (a.length() > 0) a.getJSONObject(a.length() - 1).optString("url") else null }
        val songs = songs(name).distinctBy { it.shownTitle.lowercase() }.take(20)
        val mv = videos("$name MV").filter { it.durationSec in 60..600 && !it.artist.endsWith("- Topic") }.take(14).map { Ytm.Item(Ytm.Kind.SONG, videoIdOf(it.url)!!, it.title, it.artist, it.thumb, it) }
        return Ytm.Page(id, Ytm.Kind.ARTIST, name, "", pic, songs, listOfNotNull(
            Ytm.Shelf("뮤직비디오", mv).takeIf { mv.isNotEmpty() }, runCatching { Ytm.Shelf("플레이리스트", lists("$name 노래").take(14)) }.getOrNull()?.takeIf { it.items.isNotEmpty() }
        ))
    }

    /** 한국 인기 뮤직비디오 Top100 (유튜브 공식 목록) */
    fun chart(): List<Track> = page("VLPL4fGSI1pDJn5S09aId3dUGp40ygUqmPGc").tracks

    fun home(): List<Ytm.Shelf> = listOf("요즘 인기 있는 플레이리스트" to "최신 인기 노래 모음 플레이리스트", "분위기 좋은 노래" to "감성 플레이리스트 노래", "팝송 모음" to "팝송 명곡 플레이리스트")
        .mapNotNull { (n, q) -> runCatching { lists(q) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { Ytm.Shelf(n, it.take(14)) } }

    private const val MARK = "web~"
    fun genres(): List<Pair<String, List<Ytm.Genre>>> = listOf(
        "분위기 및 상황" to "잔잔한 신나는 슬픈 설레는 공부할때 운동할때 드라이브 카페 새벽감성 잠잘때 비오는날 파티",
        "장르" to "발라드 K팝 힙합 R&B 인디 록 팝송 J팝 재즈 댄스 일렉트로닉 OST 클래식 트로트 어쿠스틱 메탈"
    ).map { (n, l) -> n to l.split(' ').map { Ytm.Genre(it.replace("때", " 때").replace("비오는", "비 오는 ").replace("새벽감성", "새벽 감성").trim(), MARK + it) } }
    fun isWebGenre(p: String) = p.startsWith(MARK)

    fun genre(p: String, name: String): Ytm.Page {
        val shelves = listOf("인기 플레이리스트" to "$name 노래 플레이리스트", "한국 노래" to "한국 $name 노래 모음", "해외 노래" to "$name 팝송 playlist")
            .mapNotNull { (n, q) -> runCatching { lists(q) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { n to it } }
        if (shelves.isEmpty()) throw java.io.IOException("인터넷 연결을 확인해 주세요")
        val seen = HashSet<String>()
        return Ytm.Page("genre:$p", Ytm.Kind.LIST, name, "", null, emptyList(), shelves.map { (n, l) -> Ytm.Shelf(n, l.filter { seen.add(it.id) }) }.filter { it.items.isNotEmpty() })
    }
}
