package com.example.ytplaylist

import android.app.Application
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class YtApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewPipe.init(NewPipeDownloader(), Localization("ko", "KR"), ContentCountry("KR"))
        AudioFx.load(this)
        Blocked.load(getSharedPreferences("yt", MODE_PRIVATE))
        Lyrics.dir = java.io.File(filesDir, "lyrics")
        NewReleases.schedule(this, getSharedPreferences("yt", MODE_PRIVATE).getBoolean("release_alert", true))
    }
}
