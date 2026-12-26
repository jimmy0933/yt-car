package com.jimmy.ytcar.car

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.jimmy.ytcar.PlaybackController
import com.jimmy.ytcar.PlayerState

/**
 * 讓系統把 YtCar 當成「正在播放的媒體」：
 * - MediaSession：Android Auto 下方的媒體控制、方向盤按鍵都會控制 YtCar
 * - 上一首／下一首 = 倒退／快轉 10 秒
 */
class MediaBridge private constructor(context: Context) {
    private val app = context.applicationContext
    private val session = MediaSession(app, "YtCar")
    val token: MediaSession.Token get() = session.sessionToken
    private var lastTitle = ""
    private var lastDuration = -1
    private var lastState = -1
    private var lastPosition = 0L
    private var lastSentAt = 0L

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { PlaybackController.setWantPlaying(true) }
            override fun onPause() { PlaybackController.setWantPlaying(false) }
            override fun onSkipToNext() { PlaybackController.seekBy(10) }
            override fun onSkipToPrevious() { PlaybackController.seekBy(-10) }
            override fun onFastForward() { PlaybackController.seekBy(10) }
            override fun onRewind() { PlaybackController.seekBy(-10) }
            override fun onSeekTo(pos: Long) { PlaybackController.seekTo((pos / 1000).toInt()) }
        }, Handler(Looper.getMainLooper()))
        publish(PlaybackController.state.value)
    }

    /** 每秒由 CarPlayer 呼叫 */
    fun update(s: PlayerState) {
        publish(s)
    }

    /** 只有車機上的播放器存在時才算「使用中」，否則會搶走手機其他 App 的耳機／媒體鍵 */
    fun setActive(active: Boolean) {
        runCatching {
            if (!active) publish(PlaybackController.state.value.copy(videoId = null, playing = false))
            session.isActive = active
        }
    }

    private fun publish(s: PlayerState) {
        if (s.title != lastTitle || s.duration != lastDuration) {
            lastTitle = s.title
            lastDuration = s.duration
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, s.title.ifBlank { "YtCar" })
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "YouTube")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, s.duration * 1000L)
                    .build()
            )
        }
        val state = when {
            s.videoId == null -> PlaybackState.STATE_NONE
            s.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        // 播放中系統會自己推算進度，狀態沒變、位置也對得上就不用每秒送一次
        val now = SystemClock.elapsedRealtime()
        val expected = lastPosition + if (lastState == PlaybackState.STATE_PLAYING) (now - lastSentAt) / 1000 else 0
        if (state == lastState && kotlin.math.abs(s.position - expected) <= 2) return
        lastState = state
        lastPosition = s.position.toLong()
        lastSentAt = now
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_FAST_FORWARD or
                        PlaybackState.ACTION_REWIND or PlaybackState.ACTION_SEEK_TO
                )
                .setState(state, s.position * 1000L, if (s.playing) 1f else 0f)
                .build()
        )
    }

    companion object {
        @Volatile private var instance: MediaBridge? = null

        /** 整個 App 共用一個 MediaSession（車機播放器和 Android Auto 媒體服務都用它） */
        fun get(context: Context): MediaBridge =
            instance ?: synchronized(this) { instance ?: MediaBridge(context).also { instance = it } }
    }
}
