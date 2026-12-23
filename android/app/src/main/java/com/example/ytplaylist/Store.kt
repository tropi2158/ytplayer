package com.example.ytplaylist

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** '좋아요' 플레이리스트의 고정 id */
const val FAV_ID = "__fav__"

/** 최근 들은 곡 (어느 플레이리스트에서 들었는지 함께 저장) */
data class RecentItem(val pid: String, val track: Track)

/** 유튜브에서 새로 받은 목록에 내가 넣고 뺀 곡을 얹어요. gone(유튜브에서 지워진 곡)은 자리에 남겨요 */
internal fun mergeRemote(p: Playlist, list: List<Track>, gone: List<Track> = emptyList()): Playlist {
    val urls = list.map { it.url }.toSet()
    val added = (p.added.filter { it.url !in urls } + gone).distinctBy { it.url }
    val base = list.filter { it.url !in p.hidden }
    val out = ArrayList(base)
    // 내가 넣은 곡은 원래 앞에 있던 곡 바로 뒤에 (바꾼 곡이 목록 끝으로 밀리지 않게)
    for (a in added.sortedBy { x -> p.tracks.indexOfFirst { it.url == x.url }.let { if (it < 0) Int.MAX_VALUE else it } }) {
        val at = p.tracks.indexOfFirst { it.url == a.url }
        val prev = if (at <= 0) null else p.tracks.subList(0, at).asReversed().firstOrNull { t -> out.any { it.url == t.url } }
        when { at < 0 -> out.add(a); prev == null -> out.add(0, a); else -> out.add(out.indexOfFirst { it.url == prev.url } + 1, a) }
    }
    return p.copy(tracks = out, added = added)
}

/** 플레이리스트 저장/불러오기/백업 (화면과 재생 서비스가 같이 씀) */
object Store {
    fun newId(): String = UUID.randomUUID().toString().take(8)

    fun trackToJson(t: Track): JSONObject =
        JSONObject().put("u", t.url).put("t", t.title).put("a", t.artist)
            .put("i", t.thumb ?: "").put("d", t.durationSec)

    fun parseTracks(arr: JSONArray): List<Track> = (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val u = o.optString("u")
        if (u.isBlank()) null
        else Track(u, o.optString("t"), o.optString("a"), o.optString("i").ifBlank { null }, o.optLong("d"))
    }

    fun toJson(list: List<Playlist>): JSONArray {
        val arr = JSONArray()
        list.forEach { p ->
            val ta = JSONArray()
            p.tracks.forEach { ta.put(trackToJson(it)) }
            val aa = JSONArray()
            p.added.forEach { aa.put(trackToJson(it)) }
            val ha = JSONArray()
            p.hidden.forEach { ha.put(it) }
            arr.put(
                JSONObject().put("id", p.id).put("name", p.name).put("url", p.url).put("tracks", ta).put("tag", p.tag)
                    .put("added", aa).put("hidden", ha).put("cover", p.cover)
            )
        }
        return arr
    }

    fun parsePlaylists(arr: JSONArray): List<Playlist> = (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        Playlist(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name").ifBlank { "플레이리스트" },
            url = o.optString("url"),
            tracks = parseTracks(o.optJSONArray("tracks") ?: JSONArray()),
            tag = o.optString("tag"),
            added = parseTracks(o.optJSONArray("added") ?: JSONArray()),
            hidden = (o.optJSONArray("hidden") ?: JSONArray()).let { h -> (0 until h.length()).map { h.optString(it) }.filter { it.isNotBlank() }.toSet() },
            cover = o.optString("cover")
        )
    }

    fun load(prefs: SharedPreferences): List<Playlist> {
        val raw = prefs.getString("playlists_v2", null)
        if (raw != null) {
            return runCatching { parsePlaylists(JSONArray(raw)) }.getOrDefault(emptyList())
        }
        // 이전 버전(플레이리스트 1개)에서 옮겨오기
        val oldUrl = prefs.getString("url", "") ?: ""
        if (oldUrl.isBlank()) return emptyList()
        val oldTracks = runCatching { parseTracks(JSONArray(prefs.getString("tracks", "[]"))) }
            .getOrDefault(emptyList())
        val oldName = (prefs.getString("title", "") ?: "").ifBlank { "내 플레이리스트" }
        return listOf(Playlist(newId(), oldName, oldUrl, oldTracks))
    }

    fun save(prefs: SharedPreferences, list: List<Playlist>) {
        prefs.edit().putString("playlists_v2", toJson(list).toString()).apply()
    }

    fun loadRecent(prefs: SharedPreferences): List<RecentItem> = runCatching {
        val arr = JSONArray(prefs.getString("recent", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = parseTracks(JSONArray().put(o.optJSONObject("t") ?: return@mapNotNull null)).firstOrNull()
                ?: return@mapNotNull null
            RecentItem(o.optString("p"), t)
        }
    }.getOrDefault(emptyList())

    fun saveRecent(prefs: SharedPreferences, list: List<RecentItem>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("p", it.pid).put("t", trackToJson(it.track))) }
        prefs.edit().putString("recent", arr.toString()).apply()
    }

    fun exportJson(list: List<Playlist>, settings: JSONObject? = null): String =
        JSONObject().put("app", "ytplaylist").put("version", 2).put("playlists", toJson(list)).apply { if (settings != null) put("settings", settings) }.toString(2)

    /** 백업에 든 설정. 예전 백업에는 없어요 */
    fun parseSettings(text: String): Map<String, Any> {
        val t = text.trim(); if (t.startsWith("[")) return emptyMap()
        return JSONObject(t).optJSONObject("settings")?.let(SettingsBackup::read).orEmpty()
    }

    fun parseExport(text: String): List<Playlist> {
        val t = text.trim()
        return if (t.startsWith("[")) parsePlaylists(JSONArray(t))
        else parsePlaylists(JSONObject(t).getJSONArray("playlists"))
    }
}
