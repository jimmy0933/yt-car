package com.jimmy.ytcar.car

import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

/**
 * Android Auto「投影類」App 的入口（跟 Fermata Auto 同一套機制）。
 * DHU 只要勾「不明的來源」就會出現；實車還會檢查安裝來源，見 InstallSource。
 */
class YtCarProjectionService : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = CarMainActivity::class.java
}
