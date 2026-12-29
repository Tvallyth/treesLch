<div align="center">
  <img src="docs/banner-2.png" alt="Tree Launcher" width="820">
</div>

<div align="center">

<a href="https://github.com/Tvallyth/treesLch/releases/latest"><img src="https://img.shields.io/github/v/release/Tvallyth/treesLch?label=release&style=for-the-badge&color=111111"></a>
<a href="https://github.com/Tvallyth/treesLch/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Tvallyth/treesLch/android.yml?style=for-the-badge&label=build"></a>
<img src="https://img.shields.io/badge/android-10%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white">
<img src="https://img.shields.io/badge/abis-arm64--v8a%20%7C%20armeabi--v7a%20%7C%20x86%20%7C%20x86--64-444444?style=for-the-badge">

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
wraps it in a bright, monochrome glass interface built around one idea: the launcher should
disappear the moment the game starts.

<br>

## Features

<table>
<tr><td width="50%" valign="top">

**Real glass, not flat paint**

Every panel is layered instead of painted: an opaque-but-glass-like fill, a lit inner rim, a dark
outer rim and a specular sheen. The solid fill keeps text readable on top of any wallpaper; the
rim and sheen keep the liquid-glass look without the bleed-through that made the UI hard to read.

**A home screen with a head on it**

The main screen opens on a header with the launcher mark, its name and the version, then groups
the actions so the useful ones are at the top. The version you are about to launch and the
account you are about to launch it with sit together on the right, next to one large button.

**Monochrome, dark by default**

One accent-free palette in light and dark. No colours competing with your wallpaper, no theme
that half-works in one mode.

</td><td width="50%" valign="top">

**Skins live with the account**

There is no separate skin screen. When you create an offline account you pick the skin from a
folder, watch the progress, and it is applied. No model viewer in the way.

**The skin follows you into the game**

Offline accounts keep their skin in game. A local Yggdrasil server signs the texture and hands it
to the game through `authlib-injector`, so the model is correct without patching Minecraft.
Unknown players are proxied to Mojang, so everyone else keeps their own skin.

**Crash Analyzer and freeze detector**

After an unexpected exit the launcher reads the log and the crash report and explains the most
likely cause in plain English. A watchdog also notices when the interface thread stops responding
and writes its stack trace, so a hang can be diagnosed instead of guessed at.

**Storage cleaner**

One tap removes failed downloads, temporary files, the shader cache, stale logs and orphaned game
files.

**Performance you can control**

No forced 30 FPS cap. Download threads default to 16. Optional aggressive GC tuning is available
in Experimental settings for devices where it actually helps. Log I/O is throttled and the log
viewer is bounded so a long session does not slow the launcher down.

</td></tr>
</table>

<br>

## Compatibility

| | |
| :--- | :--- |
| **Minecraft** | `1.7.10` – `1.21+` |
| **Java runtimes** | Bundled JRE `8`, `17`, `21`, `25` |
| **Android** | `10` (API 29) and newer |
| **Architectures** | `arm64-v8a` (recommended), `armeabi-v7a`, `x86`, `x86_64` |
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

### Tests

There are no device tests, because an emulator is not always available. Instead the screens are
smoke tested on the JVM with [Robolectric](https://robolectric.org), which runs the real Android
framework: it loads the merged resources and inflates the home screen, the account screen and the
glass drawables, so a broken resource or a bad theme attribute fails the build instead of
crashing on first open.

```bash
./gradlew :TreeLauncher:testDebugUnitTest -Darch=arm64
```

<br>

## Project layout

```
TreeLauncher/                 Android application
├── src/main/java/com/treelaunch/zalith/
│   ├── feature/background/   Wallpaper handling and the ambient backdrop
│   ├── feature/skin/         Skin library and the local Yggdrasil server
│   ├── feature/crash/        Crash Analyzer
│   └── ui/                   Fragments, layouts and custom views
├── src/main/res/             Layouts, drawables, themes and the adaptive icon
└── src/main/java/net/kdt/    Runtime bridge
jre_lwjgl3glfw/               LWJGL3 runtime wrapper
docs/                         Brand assets
```

<br>

## License

GNU General Public License v3.0 — see [LICENSE](LICENSE). Copyright © De Vyc.jq ([@Tvallyth](https://github.com/Tvallyth)). Based on Zalith Launcher and PojavLauncher (GPL-3.0).
