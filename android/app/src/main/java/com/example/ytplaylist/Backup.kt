package com.example.ytplaylist

import org.json.JSONObject

/**
 * 백업 파일에 같이 넣는 설정. 이 기기에서만 뜻이 있는 것(받아 둔 파일, 알람, 이어 듣던 자리, 물어본 횟수)은 빼요.
 * 새 설정을 만들면 여기에도 이름을 적어 주세요.
 */
object SettingsBackup {
    private val names = setOf(
        "accent", "art_color", "artist_gap", "auto_play_connect", "auto_save_fav", "autoplay_related", "bar_fold", "check_updates", "clean_titles",
        "data_saved_only", "dynamic", "ear", "ear_break", "ear_on", "fade_ms", "font_scale", "fuller", "glass", "glass_clear", "glass_tilt", "haptics",
        "list_spot", "live_glow", "lock_lyrics", "long_resume", "loud_match", "low_quality", "night_vol", "night_vol_from", "night_vol_max", "night_vol_to",
        "pip_auto", "prefetch", "prefetch_wifi", "release_alert", "resume", "side_open", "skip_offtopic", "skip_silence", "smart_shuffle", "suggest", "stem_auto",
        "theme_mode", "weak_hop", "taste", "follows", "saved_items", "smart_rules", "blocked", "blocked_artists"
    )
    private val groups = listOf("fx_", "phone_", "mix_", "songkey_", "sp_start", "sp_cuts", "sp_lyoff")
    // 켜 둔 채로 옮기면 놀랄 수 있는 것
    private val skip = setOf("fx_karaoke", "fx_pitch", "fx_8d")

    fun mine(key: String) = key !in skip && (key in names || groups.any { key.startsWith(it) })

    /** 값의 종류까지 적어요 (안드로이드는 정수와 실수를 구별해서 읽어요) */
    fun save(all: Map<String, *>): JSONObject {
        val o = JSONObject()
        for ((k, v) in all) if (mine(k)) when (v) {
            is Boolean -> o.put(k, "b$v"); is Int -> o.put(k, "i$v"); is Long -> o.put(k, "l$v"); is Float -> o.put(k, "f$v"); is String -> o.put(k, "s$v")
        }
        return o
    }

    fun read(o: JSONObject): Map<String, Any> = buildMap {
        for (k in o.keys()) {
            val s = o.optString(k); if (!mine(k) || s.isEmpty()) continue
            val x = s.drop(1)
            val v: Any? = when (s[0]) { 'b' -> x.toBooleanStrictOrNull(); 'i' -> x.toIntOrNull(); 'l' -> x.toLongOrNull(); 'f' -> x.toFloatOrNull(); 's' -> x; else -> null }
            if (v != null) put(k, v)
        }
    }
}
