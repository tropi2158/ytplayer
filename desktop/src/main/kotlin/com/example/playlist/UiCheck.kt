@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.playlist

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import coil3.ImageLoader
import coil3.SingletonImageLoader
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.File
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/**
 * 창을 띄우지 않고 화면을 그려 보는 점검 도구.
 *  - bench : 화면별로 1초에 몇 번, 몇 ms나 그리는지 재요
 *  - shots : 화면을 PNG로 저장해요
 * 실제 사용 데이터를 건드리지 않게 APPDATA·LOCALAPPDATA를 'uicheck' 폴더로 바꿔서만 실행돼요.
 */
fun main(args: Array<String>) {
    check(AppDirs.root.path.contains("uicheck") && AppDirs.local.path.contains("uicheck")) { "APPDATA/LOCALAPPDATA를 uicheck 폴더로 바꿔서 실행해 주세요" }
    val mode = args.getOrElse(0) { "bench" }
    val out = File(args.getOrElse(1) { "uicheck-out" }).apply { mkdirs() }
    val w = args.getOrNull(2)?.toIntOrNull() ?: 1240
    val h = args.getOrNull(3)?.toIntOrNull() ?: 840

    NewPipe.init(NewPipeDownloader(), Localization("ko", "KR"), ContentCountry("KR"))
    Fx.init()
    SingletonImageLoader.setSafe { ctx -> ImageLoader.Builder(ctx).build() }

    fun <T> ui(f: () -> T): T {
        var r: Result<T>? = null
        SwingUtilities.invokeAndWait { r = runCatching(f) }
        return r!!.getOrThrow()
    }

    val state = ui { AppState() }
    val scene = ui {
        ImageComposeScene(w, h, Density(1f), Dispatchers.Swing) {
            AppTheme(state) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AppScreen(state) }
            }
        }
    }

    /** 실제 창처럼 60Hz로 돌며, 다시 그릴 게 있을 때만 그려요 → (그린 횟수, 그리는 데 쓴 ms) */
    fun run(ms: Long): Pair<Int, Double> {
        var frames = 0
        var spent = 0L
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) {
            val t0 = System.nanoTime()
            ui {
                if (scene.hasInvalidations()) {
                    val a = System.nanoTime()
                    scene.render(a).close()
                    spent += System.nanoTime() - a
                    frames++
                }
            }
            val left = 16_666_666 - (System.nanoTime() - t0)
            if (left > 0) Thread.sleep(left / 1_000_000, (left % 1_000_000).toInt())
        }
        return frames to spent / 1e6
    }

    fun step(name: String, change: () -> Unit) {
        ui(change)
        run(3500)
        if (mode == "shots") {
            val png = ui { scene.render(System.nanoTime()).use { it.encodeToData(EncodedImageFormat.PNG)!!.bytes } }
            File(out, "$name.png").writeBytes(png)
            println("shot $name")
        } else {
            val (n, ms) = run(5000)
            println("%-16s %5.1f fps  %7.2f ms/frame  %6.0f ms of drawing per second".format(name, n / 5.0, if (n > 0) ms / n else 0.0, ms / 5.0))
        }
    }

    val first = ui { state.playlists.filter { it.tracks.size >= 3 }.maxByOrNull { it.tracks.size } }
    step("home-paused") { state.finishOnboarding(); state.engine.updateVolume(0f) }
    step("player-paused") { state.expandRequest++ }
    step("home-playing") { state.collapseRequest++; if (!state.engine.isPlaying) state.engine.togglePlay() }
    println("playing=${state.engine.isPlaying}")
    if (first != null) step("list-playing") { state.openId = state.playingPid.takeIf { p -> state.playlist(p) != null } ?: first.id }
    step("player-playing") { state.expandRequest++ }
    if (mode == "shots") {
        ui { state.collapseRequest++; state.openId = null }
        listOf(Panel.SETTINGS, Panel.STATS, Panel.SEARCH, Panel.QUEUE, Panel.EQ, Panel.FEATURES).forEach { p ->
            step("panel-${p.name.lowercase()}") { state.panel = p }
        }
    }
    exitProcess(0)
}
