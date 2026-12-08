# Simeji Clean

[日本語](README.md) · English

Hide automatic keyboard campaigns, such as the conversion quiz, and the promotional panel shown in Google Play search. Normal keys, skins, conversion suggestions, and manually opened emoji and stamp panels remain available.

With Vector preferences set up, filtering starts automatically in Simeji even when the companion app is stopped.

## Features

- Toggle ad-panel filtering on or off in the app; settings are saved via Vector preferences and applied automatically in Simeji.
- Status cards showing ready, blocked, unverified, unsupported, and crash-protection states.
- Dynamic target discovery from layout references and behavior relationships, cached for the same APK and refreshed automatically after a target update. Falls back to stock behavior when targets are missing or ambiguous.
- Applies only to Simeji's IME service process and detaches immediately from non-IME helper processes and unrelated packages to avoid holding unused hooks or memory across hot reloads.
- Built-in reload action for Simeji (uses optional root permission to restart only Simeji without switching away if Simeji is active; settings and hooks still work without granting root).
- Crash protection with automatic reset on module or host updates, plus manual reset from the app.
- Material 3 UI with system light/dark theme, dynamic color, and Japanese, English, Korean, Simplified Chinese, and Traditional Chinese translations.

## Requirements

- Android 12 (API 31) or later with a libxposed API 102 framework such as Vector (legacy API 82 is not supported).
- A supported version of Simeji (`com.adamrocker.android.input.simeji`).

## Installation

1. Install the signed APK from [Releases](https://github.com/OneUI-Mods/simeji-clean/releases) and **open Simeji Clean once**.
2. Enable the module in Vector and select **only Simeji** as its scope.
3. Reload Simeji and open Google Play search. No device or soft reboot is required.
4. Confirm the status in the app and verify that the promotional panel no longer appears.

Play Store, SystemUI, Android System, and other apps do not need to be added to the scope. Dynamic discovery does not guarantee compatibility with every future update.

## Moving from v0.2.0

Version 0.2.1 restores the application ID used by v0.1.x, `net.ryuya_dev.simejiclean`. Version 0.2.0 (`dev.ryuya.simejiclean`) installs separately. If you used v0.2.0, configure the settings again in the new app.

1. In Vector, disable v0.2.0 (`dev.ryuya.simejiclean`).
2. Install and open the new APK, then enable the new module with Simeji as its only scope.
3. Reload Simeji. After confirming the new module works, uninstall the old app.

## Recovery and privacy

Disable the app's switch or disable the module in Vector, then reload Simeji to stop filtering. System partitions, the Simeji APK, and existing ad settings are not modified.

If 3 consecutive Java or native crashes in Simeji are confirmed within a short window, hooks are paused on the next launch. Crash protection resets automatically when Simeji Clean or Simeji is updated, or you can reset it manually in the app and reload Simeji. Ordinary force-stops are not counted as crashes.

This module does not block network traffic, does not collect or log typed text or suggestions, and requests no network permission.

## Development and licensing

The application is MIT licensed. Dependency licenses and notices are available in the app. See [testing notes (Japanese)](docs/testing.md), [development (Japanese)](docs/development.md), [build environment](docs/build-environment.md), and [signed release packaging](docs/releasing.md). Signing keys and third-party APKs are not included in the source repository.
