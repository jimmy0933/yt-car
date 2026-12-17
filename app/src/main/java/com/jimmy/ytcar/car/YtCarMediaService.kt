package com.jimmy.ytcar.car

import android.media.browse.MediaBrowser
import android.os.Bundle
import android.service.media.MediaBrowserService

/**
 * 讓 Android Auto 也把 YtCar 當成媒體 App（Fermata Auto 也是這樣宣告），
 * 車機下方的媒體控制可以控制 YtCar。沒有曲目清單：選片一律在手機上。
 */
class YtCarMediaService : MediaBrowserService() {
    override fun onCreate() {
        super.onCreate()
        sessionToken = MediaBridge.get(this).token
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot =
        BrowserRoot("root", null)

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        result.sendResult(mutableListOf())
    }
}
