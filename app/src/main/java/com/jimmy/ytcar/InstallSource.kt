package com.jimmy.ytcar

import android.content.Context
import android.os.Build

/**
 * YtCar 是從哪裡安裝的。Android Auto 接實車時會檢查安裝來源（接 DHU 時不檢查），
 * 不是 Google Play 裝的就把車機上的 YtCar 藏起來，只留下「YtCar 媒體控制」。
 * 判斷規則來自社群對 Android Auto 17.x 的分析，不是官方文件，只供參考。
 */
object InstallSource {
    private const val PLAY = "com.android.vending"
    private const val INSTALLER = "com.google.android.packageinstaller"

    /** 確定不是 Google Play 安裝的（查不到就不警告） */
    fun blocked(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < 30) return false
        val info = context.packageManager.getInstallSourceInfo(context.packageName)
        !accepted(info.initiatingPackageName, info.installingPackageName)
    }.getOrDefault(false)

    private fun accepted(by: String?, from: String?) = from == PLAY && (by == PLAY || by == INSTALLER)

    fun describe(context: Context): String = runCatching {
        if (Build.VERSION.SDK_INT < 30) return "安裝來源：此 Android 版本無法檢查"
        val info = context.packageManager.getInstallSourceInfo(context.packageName)
        val by = info.initiatingPackageName
        val from = info.installingPackageName
        val ok = accepted(by, from)
        val verdict = if (ok) "✓ 安裝來源：Google Play，實車應該會顯示 YtCar"
        else "⚠ 安裝來源不是 Google Play，接實車時 YtCar 可能不會出現（DHU 不受影響）"
        "$verdict\n安裝程式 ${by ?: "未知"}／來源 ${from ?: "未知"}"
    }.getOrElse { "安裝來源：讀取失敗 ${it.javaClass.simpleName}" }
}
