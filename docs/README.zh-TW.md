# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | **繁體中文** | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Simeji Clean 是一個 Xposed 模組，用於隱藏開啟鍵盤時自動跳出的活動彈窗（例如轉換調查小遊戲），並隱藏 Simeji 在 Google Play 商店搜尋列中顯示的廣告面板。

一般按鍵、主題皮膚、候選詞以及手動開啟的表情符號、貼圖與顏文字面板皆可照常使用。

Android 12 以上（`minSdk 31`）· 目標 Android 16（`targetSdk 36`）· `arm64-v8a`

## 功能特色

- 透過 **隱藏廣告與活動** 開關切換過濾狀態。設定由 Vector 儲存，即使關閉 Simeji Clean 也會自動套用於 Simeji。
- **在私密輸入及其他使用者環境中暫停學習** — 預設開啟，可與廣告過濾分別設定。 在要求停用學習的輸入欄位及使用者 0 以外的設定檔（如安全資料夾和工作設定檔）中，暫停學習、儲存歷程記錄和雲端轉換。仍可使用裝置上的轉換功能。
- 狀態卡片以圖示與訊息顯示模組就緒、廣告已攔截、Hook 未確認、不支援的版本或崩潰保護已啟動等狀態。
- **重新載入 Simeji** 按鈕只會重新啟動 Simeji：若目前使用中的鍵盤為 Simeji，重啟後會自動切回 Simeji；若使用其他鍵盤則維持原本選擇。
- 所有畫面統一採用 Material 3 配色並跟隨系統淺色／深色模式。在支援的裝置上開啟應用程式內的 **Material You** 可依據桌布套用動態配色；關閉或裝置不支援時則使用預設藍色主題。
- 全螢幕 **開放原始碼授權** 畫面（`LicensesActivity`）彙整本應用程式的 MIT License 以及內含與參考函式庫的完整授權條款，支援依名稱、授權或 ID 搜尋並複製全文與歸屬資訊。

## 支援語言

應用程式介面與 README 均支援 **10 種語言**：

- 日語、英語、韓語、簡體中文、繁體中文、俄語、葡萄牙語（巴西）、印尼語、土耳其語、西班牙語

預設跟隨系統語言。在 Android 13 以上版本支援系統**應用程式語言**設定（`localeConfig`），亦可直接從應用程式內開啟語言設定畫面。

## 系統需求

- 執行 Android 12 以上（`minSdk 31`，目標 Android 16 / `targetSdk 36`）的 64 位元 Arm 裝置（`arm64-v8a`）。
- 支援 modern libxposed API 102 的框架（例如 Vector）。不支援 legacy API 82。
- Simeji（`com.adamrocker.android.input.simeji`）。實機分析基準為 23.7（`versionCode 968`），[初期實機測試紀錄](testing.md)為 23.6.1（`versionCode 966`）。

僅在一般未 root 的裝置上安裝 APK 無法運作。Simeji Clean 啟動時請求的 root 權限（`su`）僅供重新載入按鈕使用，即使拒絕授權，設定與 Hook 仍可正常運作。

## 安裝方式

1. 從 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) 安裝已簽章的發行版 APK，並**先開啟一次 Simeji Clean**。
2. 在 Vector 中啟用 Simeji Clean，作用域**僅勾選 Simeji**。無需加入 Play 商店、SystemUI、Android 系統或其他輸入目標應用程式。
3. 重新載入 Simeji 並開啟 Play 商店搜尋列。無需重新啟動或軟重啟裝置。
4. 檢視 Simeji Clean 狀態卡片，並確認鍵盤上方不再出現白色廣告面板。

初次安裝或更新後，開啟 Simeji Clean 即可向 Simeji 中執行的模組要求最新狀態，無須叫出鍵盤。

## 從 v0.2.0 移轉

自 v0.2.1 起應用程式 ID 恢復為與 v0.1 系列相同的 `net.ryuya_dev.simejiclean`，會與 v0.2.0 視為不同應用程式並存，因此需要重新設定：

1. 在 Vector 中停用 v0.2.0（`dev.ryuya.simejiclean`）。
2. 安裝並開啟新版 APK，在 Vector 中啟用新版並僅將 Simeji 加入作用域。
3. 重新載入 Simeji，確認新版運作正常後再解除安裝舊版。

## 停用與復原

若要停用這兩項功能，請關閉兩個開關。也可以在 Vector 中停用模組並重新載入 Simeji。本模組不會修改系統分割區、Simeji APK 或既有廣告設定。

崩潰保護（`StartupGuard`）會比對上次啟動時間、程序、結束原因與重要性，以判定 Hook 初始化或執行期間發生的 Java／原生崩潰。短時間內連續發生 3 次符合條件的崩潰後，下次啟動會自動暫停 Hook。一般強制停止與已妥善處理的不支援探測失敗不計入次數。此保護無法保證防止所有系統層級的開機循環。

更新 Simeji Clean 或 Simeji 會自動重設崩潰保護。若要手動恢復，請在應用程式中點擊 **解除崩潰保護** 並重新載入 Simeji。

## 相容性、限制與隱私

- **動態分析** — `PopupDiscovery` 使用 dexlib2（`org.smali:dexlib2:2.5.2`）分析 Simeji APK，依據版面參照、型別、程式特徵與呼叫關係定位 Hook 目標。同一版 APK 會重用快取，更新後自動重新分析。
- **相容性** — 讀取設定並安裝掛鉤後，保護才會生效。若 Simeji 更新後無法辨識符號歷程記錄或雲端轉換等選用目標，對應功能會維持原本的行為。
- **啟動行為** — `ConfigStorage` 設定與狀態、`PopupDiscovery` 快取與 `StartupGuard` 保護狀態皆儲存於裝置加密（DE）儲存空間，重新開機後首次解鎖前（Direct Boot）也能使用。
- **目標程序** — Hook 僅套用於 Simeji 鍵盤（IME）主程序，非 IME 輔助程序與無關套件會立即分離。
- **隱私保護** — 以套件名稱辨識 Play 商店，並以 IME 旗標與使用者資訊判斷私密輸入。不記錄輸入內容或候選字詞。模組會略過支援的雲端轉換要求，不會封鎖所有網路流量，也不要求網路權限。

## 開發與授權

**0.2.19** (`versionCode 27`) — 修正了叫出鍵盤前一直顯示掛鉤狀態未確認的問題。

發行版 APK 僅針對 `arm64-v8a` ABI 並以 R8 縮減程式碼與資源；透過 `localeFilters` 僅保留支援的 10 種語系（`en`、`ja`、`ko`、`b+zh+Hans`、`b+zh+Hant`、`ru`、`pt-rBR`、`in`、`tr`、`es`）並移除多餘中繼資料，降低 APK 體積與 Simeji 程序內的 DEX 記憶體占用。

本應用程式依 [MIT License](../LICENSE) 釋出。儲存庫不含簽章金鑰與第三方 APK。

[開發與分析](development.md) · [建置環境](build-environment.md) · [簽章發行打包](releasing.md)

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
