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
    // --ensure: 앱의 실제 받기 경로(AudioCache.ensure, 재시도 포함)로 받아 봐요.
    // 캐시는 LOCALAPPDATA 아래에 생기니, 시험할 땐 LOCALAPPDATA를 임시 폴더로 바꿔서 실행해요.
    if (args.firstOrNull() == "--ensure") {
        val list = args.drop(1)
        var good = 0
        for (id in list) {
            val t = Track("https://www.youtube.com/watch?v=$id", id, "", null, 0)
            val t0 = System.currentTimeMillis()
            try {
                val f = AudioCache.ensure(t, false)
                println("[$id] 받기 성공 ${f.length() / 1024}KB (${System.currentTimeMillis() - t0}ms)")
                good++
            } catch (e: Throwable) {
                println("[$id] 받기 실패: ${playErrorReason(e)} (${e.javaClass.simpleName}: ${e.message})")
            }
        }
        println("결과: ${list.size}곡 중 ${good}곡 성공")
        exitProcess(if (good == list.size) 0 else 1)
    }
    val ids = args.toList().ifEmpty { listOf("dQw4w9WgXcQ", "jNQXAC9IVRw", "gdZLi9oWNZg") }
    var ok = 0
    for (id in ids) {
        val url = "https://www.youtube.com/watch?v=$id"
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, url)
            val kinds = info.audioStreams.joinToString { "${it.format?.name}/${it.deliveryMethod}" }
            println("[$id] ${info.name} — 오디오 ${info.audioStreams.size}개: $kinds")
            val a = YtRepo.resolveAudioUrl(url)
            val client = Regex("[?&]c=([A-Z_]+)").find(a)?.groupValues?.get(1)
            println("[$id] 클라이언트: $client")
            // 주소를 실제로 열어 봐요: 앞 1KB / 재생기처럼 범위 없이 / 중간(5MB 지점)부터 끝까지
            fun probe(range: String?): Int {
                val c = java.net.URL(a).openConnection() as java.net.HttpURLConnection
                c.setRequestProperty("User-Agent", NewPipeDownloader.USER_AGENT)
                if (range != null) c.setRequestProperty("Range", range)
                val code = c.responseCode
                if (code in 200..299) c.inputStream.use { s -> val b = ByteArray(65536); var n = 0; while (n < 262144) { val r = s.read(b); if (r < 0) break; n += r } }
                c.disconnect()
                return code
            }
            val chunk = probe("bytes=0-2097151") // 앱이 실제로 받는 방식 (2MB 조각)
            println("[$id] 2MB 조각: $chunk")
            val head = probe("bytes=0-1023")
            val full = probe(null)
            val open = probe("bytes=0-")
            val mid = probe("bytes=5000000-")
            println("[$id] 응답: 앞부분 $head / 범위 없음 $full / bytes=0- $open / 중간부터 $mid")
            if (listOf(head, full, open).all { it == 200 || it == 206 }) ok++
        } catch (e: Throwable) {
            println("[$id] 실패: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
    println("결과: ${ids.size}곡 중 ${ok}곡 성공")
    exitProcess(if (ok == ids.size) 0 else 1)
}
