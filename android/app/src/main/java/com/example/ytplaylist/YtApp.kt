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
    }
}
