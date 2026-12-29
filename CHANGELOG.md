# Changelog

## 0.2.19

- Refresh the status card when Simeji Clean opens after installation or an update. A running hook can now report its latest state before the keyboard is shown.
- Request the report through Vector and the configuration provider. Preserve the last ad-blocking, unsupported or crash protection result and retry requests that arrive during delivery.

## 0.2.18

- Add an independent, default-on switch for private input and non-owner profiles. Keep local conversion while suppressing supported learning, history and cloud conversion paths.
- Preserve existing ad settings and crash protection when reading older configuration records.
- Migrate the app, unit tests and offline APK inspector to Kotlin without adding runtime dependencies.

## 0.2.1

- Use `net.ryuya_dev.simejiclean` for new releases.

## 0.2.0

- Use `dev.ryuya.simejiclean` as the package name for Vector distribution.
- See the README for migration from v0.1.x.

## 0.1.5

- Use Vector preferences so the hook can start even when Simeji Clean is stopped.

## 0.1.0

- Hide Simeji's advertising popup only while entering text in Google Play.
- Use native cancellation without replacing the keyboard, skin or conversion candidates.
- Discover IME metadata and popup contracts dynamically from resources, types, markers and DEX callers; invalidate cached results when the APK changes.
- Stop safely for missing or ambiguous evidence, provider failures and repeated confirmed startup crashes.
- Add Material 3 controls, graphical status, five languages, optional root-assisted reload and in-app licenses.
- Keep release signing separate from debug builds and private analysis artifacts out of Git.
