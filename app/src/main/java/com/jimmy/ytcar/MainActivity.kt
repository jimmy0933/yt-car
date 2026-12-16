package com.jimmy.ytcar

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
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
    private lateinit var time: TextView
    private val main = Handler(Looper.getMainLooper())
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
        time = findViewById(R.id.time)

        WebSetup.apply(web)
        web.webViewClient = object : WebViewClient() {
            // m.youtube.com 是 SPA，點影片時走 history.pushState，從這裡攔得到
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                onPhoneUrl(url)
            }
        }
        if (savedInstanceState == null) web.loadUrl(HOME) else web.restoreState(savedInstanceState)

        findViewById<Button>(R.id.btnHome).setOnClickListener { web.loadUrl(HOME) }
        findViewById<Button>(R.id.btnPlay).setOnClickListener { PlaybackController.togglePlay() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { showSettings() }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) time.text = "${fmt(p)} / ${fmt(sb.max)}"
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

        handleShareIntent(intent)
        if (savedInstanceState == null) askBatteryExemption()
    }

    private fun batteryExempt(): Boolean =
        getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true

    /** 手機在背景時可能被省電機制停掉 YtCar（車機上就會消失），請使用者把 YtCar 排除在電池最佳化之外 */
    private fun askBatteryExemption() {
        if (batteryExempt()) return
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (prefs.getBoolean("batteryNoAsk", false)) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("允許 YtCar 在背景執行")
            .setMessage("切去導航時 YtCar 會在背景，手機省電機制可能把它停掉，車機上的 YtCar 就會消失。建議允許 YtCar 不受電池最佳化限制。")
            .setPositiveButton("允許") { _, _ -> requestBatteryExemption() }
            .setNegativeButton("稍後", null)
            .setNeutralButton("不要再問") { _, _ -> prefs.edit().putBoolean("batteryNoAsk", true).apply() }
            .show()
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        val req = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(android.net.Uri.parse("package:$packageName"))
        runCatching { startActivity(req) }.onFailure {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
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
        if (!s.carConnected) {
            toast("車機未連線：請先在 Android Auto 中開啟 YtCar")
            return
        }
        PlaybackController.playNow(id)
        toast(if (s.surfaceReady) "▶ 已在車機播放" else "已送到車機，開啟車機上的 YtCar 後開始播放")
    }

    private fun pausePhoneVideo() {
        val js = "document.querySelectorAll('video').forEach(function(v){v.muted=true;v.pause();})"
        listOf(0L, 400L, 1200L, 2500L).forEach { d -> main.postDelayed({ web.evaluateJavascript(js, null) }, d) }
    }

    private fun render(s: PlayerState) {
        status.text = if (s.carConnected && s.surfaceReady) "🚗 車機已連線"
        else if (s.carConnected) "🚗 車機已連線，但 YtCar 畫面不在前景（在車機開啟 YtCar 後會從選好的影片開始播）"
        else "🚗 車機未連線（在 Android Auto 開啟 YtCar 後，點影片就會送到車機）"
        title.text = if (s.videoId == null) "尚未播放" else (if (s.playing) "▶ " else "⏸ ") + s.title
        seek.max = maxOf(s.duration, 1)
        if (!dragging) {
            seek.progress = s.position
            time.text = "${fmt(s.position)} / ${fmt(s.duration)}"
        }
    }

    /** ⚙ 設定／診斷：版本、當掉紀錄、程序結束紀錄、最近車機事件 */
    private fun diagText(): String {
        val s = PlaybackController.state.value
        val crash = YtCarApp.lastCrash(this)?.let { "\n\n⚠ 上次當掉：\n$it" } ?: ""
        val exit = YtCarApp.lastExit(this)?.let { "\n\n⚑ 程序結束紀錄：\n$it" } ?: ""
        val events = if (s.events.isEmpty()) "尚無車機事件" else s.events.joinToString("\n")
        val battery = if (batteryExempt()) "電池最佳化：已排除 ✓" else "電池最佳化：⚠ 未排除（可能被系統停掉）"
        return "YtCar v${BuildConfig.VERSION_NAME}\n$battery$crash$exit\n\n最近事件：\n$events"
    }

    private fun showSettings() {
        val diag = diagText()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
        }

        // 車機畫質
        box.addView(TextView(this).apply { text = "車機畫質"; textSize = 14f; setTypeface(typeface, android.graphics.Typeface.BOLD) })
        val group = android.widget.RadioGroup(this).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
        CarSettings.QUALITIES.forEachIndexed { i, (label, code) ->
            group.addView(android.widget.RadioButton(this).apply {
                id = 1000 + i
                text = label
                isChecked = code == CarSettings.quality
            })
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            val code = CarSettings.QUALITIES.getOrNull(checkedId - 1000)?.second ?: return@setOnCheckedChangeListener
            if (code != CarSettings.quality) {
                CarSettings.quality = code
                PlaybackController.settingsChanged(qualityChanged = true)
            }
        }
        box.addView(group)

        // 填滿畫面
        box.addView(androidx.appcompat.widget.SwitchCompat(this).apply {
            text = "填滿畫面（去掉左右黑邊，上下會裁掉一點）"
            isChecked = CarSettings.fill
            setPadding(0, pad / 2, 0, pad / 2)
            setOnCheckedChangeListener { _, on ->
                CarSettings.fill = on
                PlaybackController.settingsChanged(qualityChanged = false)
            }
        })

        box.addView(TextView(this).apply {
            text = diag
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(0, pad / 2, 0, 0)
        })
        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("⚙ 設定／診斷")
            .setView(scroll)
            .apply {
                // 還沒排除電池最佳化時，主按鈕直接帶去設定
                if (batteryExempt()) setPositiveButton("關閉", null)
                else setPositiveButton("允許背景執行") { _, _ -> requestBatteryExemption() }
            }
            .setNeutralButton("複製") { _, _ ->
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("YtCar 診斷", diag))
                toast("已複製診斷資料")
            }
            .setNegativeButton("清除紀錄") { _, _ ->
                YtCarApp.clearDiag(this)
                PlaybackController.clearLog()
                toast("已清除紀錄")
            }
            .show()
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
