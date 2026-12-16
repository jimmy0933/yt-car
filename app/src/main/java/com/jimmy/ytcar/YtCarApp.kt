package com.jimmy.ytcar

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 診斷：
 * - Java 例外當掉 → 記下原因
 * - 程序被系統結束（原生當掉、ANR、記憶體不足…）→ 下次啟動時從 ApplicationExitInfo 讀出來
 * 兩者都顯示在手機端 YtCar 最下面的診斷區。
 */
class YtCarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PlaybackController.init(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val trace = e.stackTraceToString().lines().take(6).joinToString("\n")
                getSharedPreferences("crash", Context.MODE_PRIVATE).edit()
                    .putString("last", "${now()} [${thread.name}]\n$trace").commit()
                PlaybackController.logSync("Java 當掉：${e.javaClass.simpleName}")
            }
            previous?.uncaughtException(thread, e)
        }
        runCatching { recordExitReasons() }
        PlaybackController.log("— 程序啟動 —")
    }

    private fun recordExitReasons() {
        if (Build.VERSION.SDK_INT < 30) return
        val am = getSystemService(ActivityManager::class.java) ?: return
        val prefs = getSharedPreferences("crash", Context.MODE_PRIVATE)
        val seen = prefs.getLong("exitSeen", 0L)
        val infos = am.getHistoricalProcessExitReasons(packageName, 0, 5)
        val fresh = infos.filter { it.timestamp > seen }
        if (fresh.isEmpty()) return
        val fmt = SimpleDateFormat("MM/dd HH:mm:ss", Locale.US)
        val text = fresh.take(3).joinToString("\n") { info ->
            val base = "${fmt.format(Date(info.timestamp))} ${reasonName(info.reason)}" +
                (info.description?.let { " ($it)" } ?: "")
            if (info.reason == ApplicationExitInfo.REASON_ANR) base + "\n" + anrMain(info) else base
        }
        prefs.edit()
            .putLong("exitSeen", fresh.maxOf { it.timestamp })
            .putString("exit", text)
            .apply()
    }

    /** ANR 時，主執行緒卡在哪裡（前幾行堆疊） */
    @androidx.annotation.RequiresApi(30)
    private fun anrMain(info: ApplicationExitInfo): String = runCatching {
        if (Build.VERSION.SDK_INT < 30) return ""
        val lines = info.traceInputStream?.bufferedReader()?.use { it.readLines() } ?: return ""
        val start = lines.indexOfFirst { it.startsWith("\"main\"") }
        if (start < 0) return ""
        lines.drop(start + 1).filter { it.trimStart().startsWith("at ") }.take(6)
            .joinToString("\n") { "  " + it.trim().removePrefix("at ") }
    }.getOrDefault("")

    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_ANR -> "ANR(沒回應)"
        ApplicationExitInfo.REASON_CRASH -> "當掉(Java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "當掉(原生)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "記憶體不足"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "資源用量過高"
        ApplicationExitInfo.REASON_SIGNALED -> "被系統訊號結束"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "使用者/安裝結束"
        ApplicationExitInfo.REASON_USER_STOPPED -> "強制停止"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "相依程序結束"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "權限變更"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "初始化失敗"
        ApplicationExitInfo.REASON_EXIT_SELF -> "自行結束"
        ApplicationExitInfo.REASON_OTHER -> "其他"
        else -> "原因$r"
    }

    companion object {
        private fun now() = SimpleDateFormat("MM/dd HH:mm:ss", Locale.US).format(Date())

        fun lastCrash(context: Context): String? =
            context.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("last", null)

        fun clearDiag(context: Context) {
            context.getSharedPreferences("crash", Context.MODE_PRIVATE).edit()
                .remove("last").remove("exit").apply()
        }

        fun lastExit(context: Context): String? =
            context.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("exit", null)
    }
}
