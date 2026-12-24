package com.jimmy.ytcar

import android.content.Context
import android.content.SharedPreferences

/** 車機播放設定（手機 ⚙ 裡調整） */
object CarSettings {
    /** 畫質選項：顯示名稱 → YouTube 播放器的畫質代碼 */
    val QUALITIES = listOf(
        "自動" to "auto",
        "1080p" to "hd1080",
        "720p" to "hd720",
        "480p" to "large",
    )

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("car_settings", Context.MODE_PRIVATE)
    }

    var quality: String
        get() = prefs?.getString("quality", "hd720") ?: "hd720"
        set(v) { prefs?.edit()?.putString("quality", v)?.apply() }

    /** 填滿畫面（去掉左右黑邊，上下會裁掉一點） */
    var fill: Boolean
        get() = prefs?.getBoolean("fill", true) ?: true
        set(v) { prefs?.edit()?.putBoolean("fill", v)?.apply() }

    fun qualityLabel(code: String = quality): String =
        QUALITIES.firstOrNull { it.second == code }?.first ?: when (code) {
            "hd2160" -> "2160p"
            "hd1440" -> "1440p"
            "medium" -> "360p"
            "small" -> "240p"
            "tiny" -> "144p"
            else -> code
        }
}
