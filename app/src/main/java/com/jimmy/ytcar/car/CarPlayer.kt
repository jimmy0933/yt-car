package com.jimmy.ytcar.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.jimmy.ytcar.CarPlayerHandle
import com.jimmy.ytcar.CarSettings
import com.jimmy.ytcar.PlaybackController
import com.jimmy.ytcar.WebSetup
import org.json.JSONObject

/** 車機端播放器：已登入的 m.youtube.com 觀看頁面，用 CSS 把影片撐滿全螢幕，用 JS 控制。 */
@SuppressLint("SetJavaScriptEnabled")
class CarPlayer(private val context: Context) : CarPlayerHandle {
    val root = FrameLayout(context)
    private var web: WebView
    /** 網頁渲染程序掛掉後，這個 WebView 不能再用，要換一個新的 */
    private var webDead = false
    private val handler = Handler(Looper.getMainLooper())

    private var wantPlaying = true
    private var endedReported = false
    private var lastQuality = ""
    private var currentId: String? = null
    private var destroyed = false
    private val media = MediaBridge.get(context)

    private val tick = object : Runnable {
        override fun run() {
            if (destroyed) return
            if (currentId != null) js(tickJs(wantPlaying, CarSettings.fill, CarSettings.quality), ::onTick)
            handler.postDelayed(this, 1000)
        }
    }

    init {
        root.setBackgroundColor(Color.BLACK)
        web = createWeb()
        showIdle()
        handler.post(tick)
    }

    private fun createWeb(): WebView {
        val w = WebView(context)
        w.setBackgroundColor(Color.BLACK)
        WebSetup.apply(w)
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (currentId != null) PlaybackController.log("載入 ${url.take(48)}")
            }

            override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) PlaybackController.log("網頁錯誤 ${error.errorCode} ${error.description}")
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                // 回傳 true 代表我們自己處理，YtCar 不會跟著當掉；舊的 WebView 不能再用，換一個新的
                PlaybackController.log("網頁渲染程序結束（${if (detail.didCrash()) "當掉" else "被系統回收"}），重建播放器")
                if (view === web) {
                    webDead = true
                    handler.post { if (!destroyed) replaceWeb() }
                }
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (currentId != null) view.evaluateJavascript(tickJs(wantPlaying, CarSettings.fill, CarSettings.quality), null)
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            // 去掉 WebView 預設的灰色播放鍵縮圖
            override fun getDefaultVideoPoster(): Bitmap =
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        root.addView(w, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return w
    }

    private fun replaceWeb() {
        val old = web
        runCatching {
            root.removeView(old)
            old.destroy()
        }
        web = createWeb()
        webDead = false
        val id = currentId
        if (id != null) load(id, PlaybackController.state.value.position) else showIdle()
    }

    /** 執行 JS；WebView 已銷毀或渲染程序掛掉時略過，避免 YtCar 當掉 */
    private fun js(code: String, cb: ((String?) -> Unit)? = null) {
        if (destroyed || webDead) return
        runCatching { web.evaluateJavascript(code, cb?.let { f -> android.webkit.ValueCallback<String> { f(it) } }) }
    }

    private fun showIdle() {
        val html = """
            <html><body style="background:#000;color:#aaa;font-family:sans-serif;display:flex;
            align-items:center;justify-content:center;height:100vh;margin:0;font-size:5vh">
            <div style="text-align:center"><div style="font-size:12vh;color:#64B5F6">&#9654;</div>
            YtCar 已連線<br><span style="font-size:3.5vh">請在手機上選擇影片</span></div></body></html>
        """.trimIndent()
        if (destroyed || webDead) return
        web.loadDataWithBaseURL("https://m.youtube.com/", html, "text/html", "utf-8", null)
    }

    override fun load(id: String, startSec: Int) {
        currentId = id
        wantPlaying = true
        endedReported = false
        val t = if (startSec > 3) "&t=${startSec}s" else ""
        if (destroyed || webDead) return
        web.loadUrl("https://m.youtube.com/watch?v=$id$t")
    }

    override fun setWantPlaying(play: Boolean) {
        wantPlaying = play
        js(tickJs(play, CarSettings.fill, CarSettings.quality), ::onTick)
    }

    override fun seekBy(sec: Int) {
        js("(function(){var v=document.querySelector('video');if(v)v.currentTime=Math.max(0,v.currentTime+($sec));})()")
    }

    override fun seekTo(sec: Int) {
        js("(function(){var v=document.querySelector('video');if(v)v.currentTime=$sec;})()")
    }

    private fun onTick(result: String?) {
        if (destroyed || result == null || result == "null") return
        val o = runCatching { JSONObject(result) }.getOrNull() ?: return
        val title = o.optString("title").removeSuffix(" - YouTube").trim()
        PlaybackController.onStatus(
            o.optDouble("t", 0.0).toInt(),
            o.optDouble("d", 0.0).toInt(),
            o.optBoolean("p"),
            title,
        )
        media.update(PlaybackController.state.value)
        val q = o.optString("q")
        if (q.isNotEmpty() && q != "unknown" && q != lastQuality) {
            lastQuality = q
            PlaybackController.log("目前畫質 ${CarSettings.qualityLabel(q)}")
        }
        if (o.optBoolean("e") && !endedReported) {
            endedReported = true
            PlaybackController.onEnded()
        }
    }

    override fun loadedId(): String? = currentId

    override fun applySettings(qualityChanged: Boolean) {
        val id = currentId ?: return
        if (qualityChanged) {
            // 改回「自動」或換畫質：從目前位置重新載入最乾淨
            load(id, PlaybackController.state.value.position)
        } else {
            js(tickJs(wantPlaying, CarSettings.fill, CarSettings.quality), ::onTick)
        }
    }

    /** 車機畫面進入背景（例如切去導航）：只暫停，保留 WebView，切回來直接接著播，不重建 */
    fun hide() {
        wantPlaying = false
        runCatching {
            web.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause();})", null)
            web.onPause()
        }
    }

    fun show() {
        runCatching { web.onResume() }
    }

    override fun stopAndDestroy() {
        stopPlayback()
        destroy()
    }

    /** 離開車機畫面前先暫停影片並載入空白頁，確保聲音一定停掉 */
    fun stopPlayback() {
        wantPlaying = false
        runCatching {
            web.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause();})", null)
            web.onPause()
            web.loadUrl("about:blank")
        }
    }

    fun destroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        runCatching {
            web.stopLoading()
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.removeAllViews()
            web.destroy()
        }
    }

    companion object {
        // 隱藏 YouTube 手機版的頂列與其他內容，只留下全螢幕播放器
        private const val CSS = """
html,body{background:#000!important;overflow:hidden!important}
ytm-mobile-topbar-renderer,header,#header-bar,.mobile-topbar-header,ytm-pivot-bar-renderer,
ytm-single-column-watch-next-results-renderer,ytm-item-section-renderer,.watch-below-the-player,
ytm-engagement-panel,bottom-sheet-container,.ytp-unmute,.ytp-unmute-inner,.ytp-unmute-animated,.ytp-unmute-text,ytm-consent-bump-v2-renderer{display:none!important}
#player-container-id,#player-container,.player-container,#player,#movie_player,.html5-video-player{
position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;
max-height:none!important;margin:0!important;padding:0!important;z-index:2147483646!important;background:#000!important}
.html5-video-container{width:100%!important;height:100%!important}
video{position:absolute!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;object-fit:contain!important}
"""
        private val CSS_JS: String = JSONObject.quote(CSS)

        private const val QUALITY_ORDER = "['hd2160','hd1440','hd1080','hd720','large','medium','small','tiny']"

        fun tickJs(want: Boolean, fill: Boolean, quality: String): String = """
(function(want,fill,q){
  if(!document.getElementById('ytcar-css')){var s=document.createElement('style');s.id='ytcar-css';
    s.textContent=$CSS_JS;(document.head||document.documentElement).appendChild(s);}
  var v=document.querySelector('video'); if(!v) return null;
  v.style.setProperty('object-fit', fill?'cover':'contain', 'important');
  var mp=document.getElementById('movie_player');
  if(want && mp){ try{ if(mp.isMuted&&mp.isMuted()) mp.unMute(); if(mp.getVolume&&mp.getVolume()<100) mp.setVolume(100); }catch(e){} }
  var cur='';
  try{
    if(mp&&mp.getPlaybackQuality) cur=mp.getPlaybackQuality();
    if(q!=='auto'&&mp&&mp.getAvailableQualityLevels){
      var av=mp.getAvailableQualityLevels()||[]; var order=$QUALITY_ORDER; var target=null;
      for(var i=order.indexOf(q);i>=0&&i<order.length;i++){ if(av.indexOf(order[i])>=0){target=order[i];break;} }
      var vid=(mp.getVideoData&&mp.getVideoData().video_id)||'';
      var key=vid+'|'+target;
      if(target&&cur!==target&&window.__ytcarQ!==key){
        window.__ytcarQ=key;
        if(mp.setPlaybackQualityRange) mp.setPlaybackQualityRange(target,target);
        if(mp.setPlaybackQuality) mp.setPlaybackQuality(target);
      }
    }
  }catch(e){}
  if(want && v.muted){ v.muted=false; }
  if(want && v.paused && !v.ended){ v.muted=false; var p=v.play(); if(p&&p.catch)p.catch(function(){}); }
  if(!want && !v.paused) v.pause();
  return {t:v.currentTime||0,d:v.duration||0,p:!v.paused,e:v.ended,q:cur,title:document.title||''};
})($want,$fill,'$quality')
"""
    }
}
