package com.jimmy.ytcar

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/**
 * 手機端 = 遙控器。上半部是已登入的 YouTube，點影片時會攔截下來送到車機播放；
 * 下半部是遙控列。
 */
class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var title: TextView
    private lateinit var seek: SeekBar
    private lateinit var timePos: TextView
    private lateinit var timeDur: TextView
    private lateinit var statusDot: android.view.View
    private lateinit var btnPlay: ImageButton
    private val main = Handler(Looper.getMainLooper())
    private val installBlocked by lazy { InstallSource.blocked(this) }
    private var dragging = false
    private var lastHandled: Pair<String, Long>? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        web = findViewById(R.id.web)
        status = findViewById(R.id.status)
        title = findViewById(R.id.title)
        seek = findViewById(R.id.seek)
        timePos = findViewById(R.id.timePos)
        timeDur = findViewById(R.id.timeDur)
        statusDot = findViewById(R.id.statusDot)
        btnPlay = findViewById(R.id.btnPlay)

        WebSetup.apply(web)
        web.webViewClient = object : WebViewClient() {
            // m.youtube.com 是 SPA，點影片時走 history.pushState，從這裡攔得到
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                onPhoneUrl(url)
            }

            // 手機端網頁渲染程序掛掉：重開畫面，不讓整個 YtCar 當掉
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                PlaybackController.log("手機端網頁程序結束，重新整理")
                recreate()
                return true
            }
        }
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(HOME)

        findViewById<ImageButton>(R.id.btnHome).setOnClickListener { web.loadUrl(HOME) }
        btnPlay.setOnClickListener { PlaybackController.togglePlay() }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) timePos.text = fmt(p)
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) {
                dragging = false
                PlaybackController.seekTo(sb.progress)
            }
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlaybackController.state.collect(::render)
            }
        }

        // 畫面重建或從「最近使用」打開時，系統會重送同一個分享，不能再播一次
        val replayed = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !replayed) handleShareIntent(intent)
        if (savedInstanceState == null) askBatteryExemption()
    }

    /** 手機在背景時可能被省電機制停掉 YtCar（車機上就會消失），請使用者把 YtCar 排除在電池最佳化之外 */
    private fun askBatteryExemption() {
        if (Battery.exempt(this)) return
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (prefs.getBoolean("batteryNoAsk", false)) return
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("允許 YtCar 在背景執行")
            .setMessage("切去導航時 YtCar 會在背景，手機省電機制可能把它停掉，車機上的 YtCar 就會消失。建議允許 YtCar 不受電池最佳化限制。")
            .setPositiveButton("允許") { _, _ -> Battery.requestExemption(this) }
            .setNegativeButton("稍後", null)
            .setNeutralButton("不要再問") { _, _ -> prefs.edit().putBoolean("batteryNoAsk", true).apply() }
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        runCatching { web.saveState(outState) }
    }

    override fun onDestroy() {
        // 不銷毀的話，關掉畫面後手機上的影片可能還在背景出聲，也會一直占記憶體
        main.removeCallbacksAndMessages(null)
        runCatching {
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val id = YouTubeUrls.videoIdFromSharedText(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (id == null) { toast("分享內容中找不到 YouTube 影片"); return }
        sendToCar(id)
    }

    private fun onPhoneUrl(url: String) {
        val id = YouTubeUrls.videoId(url) ?: return
        val now = System.currentTimeMillis()
        lastHandled?.let { (lastId, at) -> if (lastId == id && now - at < 2000) return }
        lastHandled = id to now
        if (!PlaybackController.state.value.carConnected) return // 車機沒連線 → 就在手機上正常播放

        pausePhoneVideo()
        if (web.canGoBack()) web.goBack()
        sendToCar(id)
    }

    private fun sendToCar(id: String) {
        val s = PlaybackController.state.value
        PlaybackController.playNow(id)
        toast(
            when {
                s.surfaceReady -> "▶ 已在車機播放"
                s.carConnected -> "已送到車機，開啟車機上的 YtCar 後開始播放"
                else -> "車機未連線，已記住這部，在車機開啟 YtCar 後播放"
            }
        )
    }

    private fun pausePhoneVideo() {
        val js = "document.querySelectorAll('video').forEach(function(v){v.muted=true;v.pause();})"
        listOf(0L, 400L, 1200L, 2500L).forEach { d -> main.postDelayed({ web.evaluateJavascript(js, null) }, d) }
    }

    private fun render(s: PlayerState) {
        val (color, text) = when {
            s.carConnected && s.surfaceReady -> R.color.ok to "車機已連線"
            s.carConnected -> R.color.warn to "YtCar 在車機背景，切回 YtCar 後開始播"
            installBlocked -> R.color.warn to "安裝來源不對，實車可能看不到 YtCar（請用 UnknownAuto 安裝）"
            else -> R.color.off to "車機未連線・在 Android Auto 開啟 YtCar"
        }
        status.text = text
        statusDot.backgroundTintList = android.content.res.ColorStateList.valueOf(
            androidx.core.content.ContextCompat.getColor(this, color)
        )
        title.text = if (s.videoId == null) "尚未播放" else s.title.ifBlank { "載入中…" }
        btnPlay.setImageResource(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play)
        btnPlay.isEnabled = s.surfaceReady
        btnPlay.alpha = if (s.surfaceReady) 1f else 0.4f
        seek.isEnabled = s.surfaceReady
        seek.max = maxOf(s.duration, 1)
        timeDur.text = fmt(s.duration)
        if (!dragging) {
            seek.progress = s.position
            timePos.text = fmt(s.position)
        }
    }

    private fun fmt(sec: Int): String {
        val h = sec / 3600
        val m = sec % 3600 / 60
        val ss = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val HOME = "https://m.youtube.com/"
    }
}
