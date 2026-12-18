package com.example.playlist

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo
import kotlin.system.exitProcess

/**
 * CI 전용 점검: 실제 유튜브 곡 몇 개에서 오디오 주소를 뽑아 보고, 그 주소가 정말 열리는지 확인해요.
 * 앱에는 영향이 없어요 (gradle extractCheck 로만 실행).
 */
fun main(args: Array<String>) {
    NewPipe.init(NewPipeDownloader(), Localization("ko", "KR"), ContentCountry("KR"))
    val ids = args.toList().ifEmpty { listOf("dQw4w9WgXcQ", "jNQXAC9IVRw", "gdZLi9oWNZg") }
    var ok = 0
    for (id in ids) {
        val url = "https://www.youtube.com/watch?v=$id"
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, url)
            val kinds = info.audioStreams.joinToString { "${it.format?.name}/${it.deliveryMethod}" }
            println("[$id] ${info.name} — 오디오 ${info.audioStreams.size}개: $kinds")
            val a = YtRepo.resolveAudioUrl(url)
            // 주소를 실제로 열어 앞부분을 받아 봐요 (403이면 주소 풀기 실패)
            val c = java.net.URL(a).openConnection() as java.net.HttpURLConnection
            c.setRequestProperty("User-Agent", NewPipeDownloader.USER_AGENT)
            c.setRequestProperty("Range", "bytes=0-1023")
            val code = c.responseCode
            println("[$id] 오디오 주소 응답: HTTP $code")
            if (code == 200 || code == 206) ok++
        } catch (e: Throwable) {
            println("[$id] 실패: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
    println("결과: ${ids.size}곡 중 ${ok}곡 성공")
    exitProcess(if (ok == ids.size) 0 else 1)
}
