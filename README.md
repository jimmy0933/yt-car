# YtCar — 透過 Android Auto 在車機上播放 YouTube（自用）

在手機上選片，車機只負責全螢幕播放。手機端使用已登入的 YouTube，所以訂閱、播放清單、Premium 免廣告都能用。

## 安裝

> 套件名稱自 v0.1.28 起改為 `com.jimmy.carvideo`。從舊版升級要先解除安裝舊版。

1. 到 [Releases](../../releases/latest) 下載最新的 `YtCar-*.apk`，**用 UnknownAuto 安裝**（見下面「實車看不到 YtCar」）；只在 DHU 測試的話，用檔案管理員安裝即可。
2. **開啟 Android Auto 開發者模式**：手機設定 → Android Auto → 往下捲，連續點「版本」10 次 → 確定。
3. 右上角「⋮」→ 開發人員設定 → 勾選 **「未知來源」**。
4. 開啟 YtCar → 點右上角頭像登入 Google 帳號（只需要登入一次）。
5. 手機連上車子 → 車機的 App 列表會出現 **YtCar** → 開啟。

## 使用

- 在手機的 YtCar 裡點任何一部影片 → 影片會送到車機播放，手機不會播。
- 也可以在**官方 YouTube App** 按「分享」→ 選 YtCar，直接送到車機播放。
- 方向盤／車機的媒體鍵會控制 YtCar：播放暫停；上一首／下一首 = 倒退／快轉 10 秒。
- 播放中切去 Google 導航，影片會暫停；切回 YtCar 會接著播。在導航畫面時點的影片，切回來才開始播。
- 遙控列右邊的 ⚙：車機畫質（自動／1080p／720p／480p，預設 720p）、填滿畫面（去掉左右黑邊，預設開），以及診斷資訊（版本、電池最佳化狀態、當掉／程序結束紀錄、最近車機事件），可「複製」貼給開發者，或「清除紀錄」。

## 三星手機注意

三星的省電機制可能在 YtCar 退到背景（例如切去導航）時把它停掉，車機上的 YtCar 就會消失。請：

1. 第一次開啟 YtCar 時按「允許」排除電池最佳化（或在 ⚙ 裡按「允許背景執行」）。
2. 設定 → 電池 → 背景使用限制 → 把 YtCar 加到「永不睡眠的應用程式」。

## 實車看不到 YtCar（只剩「YtCar 媒體控制」）

Android Auto 接實車時會檢查 App 的安裝來源，不是 Google Play 安裝的投影類 App 會被藏起來；接 DHU 時不檢查，所以 DHU 正常不代表實車正常。「不明的來源」管不到這一項。（根據社群分析，非官方文件。）

1. 在手機安裝並啟動 [Shizuku](https://shizuku.rikka.app/)（用無線偵錯；手機重開機後要重新啟動）。
2. 安裝 [UnknownAuto](https://github.com/GitMag/UnknownAuto)，用它開啟 `YtCar-*.apk` 並按 Install。
3. 開 YtCar → ⚙ → 診斷，第一行顯示「✓ 安裝來源：Google Play」再接車。

**之後每次更新都要用 UnknownAuto 安裝**，用其他方式更新會把安裝來源蓋掉，YtCar 又會消失。


## 測試（DHU，電腦模擬車機）

1. 手機 Android Auto 設定 →「⋮」→「啟動資訊娛樂主機伺服器」。
2. 電腦：`adb forward tcp:5277 tcp:5277`
3. 執行 `%LOCALAPPDATA%\Android\Sdk\extras\google\auto\desktop-head-unit.exe`
4. 看紀錄：`adb logcat -s YtCar AndroidRuntime`

## 技術概要

- 車機端用非官方 Android Auto SDK（`com.github.martoreto:aauto-sdk:v4.7`，修正過資源檔後放在 `app/libs`）的 `CarActivityService` / `CarActivity`，以「投影類」App 出現在車機上（與 Fermata Auto 相同機制）。需要勾選「不明的來源」，實車另外會檢查安裝來源。車機畫面就是一般的 Android View：全螢幕 WebView（m.youtube.com），直接接收觸控。
- 切去別的 App（例如導航）時暫停影片、保留 WebView；切回來接著播。
- 這個 SDK 需要舊版 support library（`com.android.support:*:25.4.0`），套件名稱與 AndroidX 不同，可以並存。
- 手機端和車機端在同一個 process 裡，共用 WebView 的 Cookie（登入狀態）以及 `PlaybackController` 的狀態。
- 每次 push 到 `main`，GitHub Actions 就會自動建置並發布 Release。版本號 = `0.1.<run number>`。
- 簽章金鑰放在 GitHub Secrets（`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`），不放在 repo 裡。
- Releases 只保留最新一版，舊版本和舊 tag 會自動刪除。
