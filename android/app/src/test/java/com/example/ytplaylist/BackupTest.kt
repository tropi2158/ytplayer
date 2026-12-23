package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    @Test fun settingsComeBackSame() {
        val all = mapOf(
            "theme_mode" to 2, "font_scale" to 1.1f, "bar_fold" to true, "taste" to "록,재즈", "mix_abc" to "0.5,1.0,1.0,1.0", "fx_dev_bt_버즈" to "true;0;0;1,2", "ear" to "1.0,2.0|3.0,4.0",
            // 옮기면 안 되는 것
            "playlists_v2" to "[]", "alarm_on" to true, "resume_pos" to 1000L, "fx_karaoke" to true, "fx_pitch" to 3, "sg_no_skip" to 2, "stats" to "{}", "kara_was" to "true|2"
        )
        val text = Store.exportJson(emptyList(), SettingsBackup.save(all))
        assertEquals(all.filterKeys { it in setOf("theme_mode", "font_scale", "bar_fold", "taste", "mix_abc", "fx_dev_bt_버즈", "ear") }, Store.parseSettings(text))
        assertTrue(Store.parseExport(text).isEmpty())
    }

    /** 예전 백업 파일에는 설정이 없어요 */
    @Test fun oldBackupsStillOpen() {
        assertTrue(Store.parseSettings("""{"app":"ytplaylist","version":1,"playlists":[]}""").isEmpty())
        assertTrue(Store.parseSettings("[]").isEmpty())
    }

    /** 누가 고친 파일이 엉뚱한 값을 넣지 못하게 */
    @Test fun ignoresStrangeSettings() {
        assertTrue(Store.parseSettings("""{"playlists":[],"settings":{"playlists_v2":"s[]","theme_mode":"iabc","glass":"x","accent":""}}""").isEmpty())
    }
}
