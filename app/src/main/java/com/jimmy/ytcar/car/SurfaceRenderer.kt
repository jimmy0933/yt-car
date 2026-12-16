package com.jimmy.ytcar.car

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.util.Log
import android.view.WindowManager
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import com.jimmy.ytcar.PlaybackController
import com.jimmy.ytcar.R

/**
 * Android Auto 給導航類 App 的 Surface → 建立 VirtualDisplay → 在上面顯示 Presentation（WebView 播放器）。
 *
 * 切去別的 App（例如 Google 導航）時車機會收回 Surface：這時只把 VirtualDisplay 的輸出拔掉、暫停影片，
 * 播放器本身保留；切回來時把新的 Surface 接上去繼續播。不在車機回呼裡建立／銷毀 WebView，
 * 回呼才能馬上返回，避免 Android Auto 判定 YtCar 沒回應。
 */
class SurfaceRenderer(private val context: Context) : SurfaceCallback {
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var player: CarPlayer? = null

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        PlaybackController.log("車機畫面可用 ${container.width}x${container.height} dpi=${container.dpi}")
        val surface = container.surface ?: run { PlaybackController.log("surface 為空"); return }
        if (container.width <= 0 || container.height <= 0) { PlaybackController.log("畫面尺寸為 0，略過"); return }

        val vd = virtualDisplay
        val cp = player
        if (vd != null && cp != null) {
            try {
                vd.resize(container.width, container.height, container.dpi)
                vd.surface = surface
                cp.show()
                PlaybackController.attach(cp)
                return
            } catch (e: Exception) {
                PlaybackController.log("接回畫面失敗，重建：${e.javaClass.simpleName}")
                release()
            }
        }

        try {
            val dm = context.getSystemService(DisplayManager::class.java)
            val newVd = dm.createVirtualDisplay(
                "YtCar",
                container.width,
                container.height,
                container.dpi,
                surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            )
            virtualDisplay = newVd
            val p = Presentation(context, newVd.display, R.style.Theme_YtCar_Car)
            p.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val newPlayer = CarPlayer(p.context)
            p.setContentView(newPlayer.root)
            p.show()
            presentation = p
            player = newPlayer
            PlaybackController.attach(newPlayer)
        } catch (e: Exception) {
            Log.e("YtCar", "無法建立車機畫面", e)
            PlaybackController.log("建立畫面失敗：${e.javaClass.simpleName} ${e.message}")
            release()
        }
    }

    override fun onClick(x: Float, y: Float) {
        runCatching { player?.tap(x, y) }
    }

    override fun onSurfaceDestroyed(container: SurfaceContainer) {
        PlaybackController.log("車機畫面被收回（暫停，保留播放器）")
        // 先把輸出拔掉，之後不會再畫到已經被收回的 Surface 上
        runCatching { virtualDisplay?.surface = null }
            .onFailure { PlaybackController.log("拔除輸出失敗：${it.javaClass.simpleName}") }
        val p = player ?: return
        runCatching { PlaybackController.detach(p) }
        runCatching { p.hide() }
    }

    /** YtCar 車機畫面整個結束（斷線、關閉）才真的拆掉 */
    fun release() {
        val p = player
        player = null
        if (p != null) {
            runCatching { PlaybackController.detach(p) }
            runCatching { p.stopPlayback() } // 先停掉聲音，再拆畫面
        }
        runCatching { presentation?.dismiss() }
        presentation = null
        runCatching { p?.destroy() } // 視窗關閉、WebView 脫離之後才能銷毀
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
    }
}
