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
 * - 저장된 곡만 저절로 재생하고
 * - 저장된 곡을 듣는 동안 커버·가사·구간·추천까지 아무것도 새로 받지 않아요.
 * 직접 누른 찾기·가수·앨범 화면은 글자만 받아요 (그림은 안 받아요).
 */
object DataGuard {
    var enabled by mutableStateOf(true)
        private set
    var metered by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
        private set

    // 다른 스레드(재생기, 그림 받기)에서 바로 읽는 값
    @Volatile private var vEnabled = true
    @Volatile private var vMetered = false
    @Volatile private var vOffline = false
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** 데이터라서 아껴야 하는 때 */
    val saving: Boolean get() = vEnabled && vMetered && !vOffline
    /** 저장된 곡만 틀 수 있는 때 (데이터 아끼기 또는 인터넷 없음) */
    val savedOnly: Boolean get() = vOffline || (vEnabled && vMetered)
    /** 화면용: 값이 바뀌면 다시 그려져요 */
    val savedOnlyUi: Boolean get() = offline || (enabled && metered)

    fun start(ctx: Context) {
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
        main.post { offline = vOffline; metered = vMetered }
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
            chain.proceed(if (saving) chain.request.newBuilder().networkCachePolicy(CachePolicy.DISABLED).build() else chain.request)
    }
}

/** 저장되지 않은 곡을 데이터로 틀려고 했을 때 */
class SavedOnlyException : IOException("데이터에서는 저장된 곡만 재생해요")
