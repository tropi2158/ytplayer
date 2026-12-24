package com.example.ytplaylist

import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** 가사/구간 정보 같은 작은 요청에 쓰는 공용 HTTP 클라이언트 */
object Net {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun get(url: String): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", "Playlist/2.0 (personal Android app)").build()
        client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (e: Exception) {
        null
    }

    /** 주소가 살아 있는지 (응답 번호). 연결이 안 되면 null */
    fun status(url: String): Int? = try { client.newCall(Request.Builder().url(url).build()).execute().use { it.code } } catch (e: Exception) { null }

    /** 실패하면 까닭을 담은 IOException */
    fun post(url: String, json: String, headers: Map<String, String> = emptyMap()): String {
        val b = Request.Builder().url(url).post(json.toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("응답 ${r.code}")
            return r.body?.string() ?: throw java.io.IOException("빈 응답")
        }
    }
}

private val together = java.util.concurrent.Executors.newCachedThreadPool { Thread(it, "find").apply { isDaemon = true } }
/** 요청 여러 개를 한꺼번에 보내고 순서대로 받아요. 하나가 실패하면 그 자리만 null */
internal fun <T> par(jobs: List<() -> T>): List<T?> = jobs.map { together.submit(java.util.concurrent.Callable { it() }) }.map { runCatching { it.get() }.getOrNull() }

/** 뒤에서 미리 보내 두기. 받을 때 [java.util.concurrent.Future.get] */
internal fun <T> ahead(job: () -> T) = together.submit(java.util.concurrent.Callable { runCatching(job) })

/** 유튜브 링크에서 영상 ID(11자리) 꺼내기 */
fun videoIdOf(url: String): String? =
    Regex("(?:v=|youtu\\.be/|/shorts/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)
