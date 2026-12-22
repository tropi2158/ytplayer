@file:OptIn(UnstableApi::class)

package com.example.ytplaylist

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 플레이리스트 전체를 '오프라인 저장'(자동으로 지워지지 않는 저장소)에 받아두는 다운로더 */
object PinnedDownloader {
    /** 플레이리스트 id -> (처리한 곡 수, 전체 곡 수). 받는 중일 때만 들어 있음 */
    val progress = mutableStateMapOf<String, Pair<Int, Int>>()
    /** 알림에 보여줄 이름 */
    val names = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()

    /** 완료 시 (실패한 곡 수)를 알려줘요 */
    fun start(ctx: Context, pl: Playlist, onDone: (failed: Int) -> Unit) {
        if (progress.containsKey(pl.id) || pl.tracks.isEmpty()) return
        val app = ctx.applicationContext
        val tracks = pl.tracks
        progress[pl.id] = 0 to tracks.size
        names[pl.id] = if (pl.id == FAV_ID) "좋아요" else pl.name
        jobs[pl.id] = scope.launch {
            val cache = CacheProvider.getPinned(app)
            var done = 0
            var bad = 0
            var finished = false
            try {
                for (t in tracks) {
                    ensureActive()
                    if (!CacheProvider.isFullyCached(cache, t.url)) {
                        try {
                            downloadOne(cache, t.url)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            ensureActive()
                            bad++
                        }
                    }
                    // 데이터로 바뀌었으면 여기서 멈추고, 와이파이에서 이어 받아요
                    if (DataGuard.noNet || DataGuard.saving && !DataGuard.allowed(t.url)) { bad += tracks.drop(done + 1).count { !CacheProvider.isFullyCached(cache, it.url) }; done = tracks.size; break }
                    runCatching { extras(app, t) }
                    done++
                    withContext(Dispatchers.Main) { progress[pl.id] = done to tracks.size }
                }
                finished = true
            } finally {
                withContext(NonCancellable + Dispatchers.Main) {
                    progress.remove(pl.id)
                    jobs.remove(pl.id)
                    if (finished) onDone(bad)
                }
            }
        }
    }

    /** 들을 때 데이터를 쓰지 않게 커버·가사·건너뛸 구간도 같이 받아 둬요 */
    private suspend fun extras(app: Context, t: Track) {
        for (u in (hiResCandidates(t.thumb).take(1) + listOfNotNull(t.thumb)).distinct())
            app.imageLoader.execute(ImageRequest.Builder(app).data(u).memoryCachePolicy(CachePolicy.DISABLED).size(96).build())
        videoIdOf(t.url)?.let { SponsorBlock.fetch(it) }
        Lyrics.fetch(t.url, t.title, t.artist, t.durationSec)
    }

    private var filling = false

    fun backfill(ctx: Context, tracks: List<Track>, onDone: () -> Unit) {
        if (filling) return
        filling = true
        val app = ctx.applicationContext
        scope.launch {
            val c = CacheProvider.getPinned(app)
            var whole = true
            for (t in tracks) {
                if (DataGuard.savedOnly) { whole = false; break }
                if (CacheProvider.isFullyCached(c, t.url)) runCatching { extras(app, t) }
            }
            if (whole) onDone()
            filling = false
        }
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        jobs.remove(id)
        progress.remove(id)
    }

    private suspend fun downloadOne(cache: SimpleCache, url: String) {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(NewPipeDownloader.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        val factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(ResolvingDataSource.Factory(http, YtResolver()))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val writer = CacheWriter(factory.createDataSource(), DataSpec(Uri.parse(url)), null, null)
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { writer.cancel() }
        try {
            writer.cache()
        } finally {
            handle?.dispose()
        }
    }
}
