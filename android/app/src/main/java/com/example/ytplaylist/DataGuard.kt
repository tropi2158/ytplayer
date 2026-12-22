package com.example.ytplaylist

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil.intercept.Interceptor
import coil.request.CachePolicy
import coil.request.ImageResult
import java.io.IOException

/**
 * 데이터 지킴이. 모바일 데이터(요금이 드는 연결)에서는
 * - 저절로 이어지는 건 저장된 곡만, 저장된 곡을 듣는 동안에는 아무것도 새로 받지 않아요.
 * - **직접 누른 건 막지 않아요**: 누른 곡은 바로 재생하고(allow), 찾기·가수 화면은 그림까지 받아요(browse).
 * - '데이터로 다 쓰기'(pass)를 누르면 와이파이에 연결될 때까지 평소처럼 써요.
 */
object DataGuard {
    var enabled by mutableStateOf(true)
        private set
    var metered by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
        private set

    /** 와이파이에 연결될 때까지 데이터를 평소처럼 쓰기로 했는지 */
    var pass by mutableStateOf(false)
        private set
    @Volatile private var vPass = false
    fun usePass(on: Boolean) { vPass = on; pass = on }

    @Volatile private var app: Context? = null
    private val picked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** 직접 누른 곡: 이 곡과 이 곡의 커버·가사는 데이터로 받아도 돼요 */
    fun allow(t: Track) { if (vMetered && app?.let { isSaved(it, t.url) } != true) { picked += t.url; t.thumb?.let { picked += it }; videoIdOf(t.url)?.let { picked += it } } }
    fun allowed(key: String) = key in picked
    /** 지금 틀 수 있는 곡: 저장됐거나, 인터넷이 되고 직접 누른 곡 */
    fun canPlay(ctx: Context, url: String) = isSaved(ctx, url) || !vOffline && allowed(url)

    private val browsing = java.util.concurrent.atomic.AtomicInteger()
    /** 직접 연 화면(찾기 결과·가수·앨범)이 떠 있는 동안은 그림도 받아요 */
    @androidx.compose.runtime.Composable
    fun Browse(on: Boolean = true) {
        if (on) androidx.compose.runtime.DisposableEffect(Unit) { browsing.incrementAndGet(); onDispose { browsing.decrementAndGet() } }
    }
    /** 인터넷이 아예 없는지 (다른 스레드용) */
    val noNet: Boolean get() = vOffline

    // 다른 스레드(재생기, 그림 받기)에서 바로 읽는 값
    @Volatile private var vEnabled = true
    @Volatile private var vMetered = false
    @Volatile private var vOffline = false
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** 데이터라서 아껴야 하는 때 */
    val saving: Boolean get() = vEnabled && vMetered && !vOffline && !vPass
    /** 저장된 곡만 틀 수 있는 때 (데이터 아끼기 또는 인터넷 없음) */
    val savedOnly: Boolean get() = vOffline || (vEnabled && vMetered && !vPass)
    /** 화면용: 값이 바뀌면 다시 그려져요 */
    val savedOnlyUi: Boolean get() = offline || (enabled && metered && !pass)
    /** 화면용: 아끼는 규칙이 걸리는 데이터 연결인지 */
    val onData: Boolean get() = enabled && metered && !offline

    fun start(ctx: Context) {
        app = ctx.applicationContext ?: ctx
        vEnabled = ctx.getSharedPreferences("yt", Context.MODE_PRIVATE).getBoolean("data_saved_only", true)
        enabled = vEnabled
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        set(caps == null, caps?.let(::costs) ?: false)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) = set(false, costs(c))
                override fun onLost(network: Network) = set(true, vMetered)
            })
        }
    }

    private fun costs(c: NetworkCapabilities) = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

    private fun set(off: Boolean, paid: Boolean) {
        if (off == vOffline && paid == vMetered) return
        vOffline = off; vMetered = paid
        if (!paid) { picked.clear(); vPass = false }
        main.post { offline = vOffline; metered = vMetered; pass = vPass }
    }

    fun update(ctx: Context, on: Boolean) {
        vEnabled = on; enabled = on
        ctx.getSharedPreferences("yt", Context.MODE_PRIVATE).edit().putBoolean("data_saved_only", on).apply()
    }

    /** 인터넷 없이 끝까지 들을 수 있는 곡인지 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun isSaved(ctx: Context, url: String): Boolean =
        CacheProvider.isFullyCached(CacheProvider.getPinned(ctx), url) || CacheProvider.isFullyCached(CacheProvider.get(ctx), url)

    /** 데이터에서는 받아 둔 그림만 보여줘요 */
    object Images : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult =
            chain.proceed(if (saving && browsing.get() == 0 && !allowed(chain.request.data.toString()) && picked.none { it.length == 11 && chain.request.data.toString().contains(it) }) chain.request.newBuilder().networkCachePolicy(CachePolicy.DISABLED).build() else chain.request)
    }
}

/** 저장되지 않은 곡을 데이터로 틀려고 했을 때 */
class SavedOnlyException : IOException("데이터에서는 저장된 곡만 재생해요")
