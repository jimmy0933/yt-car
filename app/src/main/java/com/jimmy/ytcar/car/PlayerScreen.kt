package com.jimmy.ytcar.car

import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.jimmy.ytcar.PlaybackController

/** 車機上只有全螢幕影片畫布，加上一顆播放/暫停鍵（NavigationTemplate 規定至少要有一個 action）。 */
class PlayerScreen(carContext: CarContext) : Screen(carContext) {
    private val renderer = SurfaceRenderer(carContext)

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                PlaybackController.setCarSession(true)
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)
            }

            // 從別的 App（例如導航）切回來時，重新註冊畫面回呼，確保車機會再給我們畫面
            override fun onStart(owner: LifecycleOwner) {
                PlaybackController.log("車機畫面回到前景")
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)
            }

            override fun onStop(owner: LifecycleOwner) {
                PlaybackController.log("車機畫面進入背景")
            }

            override fun onDestroy(owner: LifecycleOwner) {
                PlaybackController.log("車機畫面結束")
                PlaybackController.setCarSession(false)
                runCatching { carContext.getCarService(AppManager::class.java).setSurfaceCallback(null) }
                renderer.release()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val toggle = Action.Builder()
            .setTitle("⏯")
            .setOnClickListener { PlaybackController.togglePlay() }
            .build()
        return NavigationTemplate.Builder()
            .setActionStrip(ActionStrip.Builder().addAction(toggle).build())
            .build()
    }
}
