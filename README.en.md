# Simeji Clean

[日本語](README.md) | **English** | [한국어](docs/README.ko.md) | [简体中文](docs/README.zh-CN.md) | [繁體中文](docs/README.zh-TW.md) | [Русский](docs/README.ru.md) | [Português (Brasil)](docs/README.pt-BR.md) | [Bahasa Indonesia](docs/README.id.md) | [Türkçe](docs/README.tr.md) | [Español](docs/README.es.md)

Simeji Clean is an Xposed module that hides automatic campaign popups (such as the conversion quiz) when the keyboard opens. It also hides the ad panel Simeji displays in Google Play Store search.

Normal keys, skins, conversion suggestions, and manually opened emoji, sticker, and kaomoji panels remain available.

Android 12 or later (`minSdk 31`) · Targets Android 16 (`targetSdk 36`) · `arm64-v8a`

## Features

- Use the **Hide promotions** switch to turn filtering on or off. Vector saves the setting, and Simeji applies it automatically even when Simeji Clean is closed.
- **Pause learning for private input and secondary users** — Enabled by default and independent of ad filtering. In fields that request no learning and in profiles other than user 0, including Secure Folder and work profiles, Simeji skips learning, history updates and cloud conversion. On-device conversion stays available.
- The status card uses an icon and a message to show when the module is ready, an ad was blocked, the hook is unconfirmed, the Simeji version is unsupported, or crash protection is active.
- **Reload Simeji** restarts only Simeji. If Simeji was active, it becomes active again after the restart. If another keyboard was selected, it stays selected.
- All screens share a Material 3 color scheme that follows the system light or dark mode. On supported devices, turn on **Material You** in the app to apply dynamic colors based on your wallpaper. The standard blue theme is used when the switch is off or the device does not support dynamic colors.
- The full-screen **Open-source licenses** view (`LicensesActivity`) brings together the full text of the app’s MIT License and the licenses of bundled and referenced libraries. Search by name, license, or ID and copy the license text or attribution notices.

## Supported languages

Both the app UI and README support **10 languages**:

- Japanese, English, Korean, Simplified Chinese, Traditional Chinese, Russian, Portuguese (Brazil), Indonesian, Turkish, and Spanish

The app follows your system language by default. On Android 13 or later, it supports OS per-app language settings (`localeConfig`), and you can open language settings directly from the app.

## Requirements

- A 64-bit Arm device (`arm64-v8a`) running Android 12 or later (`minSdk 31`; targets Android 16 / `targetSdk 36`).
- A framework such as Vector that supports modern libxposed API 102. Legacy API 82 is unsupported.
- Simeji (`com.adamrocker.android.input.simeji`). The on-device analysis used 23.7 (`versionCode 968`). The [initial device testing notes](docs/testing.md) cover 23.6.1 (`versionCode 966`).

Installing the APK alone on a standard unrooted device is insufficient. Simeji Clean requests root access (`su`) at startup only for the reload button. Settings and hooks still work if you decline.

## Installation

1. Install the signed release APK from [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) and **open Simeji Clean once**.
2. Enable Simeji Clean in Vector and select **only Simeji** as its scope. There’s no need to add the Play Store, SystemUI, Android System, or other apps that accept keyboard input.
3. Reload Simeji and open Play Store search. No device reboot or soft reboot is required.
4. Check the status card in Simeji Clean and verify that the white ad panel no longer appears above the keyboard.

After installing or updating the module, open Simeji Clean to request the latest status from the module running in Simeji. You can check the status without opening the keyboard.

## Moving from v0.2.0

Starting with v0.2.1, the application ID is `net.ryuya_dev.simejiclean`, the same as in v0.1.x. The new version installs separately from v0.2.0, so you need to configure it again.

1. Disable v0.2.0 (`dev.ryuya.simejiclean`) in Vector.
2. Install and open the new APK, then enable the new version in Vector with only Simeji in its scope.
3. Reload Simeji. After confirming the new version works, uninstall the old one.

## Disabling and recovery

Turn both switches off to disable both features. You can also disable the module in Vector and reload Simeji. The module leaves system partitions, the Simeji APK, and existing ad settings unchanged.

Crash protection (`StartupGuard`) checks the previous process, timing, exit reason, and importance to identify Java or native crashes during hook initialization or operation. Three consecutive qualifying crashes in a short period pause hooks on the next launch. Ordinary force-stops and handled discovery failures do not count. This protection cannot prevent all system-wide boot loops.

Updating Simeji Clean or Simeji automatically resets crash protection. To resume manually, tap **Reset crash protection** in the app and reload Simeji.

## Compatibility, limitations, and privacy

- **Dynamic analysis** — `PopupDiscovery` uses dexlib2 (`org.smali:dexlib2:2.5.2`) to identify hook targets in Simeji’s APK from layout references, types, code patterns, and call relationships. It reuses cached results for the same APK and repeats the analysis after an update.
- **Compatibility** — Protection starts after settings load and hooks are installed. If a Simeji update changes an optional target such as symbol history or cloud conversion, that operation may continue normally.
- **Startup** — Device-encrypted (DE) storage keeps `ConfigStorage` settings and status, the `PopupDiscovery` cache, and `StartupGuard` protection state available before the first unlock after a reboot (Direct Boot).
- **Process scope** — Hooks run only in Simeji’s keyboard (IME) process. The module detaches immediately from non-IME helper processes and unrelated packages.
- **Privacy** — The module checks the app package for Google Play and uses IME flags and user information to detect private input. It records no text or suggestions. It skips supported cloud conversion requests without filtering all network traffic or requesting network permission.

## Development and licensing

**0.2.19** (`versionCode 27`) — Fixed a bug that left the hook status unconfirmed until the keyboard opened.

The release APK targets only the `arm64-v8a` ABI and uses R8 to shrink code and resources. The build uses `localeFilters` to keep only the 10 supported locales (`en`, `ja`, `ko`, `b+zh+Hans`, `b+zh+Hant`, `ru`, `pt-rBR`, `in`, `tr`, `es`) and excludes unnecessary metadata. These optimizations reduce APK size and DEX memory use in the Simeji process.

Simeji Clean is released under the [MIT License](LICENSE). Signing keys and third-party APKs are not included in the repository.

[Development and analysis](docs/development.md) · [Build environment](docs/build-environment.md) · [Signed release packaging](docs/releasing.md)

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
