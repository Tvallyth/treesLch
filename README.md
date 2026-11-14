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

<div align="center">
  <img src="docs/logo-256.png" alt="Tree Launcher Logo" width="128">
  <h3>Tree Launcher</h3>
  <p>A fast, clean, monochrome Minecraft: Java Edition launcher for Android.</p>
</div>

---

## ✨ Features

- **🎨 Minimal Monochrome Design** — Pure dark/light aesthetic crafted to stay out of your way.
- **⚡ Performance-First** — Adaptive RAM management, zero-overhead animations, and low background consumption.
- **🧑 Seamless Account Switcher** — Full support for Microsoft OAuth device flow and offline accounts.
- **🎭 Integrated Skin Engine** — Real 2D player preview with full layer rendering, HD skin scaling, and automatic in-game 3D skin injection for offline profiles.
- **🩺 Smart Crash Analyzer** — Instant post-exit diagnostics explaining game crash causes in plain language.
- **🧹 Storage Cleaner** — One-tap removal of stale caches, failed downloads, and orphan assets.
- **🧊 Liquid Glass UI** — Subtle frosted acrylic surfaces with high-performance fallbacks on older devices.

---

## 🎮 Compatibility

| Component | Supported Range |
| :--- | :--- |
| **Minecraft Versions** | `1.7.10` – `1.21+` |
| **Java Runtimes** | Bundled JRE `8`, `17`, `21`, and `25` |
| **Android Version** | Android 8.0+ (`API 26` minimum) |
| **Architectures** | `arm64-v8a` (recommended), `armeabi-v7a` |

---

## 📥 Download

Download pre-built APKs directly from the **[Releases](https://github.com/Tvallyth/treesLch/releases)** page:

- **`TreeLauncher-*-arm64-v8a.apk`** — for modern 64-bit Android devices (recommended)
- **`TreeLauncher-*-armeabi-v7a.apk`** — for older 32-bit devices

---

## 🛠️ Building from Source

### Prerequisites

- **JDK 17**
- **Android SDK 34** & **NDK 25.2.9519653**
- **CMake 3.22.1+**

### Build Commands

```bash
# 1. Build the LWJGL3 runtime wrapper
./gradlew jre_lwjgl3glfw:build

# 2. Build Tree Launcher APK (arm64)
./gradlew :TreeLauncher:assembleRelease -Darch=arm64
```

> Output APKs are located at `TreeLauncher/build/outputs/apk/release/`.

---

## 🗂 Project Structure

```
TreeLauncher/                 Launcher Android application
├── src/main/java/com/treelaunch/zalith/   Core UI, skin engine & diagnostics
└── src/main/java/net/kdt/pojavlaunch/     Runtime bridge
docs/                         Brand assets and documentation
jre_lwjgl3glfw/               Runtime LWJGL3 wrapper
```

---

## 🙏 Credits & Acknowledgements

Built upon the incredible foundation created by the [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) project.

---

## 📄 License

All rights reserved by the repository owner.
