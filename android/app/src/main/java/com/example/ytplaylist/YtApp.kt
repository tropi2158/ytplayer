package com.example.ytplaylist

import android.app.Application
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class YtApp : Application(), coil.ImageLoaderFactory {
    /** 한 번 받은 그림은 다시 묻지 않고 그대로 써요. 데이터에서는 새로 받지도 않아요 */
    override fun newImageLoader() = coil.ImageLoader.Builder(this)
        .respectCacheHeaders(false)
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("image_cache")).maxSizeBytes(400L * 1024 * 1024).build() }
        .components { add(DataGuard.Images) }
        .build()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        NewPipe.init(NewPipeDownloader(), Localization("ko", "KR"), ContentCountry("KR"))
        DataGuard.start(this)
        AudioFx.load(this)
        Tone.load(this)
        Stems.load(this)
        getSharedPreferences("yt", MODE_PRIVATE).let { Loudness.load(it); SponsorBlock.load(getSharedPreferences("segs", MODE_PRIVATE)) }
        Blocked.load(getSharedPreferences("yt", MODE_PRIVATE))
        Lyrics.dir = java.io.File(filesDir, "lyrics")
        Lyrics.timed = java.io.File(filesDir, "lrc")
        Taste.dir = java.io.File(filesDir, "taste")
        Chapters.dir = java.io.File(filesDir, "chapters")
        NewReleases.schedule(this, getSharedPreferences("yt", MODE_PRIVATE).getBoolean("release_alert", true))
    }
}
