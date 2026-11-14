<div align="center">
  <img src="docs/banner.png" alt="Tree Launcher" width="820">
</div>

<div align="center">

<a href="https://github.com/Tvallyth/treesLch/releases/latest"><img src="https://img.shields.io/github/v/release/Tvallyth/treesLch?label=Release&style=for-the-badge"></a>
<a href="https://github.com/Tvallyth/treesLch/actions/workflows/android.yml"><img src="https://github.com/Tvallyth/treesLch/actions/workflows/android.yml/badge.svg"></a>
<img src="https://img.shields.io/badge/platform-Android-3DDC84?style=for-the-badge">
<img src="https://img.shields.io/badge/minSdk-26-green?style=for-the-badge">
<img src="https://img.shields.io/badge/ABIs-arm64--v8a%20%7C%20armeabi--v7a-green?style=for-the-badge">

</div>

---

**Tree Launcher** (`com.treelaunch.zalith`) is a Minecraft: Java Edition launcher for Android.
It runs the Java Edition on ARM devices and wraps everything in a clean, monochrome interface
that stays out of the way.

<div align="center">
  <img src="docs/logo-256.png" alt="Tree Launcher" width="128">
</div>

## ✨ Features

| | |
| --- | --- |
| 🎨 **Monochrome theme** | Light and dark modes, dark by default. No colours fighting with your wallpaper. |
| 🧑 **Account Manager** | Microsoft (OAuth device flow) and offline / custom accounts, with instant avatar refresh. |
| 🎭 **Skin Manager** | Import skins, preview them as a real 2D player model (hat, jacket, sleeves and all) and apply them to an account in one tap. The skin is shown **in game** too, even on offline accounts. |
| 🧹 **Cleaner** | Removes failed and temporary downloads, the shader cache, old logs, image caches and orphaned game files. |
| 🩺 **Crash Analyzer** | Runs by itself after the game exits and explains the most likely cause of a crash in plain English. |
| 🐛 **Freeze detector** | A watchdog writes the stack trace of a blocked interface thread into the log, so a hang can actually be diagnosed. |
| ⚙️ **Performance first** | Adaptive RAM allocation, background decoding, animation that stops when the screen is not visible, and no needless network chatter. |
| 🧊 **Liquid glass** | Frosted cards, layered strokes and a real background blur (with a graceful fallback on older devices). |
| 🌍 **English only** | One language, done properly. |

The icon is a pine whose canopy is mirrored by its roots: the tree you see is the tree that
holds it up. It ships as a full adaptive icon (background, foreground and a monochrome layer for
the themed icons of Android 13+).

Renders Minecraft **1.7.10 – 1.21+** using the bundled **JRE 8 / 17 / 21 / 25** runtimes.

### 🎭 Skin Manager

The preview is not a picture of a skin, it is the skin itself: the launcher reads the texture and
draws the player model the same way the inventory screen of the game does, including the second
layers such as the hat, the jacket, the sleeves and the trousers.

All three skin layouts are supported and the right one is detected from the texture itself:

| Layout | Size | Notes |
| --- | --- | --- |
| Classic | 64×64 | Left arm and left leg on their own row. |
| Modern | 64×64 | Left leg and left arm moved to the bottom row. |
| Compact | 64×32 | The left side mirrors the right side. |

HD skins (128×128, 256×256, …) are scaled down on the fly, so they cost almost no memory.

Applying a skin updates the avatar of the account everywhere in the launcher and keeps the skin
from being overwritten when the account refreshes its skin.

#### The skin in game (3D)

A Minecraft client only draws the skin it downloads from a session server, and an offline account
has none — which is why a custom skin used to disappear as soon as the game started.

Tree Launcher solves this without touching the game:

1. before launching, a small Yggdrasil compatible server is started on `127.0.0.1`;
2. the bundled `authlib-injector` agent points the game at that server;
3. the game asks for the profile of the player, gets the signed texture property back and loads
   the PNG from the local server — exactly the same code path Mojang's servers use.

It is fail-safe: the server answers a self test request before the agent is added, and if
anything is wrong the game simply launches without it. Long press a skin to switch between the
**classic** (wide arms) and **slim** (thin arms) model; the model is served with the texture, so
the arms look right in game too.

> The custom skin of an account that is signed in through a third-party Yggdrasil server is
> managed by that server, so the local skin server steps aside for those accounts.

## 📥 Download

Grab the latest APK from the [releases page](https://github.com/Tvallyth/treesLch/releases).

| File | ABI | Device |
| --- | --- | --- |
| `TreeLauncher-<version>-arm64-v8a.apk` | `arm64-v8a` | 64-bit devices — **recommended** |
| `TreeLauncher-<version>-armeabi-v7a.apk` | `armeabi-v7a` | 32-bit devices |

Verify the download with the `SHA256SUMS.txt` file published next to the APKs.

> Install the APK and allow *install from unknown sources* for the app you open it with.

## 🛠️ Building

### Toolchain

| Component | Version |
| --- | --- |
| JDK | 17 |
| Android SDK platform | 34 |
| Build tools | 34.0.0 |
| Android NDK | 25.2.9519653 |
| CMake | 3.22.1 |
| Gradle | 8.11.1 (wrapper) |
| AGP | 8.2.2 |

### Local build

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties

# 1) Build the LWJGL3 wrapper that is used at runtime
./gradlew jre_lwjgl3glfw:build

# 2) Build the launcher, pick one ABI
./gradlew :TreeLauncher:assembleDebug   -Darch=arm64
./gradlew :TreeLauncher:assembleRelease -Darch=arm
```

`-Darch` accepts `arm64`, `arm`, `x86`, `x86_64` or `all`.
The APKs are written to `TreeLauncher/build/outputs/apk/<variant>/`.

### Signing

Release builds are signed with `TreeLauncher/treelauncher.jks` (alias `treelauncher`).
The password is read from the `TREE_KEYSTORE_PASSWORD` environment variable and falls back to
a local default. The keystore is **not** part of the repository.

### CurseForge API key

The mod downloader needs a CurseForge API key. Provide it either through the
`CURSEFORGE_API_KEY` environment variable, or by putting the raw key (no trailing newline)
into `curseforge_key.txt` in the repository root. That file is git-ignored.

## 🤖 Continuous integration

`.github/workflows/android.yml` builds the `arm64-v8a` and `armeabi-v7a` APKs on every push and
pull request.

| Secret | Description |
| --- | --- |
| `CURSEFORGE_API_KEY` | CurseForge API key (raw value). |
| `TREE_KEYSTORE_BASE64` | Base64 encoded `treelauncher.jks`. |
| `TREE_KEYSTORE_PASSWORD` | Keystore and key password. |

Without `TREE_KEYSTORE_BASE64` the workflow builds an unsigned debug APK instead, so the
pipeline stays green for forks.

## 🗂 Project layout

```
TreeLauncher/                 the launcher application
├── src/main/java/com/treelaunch/zalith/
│   ├── feature/skin/         skin library, texture analysis and the 2D renderer
│   ├── feature/crash/        crash analyzer
│   ├── ui/fragment/          screens
│   ├── ui/view/              custom views
│   └── utils/                helpers
└── src/main/java/net/kdt/pojavlaunch/   the game runtime core
docs/                         logo and banner
jre_lwjgl3glfw/               the LWJGL3 wrapper built at runtime
```

## 🙏 Acknowledgements

The game runtime is based on the [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher)
project, which made running Minecraft: Java Edition on Android possible in the first place.

## 📄 License

See the project owner for licensing terms.
