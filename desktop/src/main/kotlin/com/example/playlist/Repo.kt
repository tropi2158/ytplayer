package com.example.playlist

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException

data class Track(
    val url: String,
    val title: String,
    val artist: String,
    val thumb: String?,
    val durationSec: Long
)

data class Playlist(
    val id: String,
    val name: String,
    val url: String, // 비어 있으면 앱 안에서 만든 플레이리스트
    val tracks: List<Track>,
    val tag: String = "",
    /** 유튜브에서 가져온 목록에 내가 직접 넣은 곡 (새로고침해도 유지) */
    val added: List<Track> = emptyList(),
    /** 유튜브에서 가져온 목록에서 내가 뺀 곡 */
    val hidden: Set<String> = emptySet()
)

const val SEARCH_PID = "__search__"
const val RADIO_PID = "__radio__"

/** 텍스트에서 링크 찾기 (플레이리스트 링크 우선) */
fun extractUrl(text: String): String? {
    val all = Regex("https?://\\S+").findAll(text).map { it.value.trimEnd('.', ',', ')') }.toList()
    return all.firstOrNull { it.contains("list=") } ?: all.firstOrNull()
}

fun listIdOf(url: String): String? =
    Regex("[?&]list=([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1)

object YtRepo {
    private const val MAX_TRACKS = 500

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

    /** 영상 하나의 곡 정보 (이어 듣기 링크 열기) */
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

    /** 이 곡과 비슷한 곡 (유튜브 추천) */
    fun related(videoUrl: String): List<Track> {
        // 음악 라디오에서 먼저. 비었거나 막히면 예전 추천
        videoIdOf(videoUrl)?.let { id -> runCatching { com.example.ytplaylist.Ytm.radio(id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it } }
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

    /** 영상 URL -> m4a 오디오 주소 (PC 재생기는 m4a만 재생 가능) */
    fun resolveAudioUrl(videoUrl: String, low: Boolean = false): String = resolveAudioUrls(videoUrl, low).first()

    /** 받을 수 있는 m4a 주소 후보 전부 (원하는 음질 순서). 하나가 막히면 다음 것을 써요 */
    fun resolveAudioUrls(videoUrl: String, low: Boolean = false): List<String> {
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        val m4a = info.audioStreams.filter {
            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.format == MediaFormat.M4A
        }
        if (m4a.isEmpty()) throw NoM4aException()
        return (if (low) m4a.sortedBy { it.averageBitrate } else m4a.sortedByDescending { it.averageBitrate })
            .map { it.content }.distinct()
    }
}

/** PC 재생기는 m4a만 재생할 수 있어요 */
class NoM4aException : IOException("이 곡은 PC에서 재생할 수 있는 형식(m4a)이 없어요")

/** 오디오 받기를 유튜브가 거부했을 때 (403 등) */
class StreamHttpException(val code: Int) : IOException("오디오 받기 실패 ($code)")

/** 재생 실패 이유를 짧은 문장으로 */
fun playErrorReason(e: Throwable): String = when (e) {
    is NoM4aException -> e.message ?: ""
    is StreamHttpException -> when (e.code) {
        403 -> "유튜브가 오디오 받기를 거부했어요"
        404, 410 -> "오디오 주소가 만료됐어요"
        else -> "오디오를 받지 못했어요 (${e.code})"
    }
    else -> friendlyError(e)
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
