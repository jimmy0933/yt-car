package com.jimmy.ytcar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class PlayerState(
    /** 車機連線中（Android Auto 的 YtCar Screen 還在，不論是否在前景） */
    val carConnected: Boolean = false,
    /** YtCar 的車機畫面目前在前景、播放器已建立 */
    val surfaceReady: Boolean = false,
    val videoId: String? = null,
    val title: String = "",
    val position: Int = 0,
    val duration: Int = 0,
    val playing: Boolean = false,
    /** 診斷用：最近的車機事件 */
    val events: List<String> = emptyList(),
)

/** 車機播放器需要提供給 Controller 的操作 */
interface CarPlayerHandle {
    fun load(id: String, startSec: Int)
    fun setWantPlaying(play: Boolean)
    fun seekBy(sec: Int)
    fun seekTo(sec: Int)
    fun stopAndDestroy()
    /** 播放器目前載入的影片 */
    fun loadedId(): String?
    /** 手機改了畫質／填滿設定 */
    fun applySettings(qualityChanged: Boolean)
}

/** 手機端（遙控）與車機端（播放）共用的單一狀態來源，全部在主執行緒呼叫。 */
object PlaybackController {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private var player: CarPlayerHandle? = null
    private var prefs: android.content.SharedPreferences? = null
    /** YtCar 在車機背景時選了影片：切回來要從頭載入（即使跟原本是同一部） */
    private var reload = false
    private const val KEEP = 60

    /** 從上次程序留下的事件紀錄接著記（程序被系統殺掉也看得到之前發生什麼事） */
    fun init(context: android.content.Context) {
        val p = context.getSharedPreferences("events", android.content.Context.MODE_PRIVATE)
        prefs = p
        val old = p.getString("log", null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        _state.update { it.copy(events = old.takeLast(KEEP)) }
        // 導航途中 YtCar 被系統收掉再開：接回剛才那部。隔太久就不接，免得一上車就播舊影片
        val id = p.getString("lastId", null)
        val age = System.currentTimeMillis() - p.getLong("lastAt", 0L)
        if (id != null && age in 0..RESUME_MS) {
            _state.update {
                it.copy(videoId = id, title = p.getString("lastTitle", "") ?: "", position = p.getInt("lastPos", 0))
            }
        }
    }

    private const val RESUME_MS = 2 * 60 * 60 * 1000L
    private var savedAt = 0L

    private fun saveLast() {
        val s = _state.value
        savedAt = android.os.SystemClock.elapsedRealtime()
        prefs?.edit()?.putString("lastId", s.videoId)?.putString("lastTitle", s.title)
            ?.putInt("lastPos", s.position)?.putLong("lastAt", System.currentTimeMillis())?.apply()
    }

    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("MM/dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _state.update { it.copy(events = (it.events + "$t $msg").takeLast(KEEP)) }
        prefs?.edit()?.putString("log", _state.value.events.joinToString("\n"))?.apply()
    }

    fun clearLog() {
        _state.update { it.copy(events = emptyList()) }
        prefs?.edit()?.remove("log")?.apply()
    }

    /** 當掉前用：同步寫入 */
    fun logSync(msg: String) {
        log(msg)
        prefs?.edit()?.putString("log", _state.value.events.joinToString("\n"))?.commit()
    }

    fun attach(p: CarPlayerHandle) {
        val old = player
        if (old != null && old !== p) {
            log("清掉舊播放器")
            old.stopAndDestroy()
        }
        player = p
        _state.update { it.copy(carConnected = true, surfaceReady = true) }
        val s = _state.value
        val id = s.videoId
        if (id != null && (reload || id != p.loadedId())) {
            log("播放器就緒，載入 $id")
            p.load(id, s.position)
        } else if (id != null) {
            log("播放器恢復") // 離開前在播就繼續播，離開前是暫停就維持暫停
        } else {
            log("播放器就緒（尚未選片）")
        }
        reload = false
    }

    fun detach(p: CarPlayerHandle) {
        if (player === p) {
            player = null
            _state.update { it.copy(surfaceReady = false, playing = false) }
            if (_state.value.videoId != null) saveLast()
        }
    }

    fun setCarSession(active: Boolean) {
        _state.update { it.copy(carConnected = active, surfaceReady = if (active) it.surfaceReady else false) }
    }

    fun playNow(id: String, title: String = "") {
        _state.update { it.copy(videoId = id, title = title, position = 0, duration = 0) }
        val p = player
        if (p != null) p.load(id, 0) else reload = true
        saveLast()
    }

    /** 車機自己換了影片（自動播放下一部，或在車機上點的） */
    fun onVideoChanged(id: String) {
        log("車機換到影片 $id")
        _state.update { it.copy(videoId = id, position = 0, duration = 0) }
    }

    fun settingsChanged(qualityChanged: Boolean) {
        log("設定：畫質 ${CarSettings.qualityLabel()}、${if (CarSettings.fill) "填滿" else "完整"}")
        player?.applySettings(qualityChanged)
    }

    fun togglePlay() { player?.setWantPlaying(!_state.value.playing) }
    fun setWantPlaying(play: Boolean) { player?.setWantPlaying(play) }
    fun seekBy(sec: Int) { player?.seekBy(sec) }
    fun seekTo(sec: Int) { player?.seekTo(sec) }

    /** 車機端每秒回報一次 */
    fun onStatus(position: Int, duration: Int, playing: Boolean, title: String) {
        _state.update {
            it.copy(
                position = position,
                duration = duration,
                playing = playing,
                title = title.ifBlank { it.title },
            )
        }
        if (playing && android.os.SystemClock.elapsedRealtime() - savedAt > 10_000) saveLast()
    }

    /** 播放器放棄播放（網頁一直當掉） */
    fun onStopped() { _state.update { it.copy(playing = false) } }

    /** 影片播完：目前不做事（YouTube 自己的自動播放會接下一部） */
    fun onEnded() {}
}
