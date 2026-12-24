package com.jimmy.ytcar.car

import android.os.Bundle
import com.google.android.apps.auto.sdk.CarActivity
import com.jimmy.ytcar.PlaybackController

/**
 * 車機上的畫面：整個畫面就是網頁播放器（一般的 Android View，直接收觸控）。
 * - 在前景 → 接上播放器、繼續播
 * - 切去別的 App（例如導航）→ 暫停，播放器保留
 * - 車機斷線 → 拆掉
 */
class CarMainActivity : CarActivity() {
    private var player: CarPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlaybackController.log("車機連線，建立畫面")
        runCatching { setIgnoreConfigChanges(-1) } // 0xFFFFFFFF：所有設定變更都自己處理，不重建
        runCatching {
            carUiController.statusBarController.hideAppHeader()
            carUiController.menuController.hideMenuButton()
        }.onFailure { PlaybackController.log("隱藏標題列失敗：${it.javaClass.simpleName}") }
        PlaybackController.setCarSession(true)
        try {
            val p = CarPlayer(this)
            player = p
            setContentView(p.root)
        } catch (e: Exception) {
            PlaybackController.log("建立播放器失敗：${e.javaClass.simpleName} ${e.message}")
        }
    }

    override fun onStart() {
        super.onStart()
        PlaybackController.log("車機畫面回到前景")
        player?.let {
            // 先 attach（決定要播哪部、清掉舊播放器）再 show（恢復播放）
            runCatching { PlaybackController.attach(it) }
            runCatching { it.show() }
        }
    }

    override fun onStop() {
        PlaybackController.log("車機畫面進入背景（暫停，保留播放器）")
        player?.let {
            runCatching { PlaybackController.detach(it) }
            runCatching { it.hide() }
        }
        super.onStop()
    }

    override fun onDestroy() {
        PlaybackController.log("車機連線結束")
        player?.let {
            runCatching { PlaybackController.detach(it) }
            runCatching { it.stopPlayback() }
            runCatching { it.destroy() }
        }
        player = null
        PlaybackController.setCarSession(false)
        super.onDestroy()
    }
}
