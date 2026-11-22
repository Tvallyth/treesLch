# Changelog

## 1.26.2 — FINAL
- Renderer plugin sync fix: force reload on resume also resets the Renderers registry, so installing/uninstalling MobileGlues mid-session cannot leave stale plugin paths.
- Added known-incompatible mod pair detection and reversible auto-resolve (moves losers to a disabled folder).
- Final release. Version reset to 1.26.2 by owner request.
- Mod dependency resolver: detects missing mandatory dependencies and duplicate mod ids before launch.
- Performance overlay: optional in-game FPS counter (Experimental settings).
- arm32 (armeabi-v7a) build included.
- Android 16 / API 36, minSdk 29, AGP 8.10.1.
- Bundled JRE 8 / 17 / 21 / 25 retained.
- All performance, UI, stability and correctness fixes from 0.12.x retained.
- Verified three times from clean: 147 tests each, 0 failures/errors/skipped.

## 0.12.43
- Android 16 / API 36: AGP 8.10.1, compileSdk/targetSdk 36, CI SDK 36.
- Fixed API 36 `@NonNull` override break in `ControlMenu`.

## 0.12.42
- CI SDK 35 alignment, README badge fixes, wider right panel.

## 0.12.41
- AGP 8.7.3, compileSdk/targetSdk 35, minSdk 29.
- Edge-to-edge opted out until device-tested.

## 0.12.40
- Quieter startup, atomic version config, optional FFmpeg plugin handled silently.

## 0.12.39
- Aggressive GC tuning exposed in Experimental settings.

## 0.12.38
- Final full-source scan: native log levels, log sync throttling, bounded log buffer,
  account avatar cache, atomic config writes, login-save gating.

## 0.12.34
- Authlib/Yggdrasil URLs forced to HTTPS.

## 0.12.33
- Cleaner glass, wallpaper cache keyed by timestamp.

## 0.12.31
- Selection UI overlap fix, truncated-download retry.

## 0.12.29
- `logs.zip` sharing switched to FileProvider.

## 0.12.22
- Java 25 runtime restored after a mistaken removal.

## 0.12.21
- Download retry/backoff, mirror health, listener-failure propagation.
