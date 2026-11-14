<div align="center">
  <img src="docs/banner.png" alt="Tree Launcher" width="820">
</div>

<div align="center">

<a href="https://github.com/Tvallyth/treesLch/releases/latest"><img src="https://img.shields.io/github/v/release/Tvallyth/treesLch?label=release&style=for-the-badge&color=111111"></a>
<a href="https://github.com/Tvallyth/treesLch/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Tvallyth/treesLch/android.yml?style=for-the-badge&label=build"></a>
<img src="https://img.shields.io/badge/android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white">
<img src="https://img.shields.io/badge/abis-arm64--v8a%20%7C%20armeabi--v7a-444444?style=for-the-badge">

</div>

<br>

<div align="center">
  <img src="docs/logo-256.png" alt="Tree Launcher" width="132">

  <h3>Tree Launcher</h3>

  <p><em>Minecraft: Java Edition, on Android. Quiet, fast, and out of your way.</em></p>
</div>

<br>

---

## What it is

Tree Launcher runs **Minecraft: Java Edition** on Android using the bundled Java runtimes, and
wraps it in a monochrome interface built around one idea: the launcher should disappear the
moment the game starts.

It is a fork of [Zalith Launcher](https://github.com/ZalithLauncher/ZalithLauncher), which in turn
builds on [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher).

<br>

## Features

<table>
<tr><td width="50%" valign="top">

**Liquid glass interface**

Panels are layered, not painted: a tinted gradient, a lit inner rim, a dark outer rim and a
specular sheen. On Android 12+ the wallpaper behind them is genuinely blurred, and devices that
cannot afford the blur fall back to the layered panes instead of losing the look.

**Monochrome, dark by default**

One accent-free palette in light and dark. No colours competing with your wallpaper, no theme
that half-works in one mode.

**Skin Manager**

Import a skin and see it as an actual 2D player model — hat, jacket, sleeves and trousers
included — then apply it to an account in one tap. Classic, modern and compact layouts are
detected from the texture itself, and HD skins are scaled down so they cost almost nothing.

</td><td width="50%" valign="top">

**The skin follows you into the game**

Offline accounts keep their skin in 3D. A local Yggdrasil server signs the texture and hands it
to the game through `authlib-injector`, so the model is correct in game without patching
Minecraft. Unknown players are proxied to Mojang, so everyone else keeps their own skin.

**Crash Analyzer**

After an unexpected exit, the launcher reads the log and crash report and explains the most
likely cause in plain English instead of dumping a stack trace on you.

**Freeze detector**

A watchdog notices when the interface thread stops responding and writes its stack trace to the
log, so a hang can actually be diagnosed instead of guessed at.

**Storage Cleaner**

One tap removes failed downloads, temporary files, the shader cache, stale logs and orphaned
game files.

</td></tr>
</table>

<br>

## Compatibility

| | |
| :--- | :--- |
| **Minecraft** | `1.7.10` – `1.21+` |
| **Java runtimes** | Bundled JRE `8`, `17`, `21`, `25` |
| **Android** | `8.0` (API 26) and newer |
| **Architectures** | `arm64-v8a` (recommended), `armeabi-v7a` |
| **Renderer** | OpenGL, VirGL and Zink through the bundled driver plugins |

<br>

## Download

Grab the latest APK from **[Releases](https://github.com/Tvallyth/treesLch/releases/latest)**.

| File | Use this if |
| :--- | :--- |
| `TreeLauncher-*-arm64-v8a.apk` | Your device is from roughly 2016 or newer. Almost everyone. |
| `TreeLauncher-*-armeabi-v7a.apk` | Your device is 32-bit only. |

Every release ships a `SHA256SUMS.txt`. Verify the download before installing:

```bash
sha256sum -c SHA256SUMS.txt
```

Releases are signed with the same certificate every time, so a new version installs straight over
the old one without uninstalling.

<br>

## Building

### Requirements

- **JDK 17**
- **Android SDK 34** and **NDK 25.2.9519653**
- **CMake 3.22.1** or newer

### Build

```bash
# 1. Build the LWJGL3 runtime wrapper (needed at runtime, once per clean checkout)
./gradlew jre_lwjgl3glfw:build

# 2. Build the launcher, one ABI at a time
./gradlew :TreeLauncher:assembleRelease -Darch=arm64
./gradlew :TreeLauncher:assembleRelease -Darch=arm
```

The APKs land in `TreeLauncher/build/outputs/apk/release/`. Build one ABI at a time: the output
directory keeps only the last one.

To produce a signed release locally, point the build at a keystore:

```bash
export ZL_BUILD_TYPE=RELEASE
export TREE_KEYSTORE_PASSWORD='your-keystore-password'
./gradlew :TreeLauncher:assembleRelease -Darch=arm64
```

Without those variables the build still succeeds, but the APK is signed with the debug key.

<br>

## Project layout

```
TreeLauncher/                 Android application
├── src/main/java/com/treelaunch/zalith/
│   ├── feature/background/   Wallpaper handling and the frosted glass pass
│   ├── feature/skin/         Skin Manager and the local Yggdrasil server
│   ├── feature/crash/        Crash Analyzer
│   └── ui/                   Fragments and custom views
├── src/main/java/net/kdt/pojavlaunch/   Runtime bridge inherited from PojavLauncher
└── src/main/res/             Layouts, drawables, themes and the adaptive icon
jre_lwjgl3glfw/               LWJGL3 runtime wrapper
docs/                         Brand assets
```

<br>

## Credits

- [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) — the runtime bridge this
  project is ultimately built on.
- [Zalith Launcher](https://github.com/ZalithLauncher/ZalithLauncher) — the fork this one starts
  from.
- [authlib-injector](https://github.com/yushijinhun/authlib-injector) — the agent that lets a
  local skin server speak to the game.

<br>

## License

All rights reserved by the repository owner.
