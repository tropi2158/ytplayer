package com.example.ytplaylist

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException

data class Track(
    val url: String,
    val title: String,
    val artist: String,
    val thumb: String?,
    val durationSec: Long
) {
    /** pid = 이 곡이 속한 플레이리스트 id. mediaId에 "pid|url" 형태로 담아요 */
    fun toMediaItem(pid: String): MediaItem = MediaItem.Builder()
        .setMediaId(mediaIdOf(pid, url))
        .setUri(url) // 실제 재생 시 Resolver가 오디오 스트림 URL로 교체
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setArtworkUri(thumb?.let { android.net.Uri.parse(it) })
                .build()
        )
        .build()
}

data class Playlist(
    val id: String,
    val name: String,
    val url: String, // 비어 있으면 앱 안에서 만든 플레이리스트
    val tracks: List<Track>,
    val tag: String = "",
    /** 유튜브에서 가져온 목록에 내가 직접 넣은 곡 (새로고침해도 유지) */
    val added: List<Track> = emptyList(),
    /** 유튜브에서 가져온 목록에서 내가 뺀 곡 (새로고침해도 다시 안 나타남) */
    val hidden: Set<String> = emptySet(),
    /** 직접 꾸민 커버: "" 자동, "emoji:🎧:#RRGGBB", "img:/파일/경로" */
    val cover: String = ""
)

/** 검색 결과로 재생할 때 쓰는 가상 플레이리스트 id */
const val SEARCH_PID = "__search__"

/** 비슷한 곡 라디오로 이어 붙인 곡의 가상 플레이리스트 id */
const val RADIO_PID = "__radio__"
const val AUTO_TOP = "__auto_top__"
const val AUTO_NEW = "__auto_new__"
const val AUTO_RECENT = "__auto_recent__"
const val AUTO_OLD = "__auto_old__"
fun isAutoId(id: String) = id.startsWith("__auto_")

/** 곡 정보 */
data class TrackInfo(
    val uploader: String,
    val views: Long,
    val likes: Long,
    val uploaded: String,
    val category: String,
    val description: String
)

fun mediaIdOf(pid: String, url: String): String = "$pid|$url"
fun pidOf(mediaId: String): String = if ('|' in mediaId) mediaId.substringBefore('|') else ""
fun urlOf(mediaId: String): String = mediaId.substringAfter('|')

/** 텍스트에서 링크 찾기 (플레이리스트 링크 우선) */
fun extractUrl(text: String): String? {
    val all = Regex("https?://\\S+").findAll(text).map { it.value.trimEnd('.', ',', ')') }.toList()
    return all.firstOrNull { it.contains("list=") } ?: all.firstOrNull()
}

fun listIdOf(url: String): String? =
    Regex("[?&]list=([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1)

object YtRepo {
    private const val MAX_TRACKS = 500

    /** 플레이리스트 URL -> (제목, 트랙 목록). 네트워크 작업이므로 IO 스레드에서 호출. */
    /** 목록의 첫 쪽(100곡쯤)만 빠르게 */
    fun firstPage(url: String): List<Track> = PlaylistInfo.getInfo(ServiceList.YouTube, url).relatedItems.filter { it.url.isNotBlank() }
        .map { Track(it.url, it.name, it.uploaderName ?: "", it.thumbnails.lastOrNull()?.url, it.duration) }

    fun loadPlaylist(url: String): Pair<String, List<Track>> {
        val service = ServiceList.YouTube
        val info = PlaylistInfo.getInfo(service, url)
        val items = info.relatedItems.toMutableList()
        var page = info.nextPage
        while (page != null && items.size < MAX_TRACKS) {
            val more = PlaylistInfo.getMoreItems(service, url, page)
            items += more.items
            page = more.nextPage
        }
        val tracks = items
            .filter { it.url.isNotBlank() }
            .map {
                Track(
                    url = it.url,
                    title = it.name,
                    artist = it.uploaderName ?: "",
                    thumb = it.thumbnails.lastOrNull()?.url,
                    durationSec = it.duration
                )
            }
        return info.name to tracks
    }

    /** 영상 하나의 곡 정보 (링크로 열기, 공유받은 목록 채우기) */
    fun trackOf(videoUrl: String): Track {
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        return Track(
            url = info.url,
            title = info.name,
            artist = info.uploaderName ?: "",
            thumb = info.thumbnails.lastOrNull()?.url,
            durationSec = info.duration
        )
    }

    /**
     * 이 곡과 비슷한 곡. 음악만 나오는 라디오에서 가져와요.
     * 음악이 아닌 영상에서 시작했으면 제목으로 노래를 찾아 이어가고, 못 찾으면 빈 목록 (일반 영상으로 채우지 않아요).
     */
    fun related(videoUrl: String): List<Track> {
        val id = videoIdOf(videoUrl) ?: return emptyList()
        try {
            Ytm.radio(id).takeIf { it.isNotEmpty() }?.let { return it }
            val t = runCatching { trackOf(videoUrl) }.getOrNull() ?: return emptyList()
            val name = TitleClean.title(t.title, t.artist)
            val hit = Ytm.search("$name ${TitleClean.artist(t.artist)}", Ytm.Find.SONG).firstNotNullOfOrNull { it.track }?.takeIf { sameSong(t.title, it.title) } ?: return emptyList()
            return listOf(hit) + Ytm.radio(videoIdOf(hit.url) ?: return listOf(hit))
        } catch (e: IOException) {
            // 음악 쪽 통로가 막혔을 때만: 예전 추천에서 음악처럼 보이는 것만 골라요
            return relatedVideos(videoUrl).filter(::looksMusic)
        }
    }

    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    internal fun sameSong(video: String, song: String): Boolean { val v = plain(video); val g = plain(song.substringBefore('(')); return g.length >= 2 && v.contains(g) }

    private val MUSIC = Regex("""m/?v\b|official|audio|lyric|가사|뮤직비디오|feat\.|ft\.|live clip|performance""", RegexOption.IGNORE_CASE)
    internal fun looksMusic(t: Track) = t.artist.endsWith("- Topic") || t.artist.endsWith("VEVO", true) || MUSIC.containsMatchIn(t.title)

    private fun relatedVideos(videoUrl: String): List<Track> {
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        return info.relatedItems.filterIsInstance<StreamInfoItem>()
            .filter { it.url.isNotBlank() && it.duration in 60..900 }
            .map {
                Track(
                    url = it.url,
                    title = it.name,
                    artist = it.uploaderName ?: "",
                    thumb = it.thumbnails.lastOrNull()?.url,
                    durationSec = it.duration
                )
            }
    }

    fun info(videoUrl: String): TrackInfo {
        val i = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        return TrackInfo(
            uploader = i.uploaderName ?: "",
            views = i.viewCount,
            likes = i.likeCount,
            uploaded = i.textualUploadDate ?: "",
            category = i.category ?: "",
            description = i.description?.content?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")?.trim()?.take(700) ?: ""
        )
    }

    /** 유튜브에서 영상 검색 */
    fun search(query: String): List<Track> {
        val svc = ServiceList.YouTube
        val handler = svc.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val info = SearchInfo.getInfo(svc, handler)
        return info.relatedItems.filterIsInstance<StreamInfoItem>()
            .filter { it.url.isNotBlank() }
            .map {
                Track(
                    url = it.url,
                    title = it.name,
                    artist = it.uploaderName ?: "",
                    thumb = it.thumbnails.lastOrNull()?.url,
                    durationSec = it.duration
                )
            }
    }

    /** 가수(채널) 이름 → 채널 id. 이름이 똑같은 채널만 */
    fun channelIdOf(name: String): String? {
        val svc = ServiceList.YouTube
        val info = SearchInfo.getInfo(svc, svc.searchQHFactory.fromQuery(name, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), ""))
        return info.relatedItems.filterIsInstance<StreamInfoItem>().firstOrNull { it.uploaderName == name }
            ?.uploaderUrl?.let { Regex("/channel/(UC[\\w-]+)").find(it)?.groupValues?.get(1) }
    }

    /** 뮤직비디오용 영상 주소 (소리 없음, 720p 이하) */
    fun resolveVideoUrl(videoUrl: String): String? {
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        fun h(r: String?) = r?.substringBefore('p')?.toIntOrNull() ?: 0
        return (info.videoOnlyStreams + info.videoStreams)
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && h(it.getResolution()) in 1..720 }
            .sortedWith(compareBy({ it.format != MediaFormat.MPEG_4 }, { -h(it.getResolution()) })).firstOrNull()?.content
    }

    /** 훑어듣기용: 소리와 (있으면) 720p 이하 영상을 한 번에 */
    fun resolveClip(videoUrl: String): Pair<String, String?> {
        val i = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        fun h(r: String?) = r?.substringBefore('p')?.toIntOrNull() ?: 0
        val a = i.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
        val au = (a.filter { it.format == MediaFormat.M4A }.ifEmpty { a }).maxByOrNull { it.averageBitrate } ?: throw IOException("소리를 찾지 못했어요")
        val v = i.videoOnlyStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && h(it.getResolution()) in 240..720 }
            .sortedWith(compareBy({ it.format != MediaFormat.MPEG_4 }, { -h(it.getResolution()) })).firstOrNull()
        return au.content to v?.content
    }

    /** 영상 URL -> 재생 가능한 오디오 스트림 URL (몇 시간 뒤 만료됨). */
    fun resolveAudioUrl(videoUrl: String, low: Boolean = false): String {
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        val candidates = info.audioStreams.filter {
            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl
        }
        val m4a = candidates.filter { it.format == MediaFormat.M4A }
        val best = if (low) {
            m4a.minByOrNull { it.averageBitrate } ?: candidates.minByOrNull { it.averageBitrate }
        } else {
            m4a.maxByOrNull { it.averageBitrate } ?: candidates.maxByOrNull { it.averageBitrate }
        }
            ?: throw IOException("사용 가능한 오디오 스트림이 없습니다")
        return best.content
    }
}


/** 링크의 시작 시각 (t=90, t=1m30s, t=90s) → 밀리초 */
fun startTimeOf(url: String): Long {
    val t = Regex("""[?&#]t=([0-9hms]+)""").find(url)?.groupValues?.get(1) ?: return 0L
    if (t.all { it.isDigit() }) return t.toLong() * 1000
    var sec = 0L
    Regex("""(\d+)([hms])""").findAll(t).forEach { m ->
        val n = m.groupValues[1].toLong()
        sec += when (m.groupValues[2]) { "h" -> n * 3600; "m" -> n * 60; else -> n }
    }
    return sec * 1000
}
