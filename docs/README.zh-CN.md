# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | **简体中文** | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Simeji Clean 是一个 Xposed 模块，用于隐藏打开键盘时自动弹出的推广活动弹窗（例如转换调查小游戏），并隐藏 Simeji 在 Google Play 商店搜索栏中显示的广告面板。

常规按键、皮肤、候选词以及手动打开的 Emoji、贴纸和颜文字面板均可正常使用。

Android 12 及以上（`minSdk 31`）· 目标 Android 16（`targetSdk 36`）· `arm64-v8a`

## 功能特性

- 通过 **隐藏广告和活动** 开关即可启用或关闭过滤。设置由 Vector 保存，即使关闭 Simeji Clean 也会自动生效于 Simeji。
- **在隐私输入和其他用户下暂停学习** — 默认开启，可独立于广告过滤设置。 在要求禁止学习的输入框和用户 0 以外的配置文件（如安全文件夹和工作资料）中，暂停学习、历史记录写入和云端转换。仍可使用本地转换。
- 状态卡片通过图标与提示信息展示模块就绪、广告已拦截、Hook 未确认、Simeji 版本不兼容或崩溃保护已触发等状态。
- **重新加载 Simeji** 按钮仅重启 Simeji 本身：若当前输入法为 Simeji，重启后会自动切回 Simeji；若使用其他输入法，则保持原选择不变。
- 全部界面统一采用 Material 3 配色并跟随系统浅色/深色模式。在支持的设备上开启应用内的 **Material You** 可根据壁纸应用动态取色；关闭或设备不支持时使用默认蓝色主题。
- 全屏 **开源许可证** 页面（`LicensesActivity`）集中展示本应用的 MIT License 以及所有打包和引用库的完整许可证文本，支持按名称、许可证或 ID 搜索并复制全文与归属信息。

## 支持语言

应用界面与 README 均支持 **10 种语言**：

- 日语、英语、韩语、简体中文、繁体中文、俄语、葡萄牙语（巴西）、印度尼西亚语、土耳其语、西班牙语

默认跟随系统语言。在 Android 13 及以上版本中支持系统**应用语言**设置（`localeConfig`），并可直接从应用内打开语言设置页面。

## 环境要求

- 运行 Android 12 及以上（`minSdk 31`，目标 Android 16 / `targetSdk 36`）的 64 位 Arm 设备（`arm64-v8a`）。
- 支持 modern libxposed API 102 的框架（如 Vector）。不支持 legacy API 82。
- Simeji（`com.adamrocker.android.input.simeji`）。真机分析基于 23.7（`versionCode 968`），[初期真机测试记录](testing.md)基于 23.6.1（`versionCode 966`）。

仅在普通未 root 设备上安装 APK 无法生效。Simeji Clean 启动时申请的 root 权限（`su`）仅用于“重新加载 Simeji”按钮；拒绝授权也不影响设置与 Hook 功能。

## 安装步骤

1. 从 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) 安装已签名的发布版 APK，并**先打开一次 Simeji Clean**。
2. 在 Vector 中启用 Simeji Clean，作用域**仅勾选 Simeji**。无需勾选 Play 商店、SystemUI、Android 系统或其他输入目标应用。
3. 重新加载 Simeji，然后打开 Play 商店搜索栏。无需重启或软重启设备。
4. 查看 Simeji Clean 状态卡片，并确认键盘上方不再出现白色广告面板。

首次安装或更新后，打开 Simeji Clean 即可向 Simeji 中正在运行的模块请求最新状态，无需唤起键盘。

## 从 v0.2.0 迁移

自 v0.2.1 起应用 ID 恢复为与 v0.1 系列相同的 `net.ryuya_dev.simejiclean`，会与 v0.2.0 作为独立应用共存，因此需要重新配置：

1. 在 Vector 中停用 v0.2.0（`dev.ryuya.simejiclean`）。
2. 安装并打开新版本 APK，在 Vector 中启用新版并仅将 Simeji 加入作用域。
3. 重新加载 Simeji，确认新版工作正常后再卸载旧版。

## 停用与恢复

要停用这两项功能，请关闭两个开关。也可以在 Vector 中停用模块并重新加载 Simeji。本模块不会修改系统分区、Simeji 的 APK 或原有广告配置。

崩溃保护（`StartupGuard`）会核对上次启动时间、进程、退出原因与重要性，以识别 Hook 初始化或运行期间发生的 Java/原生崩溃。短时间内连续发生 3 次符合条件的崩溃后，下次启动会自动暂停 Hook。普通强行停止以及正常处理的不兼容探测失败不会计入次数。此机制无法保证防范所有系统级启动循环。

更新 Simeji Clean 或 Simeji 会自动重置崩溃保护。如需手动恢复，请在应用中点击 **解除崩溃保护** 并重新加载 Simeji。

## 兼容性、限制与隐私

- **动态分析** — `PopupDiscovery` 使用 dexlib2（`org.smali:dexlib2:2.5.2`）分析 Simeji APK，依据布局引用、类型、代码特征和调用关系定位 Hook 目标。同一版本 APK 会复用缓存，更新后自动重新分析。
- **兼容性** — 读取设置并安装钩子后，保护才会生效。如果 Simeji 更新后无法识别符号历史或云端转换等可选目标，相应功能将保持默认行为。
- **启动行为** — `ConfigStorage` 配置与状态、`PopupDiscovery` 缓存以及 `StartupGuard` 保护状态均保存在设备加密（DE）存储中，在重启后首次解锁前（Direct Boot）也可访问。
- **目标进程** — Hook 仅作用于 Simeji 键盘（IME）主进程，遇到非 IME 辅助进程或无关应用会立即分离。
- **隐私保护** — 通过包名识别 Play 商店，通过 IME 标志和用户信息判断隐私输入。不记录输入内容或候选词。模块跳过支持的云端转换请求，不拦截所有网络流量，也不申请联网权限。

## 开发与许可证

**0.2.19** (`versionCode 27`) — 修复了打开键盘前始终显示挂钩状态未确认的问题。

发布版 APK 仅保留 `arm64-v8a` ABI，并使用 R8 缩减代码与资源；通过 `localeFilters` 仅保留支持的 10 种语言（`en`、`ja`、`ko`、`b+zh+Hans`、`b+zh+Hant`、`ru`、`pt-rBR`、`in`、`tr`、`es`）并排除多余元数据，从而减小 APK 体积并降低 Simeji 进程内的 DEX 内存占用。

本应用基于 [MIT License](../LICENSE) 发布。仓库不包含签名密钥与第三方 APK。

[开发与分析](development.md) · [构建环境](build-environment.md) · [签名发布打包](releasing.md)

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
