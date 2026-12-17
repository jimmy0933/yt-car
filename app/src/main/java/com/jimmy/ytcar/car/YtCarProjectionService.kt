package com.jimmy.ytcar.car

import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

/**
 * Android Auto「投影類」App 的入口（跟 Fermata Auto 同一套機制）。
 * 只要 Android Auto 開發人員設定勾了「不明的來源」，車機 App 清單就會出現 YtCar。
 */
class YtCarProjectionService : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = CarMainActivity::class.java
}
