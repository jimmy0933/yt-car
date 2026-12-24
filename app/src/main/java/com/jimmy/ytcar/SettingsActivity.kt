package com.jimmy.ytcar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 設定：車機畫質、填滿畫面、背景執行（電池最佳化）、診斷 */
class SettingsActivity : AppCompatActivity() {
    private val qualityButtons = mapOf(
        R.id.q_auto to "auto",
        R.id.q_1080 to "hd1080",
        R.id.q_720 to "hd720",
        R.id.q_480 to "large",
    )

    private lateinit var batteryDot: View
    private lateinit var batteryText: TextView
    private lateinit var btnBattery: MaterialButton
    private lateinit var diagText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        // 畫質
        val group = findViewById<MaterialButtonToggleGroup>(R.id.qualityGroup)
        qualityButtons.entries.firstOrNull { it.value == CarSettings.quality }?.let { group.check(it.key) }
        group.addOnButtonCheckedListener { _, id, checked ->
            val code = qualityButtons[id] ?: return@addOnButtonCheckedListener
            if (checked && code != CarSettings.quality) {
                CarSettings.quality = code
                PlaybackController.settingsChanged(qualityChanged = true)
            }
        }

        // 填滿畫面
        findViewById<MaterialSwitch>(R.id.fillSwitch).apply {
            isChecked = CarSettings.fill
            setOnCheckedChangeListener { _, on ->
                CarSettings.fill = on
                PlaybackController.settingsChanged(qualityChanged = false)
            }
        }

        // 背景執行
        batteryDot = findViewById(R.id.batteryDot)
        batteryText = findViewById(R.id.batteryText)
        btnBattery = findViewById(R.id.btnBattery)
        btnBattery.setOnClickListener { Battery.requestExemption(this) }

        // 診斷
        findViewById<TextView>(R.id.versionText).text = "YtCar v${BuildConfig.VERSION_NAME}"
        diagText = findViewById(R.id.diagText)
        findViewById<MaterialButton>(R.id.btnCopy).setOnClickListener {
            val text = "YtCar v${BuildConfig.VERSION_NAME}\n${batteryText.text}\n\n${diagText.text}"
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("YtCar 診斷", text))
            toast("已複製診斷資料")
        }
        findViewById<MaterialButton>(R.id.btnClear).setOnClickListener {
            YtCarApp.clearDiag(this)
            PlaybackController.clearLog()
            renderDiag()
            toast("已清除紀錄")
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 只在事件有變時更新；播放中每秒重畫會讓選取的文字一直跳掉
                PlaybackController.state.map { it.events }.distinctUntilChanged().collect { renderDiag() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderBattery() // 從系統設定回來時更新
    }

    private fun renderBattery() {
        val ok = Battery.exempt(this)
        batteryText.text = if (ok) "已允許在背景執行" else "可能被省電機制停掉"
        batteryDot.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (ok) R.color.ok else R.color.warn)
        )
        btnBattery.visibility = if (ok) View.GONE else View.VISIBLE
    }

    private fun renderDiag() {
        val s = PlaybackController.state.value
        val parts = mutableListOf(InstallSource.describe(this))
        YtCarApp.lastCrash(this)?.let { parts += "⚠ 上次當掉\n$it" }
        YtCarApp.lastExit(this)?.let { parts += "⚑ 程序結束紀錄\n$it" }
        parts += "最近事件\n" + (if (s.events.isEmpty()) "（無）" else s.events.joinToString("\n"))
        diagText.text = parts.joinToString("\n\n")
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
