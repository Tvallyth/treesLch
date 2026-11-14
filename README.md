# Tree Launcher

**Tree Launcher** (`com.treelaunch.zalith`) is a Minecraft: Java Edition launcher for Android.
It runs the Java Edition natively on ARM devices and provides a clean, monochrome interface.

## Features

- **Monochrome theme** — light and dark modes, dark by default.
- **Account Manager** — Microsoft account (OAuth device flow), offline/custom accounts.
- **Skin Manager** — offline skins + capes with a 2D/3D preview.
- **Crash Analyzer** — parses the latest game log after exit and highlights common crash causes.
- **Cleaner** — removes failed/temporary downloads, shader cache, old logs, image caches and orphaned game files.
- Renders Minecraft 1.7.10 – 1.21+ using bundled JRE 8/17/21/25 runtimes.

## Requirements

- Android 8.0 (API 26) or newer.
- `arm64-v8a` (64-bit) or `armeabi-v7a` (32-bit) device.

## Building

### Toolchain

- JDK 17
- Android SDK: platform **34**, build-tools **34.0.0**
- Android NDK **25.2.9519653**
- CMake **3.22.1**

### Local build

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
# sdk.dir=/path/to/android-sdk   (local.properties)

# 1) Build the LWJGL3 wrapper used at runtime
./gradlew jre_lwjgl3glfw:build

# 2) Build the launcher (choose one ABI)
./gradlew :TreeLauncher:assembleDebug -Darch=arm64
./gradlew :TreeLauncher:assembleRelease -Darch=arm
```

`-Darch` accepts `arm64`, `arm`, `x86`, `x86_64`, or `all`.

Output: `TreeLauncher/build/outputs/apk/<variant>/`.

### Signing

Release builds are signed with `TreeLauncher/treelauncher.jks`
(alias `treelauncher`). The password is read from the `TREE_KEYSTORE_PASSWORD`
environment variable and falls back to a local default. The keystore is **not**
committed to the repository.

### CurseForge API key

The mod downloader needs a CurseForge API key. Provide it either via the
`CURSEFORGE_API_KEY` environment variable or by placing the raw key (no trailing
newline) in `curseforge_key.txt` at the repository root. The file is git-ignored.

## Continuous Integration

`.github/workflows/android.yml` builds `arm64-v8a` and `armeabi-v7a` APKs.

Configure these repository secrets to enable signed release builds:

| Secret | Description |
| --- | --- |
| `CURSEFORGE_API_KEY` | CurseForge API key (raw value). |
| `TREE_KEYSTORE_BASE64` | Base64-encoded `treelauncher.jks`. |
| `TREE_KEYSTORE_PASSWORD` | Keystore/key password. |

If `TREE_KEYSTORE_BASE64` is not set, the workflow builds an unsigned debug APK instead.

## License

See the project owner for licensing terms.
