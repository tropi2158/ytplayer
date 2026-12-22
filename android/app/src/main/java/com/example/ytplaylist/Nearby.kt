package com.example.ytplaylist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 같은 와이파이의 다른 기기로 듣던 곡 넘기기. 앱이 열려 있는 기기끼리만 보이고,
 * 받는 쪽에서 '여기서 이어 듣기'를 눌러야 넘어가요. 서버를 거치지 않아요.
 */
object Nearby {
    private const val TYPE = "_ytplaylist._tcp."
    private const val MAX = 400_000 // 글자 수

    class Device(val name: String, val host: InetAddress, val port: Int)
    class Offer(val from: String, val tracks: List<Track>, val index: Int, val pos: Long, val answer: (Boolean) -> Unit)

    val devices = mutableStateListOf<Device>()
    /** 넘어온 곡 (받을지 물어보는 중) */
    var offer by mutableStateOf<Offer?>(null)
        private set
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var nsd: NsdManager? = null
    private var server: ServerSocket? = null
    private var reg: NsdManager.RegistrationListener? = null
    private var disc: NsdManager.DiscoveryListener? = null
    private val tag = (1000..9999).random().toString()
    private fun label() = Build.MODEL.take(30).replace("|", " ")

    @Volatile private var wanted = false

    fun open(ctx: Context) {
        wanted = true
        thread(isDaemon = true) { synchronized(this) { if (wanted && server == null) start(ctx.applicationContext) } }
    }

    private fun start(ctx: Context) {
        val s = runCatching { ServerSocket(0) }.getOrNull() ?: return
        server = s
        thread(isDaemon = true) { while (!s.isClosed) { val c = runCatching { s.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { c.use(::receive) } } } }
        val m = ctx.getSystemService(NsdManager::class.java) ?: return
        nsd = m
        val info = NsdServiceInfo().apply { serviceName = "${label()}|$tag"; serviceType = TYPE; port = s.localPort }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        reg = l
        runCatching { m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    fun close() {
        wanted = false
        stopLooking()
        thread(isDaemon = true) {
            synchronized(this) {
                if (wanted) return@thread // 바로 다시 열렸으면 그대로
                reg?.let { l -> runCatching { nsd?.unregisterService(l) } }
                reg = null
                runCatching { server?.close() }
                server = null
            }
        }
    }

    fun look() {
        val m = nsd ?: return
        stopLooking()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) { main.post { devices.removeAll { it.name == i.serviceName } } }
            override fun onServiceFound(i: NsdServiceInfo) { if (!i.serviceName.contains("|$tag")) resolve(m, i, 0) }
        }
        disc = l
        runCatching { m.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    @Suppress("DEPRECATION")
    private fun resolve(m: NsdManager, i: NsdServiceInfo, n: Int) {
        runCatching {
            m.resolveService(i, object : NsdManager.ResolveListener {
                // 한 번에 하나씩만 돼서, 바쁘면 조금 뒤에 다시
                override fun onResolveFailed(x: NsdServiceInfo, e: Int) { if (n < 5) main.postDelayed({ if (disc != null) resolve(m, i, n + 1) }, 400) }
                override fun onServiceResolved(x: NsdServiceInfo) {
                    val h = x.host ?: return
                    main.post { if (disc != null) { devices.removeAll { it.name == x.serviceName }; devices.add(Device(x.serviceName, h, x.port)) } }
                }
            })
        }
    }

    fun stopLooking() {
        disc?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
        disc = null
        devices.clear()
    }

    /** 보내고, 저쪽에서 받겠다고 하면 true */
    suspend fun send(d: Device, tracks: List<Track>, index: Int, pos: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(d.host, d.port), 5000)
                s.soTimeout = 40_000
                val o = JSONObject().put("v", 1).put("from", label()).put("i", index).put("pos", pos).put("at", 0)
                    .put("tracks", org.json.JSONArray().apply { tracks.forEach { put(Store.trackToJson(it)) } })
                s.getOutputStream().apply { write((o.toString() + "\n").toByteArray()); flush() }
                s.getInputStream().bufferedReader().readLine() == "ok"
            }
        }.getOrDefault(false)
    }

    /** 같은 와이파이의 누구나 말을 걸 수 있어서, 크기와 내용을 확인하고 꼭 물어봐요 */
    internal fun parse(line: String): Triple<String, List<Track>, Pair<Int, Long>>? = runCatching {
        val o = JSONObject(line)
        val l = Store.parseTracks(o.getJSONArray("tracks")).take(300).mapNotNull { t ->
            val id = videoIdOf(t.url) ?: return@mapNotNull null
            t.copy(url = "https://www.youtube.com/watch?v=$id", title = t.title.take(200), artist = t.artist.take(100), thumb = t.thumb?.takeIf { Regex("^https://[\\w.-]+\\.(ytimg|googleusercontent|ggpht)\\.com/.*").matches(it) })
        }
        val i = o.optInt("i")
        if (i !in l.indices) null else Triple(o.optString("from").filter { !it.isISOControl() }.take(30).ifBlank { "다른 기기" }, l, i to o.optLong("pos").coerceIn(0L, 24 * 3600_000L))
    }.getOrNull()

    private fun receive(c: Socket) {
        c.soTimeout = 10_000
        val r = c.getInputStream().bufferedReader()
        val sb = StringBuilder()
        while (sb.length < MAX) { val ch = r.read(); if (ch < 0 || ch == '\n'.code) break; sb.append(ch.toChar()) }
        val (from, l, at) = parse(sb.toString()) ?: return
        val reply = ArrayBlockingQueue<Boolean>(1)
        main.post { if (offer == null) offer = Offer(from, l, at.first, at.second) { ok -> offer = null; reply.offer(ok) } else reply.offer(false) }
        val ok = reply.poll(30, TimeUnit.SECONDS) ?: false.also { main.post { offer = null } }
        c.getOutputStream().apply { write((if (ok) "ok\n" else "no\n").toByteArray()); flush() }
    }
}

/** 앱 안에서 새 버전 받기 (GitHub 릴리스). 서명이 다르면 안드로이드가 설치를 막아 줘요 */
object Updater {
    private const val API = "https://api.github.com/repos/tropi2158/ytplayer/releases/tags/latest"
    private const val APK = "https://github.com/tropi2158/ytplayer/releases/download/latest/Playlist.apk"
    class Version(val code: Long, val name: String, val note: String)

    /** 받는 중이면 0~1 */
    var progress by mutableStateOf<Float?>(null)
        private set

    internal fun parse(body: String): Version? {
        val code = Regex("versionCode: (\\d+)").find(body)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        return Version(code, Regex("versionName: (\\S+)").find(body)?.groupValues?.get(1).orEmpty(), Regex("note: (.+)").find(body)?.groupValues?.get(1)?.trim().orEmpty())
    }

    /** 새 버전이 있으면 돌려줘요. 이미 최신이면 null, 확인하지 못하면 예외 */
    fun check(ctx: Context): Version? {
        val o = JSONObject(Net.get(API) ?: throw java.io.IOException("확인하지 못했어요"))
        val v = parse(o.optString("body")) ?: return null
        @Suppress("DEPRECATION")
        val mine = ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() }
        return v.takeIf { it.code > mine }
    }

    /** 받아서 설치 화면까지 열어요 */
    suspend fun install(ctx: Context, say: (String) -> Unit) {
        if (progress != null) return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            say("'이 출처 허용'을 켜고 돌아와서 다시 눌러 주세요")
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        progress = 0f
        val f = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "Playlist.apk")
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build().newCall(Request.Builder().url(APK).build()).execute().use { r ->
                    val b = r.body ?: return@runCatching false
                    if (!r.isSuccessful) return@runCatching false
                    val all = b.contentLength()
                    var got = 0L; var shown = 0
                    f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); val ins = b.byteStream()
                        while (true) {
                            val n = ins.read(buf); if (n < 0) break
                            out.write(buf, 0, n); got += n
                            val p = if (all > 0) (got * 100 / all).toInt() else 0
                            if (p != shown) { shown = p; progress = p / 100f }
                        }
                    }
                    all <= 0 || got == all
                }
            }.getOrDefault(false)
        }
        progress = null
        if (!ok) { say("새 버전을 받지 못했어요. 잠시 뒤에 다시 해 주세요"); return }
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { say("설치 화면을 열지 못했어요") }
    }
}
