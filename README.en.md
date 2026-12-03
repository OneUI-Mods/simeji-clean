# Simeji Clean

With Vector preferences set up, filtering starts automatically in Simeji even when the companion app is stopped.

[日本語](README.md)

Hide automatic keyboard campaigns, such as the conversion quiz, and the promotional panel shown in Google Play search. Normal keys, skins, conversion suggestions, and manually opened emoji and stamp panels remain available.

## Requirements

- Android 12 or later, with root and a compatible libxposed API 102 framework such as Vector.
- A supported version of Simeji (`com.adamrocker.android.input.simeji`).

## Installation

1. Install the signed APK from [Releases](https://github.com/OneUI-Mods/simeji-clean/releases).
2. Enable the module in Vector and select only Simeji as its scope.
3. Restart the keyboard app and open Google Play search.
4. Use the app's switch to disable the adjustment. A device reboot is not required for an ordinary module update.

The supported panel is located from the APK's behavior and layout relationships. Discovery is cached for the same APK and repeated after a target update. If the result is missing or ambiguous, the module retains the original behavior. Dynamic discovery does not guarantee compatibility with every future update.

## Moving from v0.2.0

Version 0.2.1 restores the application ID used by v0.1.x, `net.ryuya_dev.simejiclean`. Version 0.2.0 installs separately. If you used v0.2.0, configure the settings again in the new app.

1. In Vector, disable v0.2.0 (`dev.ryuya.simejiclean`).
2. Install and open the new APK, then enable the new module with Simeji as its only scope.
3. Restart Simeji. After confirming the new module works, uninstall the old app.

## Recovery

Disable the app's switch or disable the module in Vector, then restart Simeji. Confirmed repeated host crashes can stop the adjustment through its crash protection. Reset protection explicitly from the app before retrying.

## Development and licensing

The application is MIT licensed. Dependency licenses and notices are available in the app. See [development](docs/development.md), [build environment](docs/build-environment.md) and [signed release packaging](docs/releasing.md). Signing keys and third-party APKs are not included in the source repository.
