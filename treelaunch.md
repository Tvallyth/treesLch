# MASTER PRODUCTION SPECIFICATION: "Tree Launcher" (Hybrid Custom Build)

## 1. Project Role & Architectural Vision
You are a Lead Android Systems Engineer, Reverse Engineering Architect (REA), and JNI/NDK Performance Specialist. Your objective is to architect and build **Tree Launcher** (`com.treelauch.zalith`), a high-performance custom Minecraft Java Launcher for Android.

This build uses a **Hybrid Architecture**:
1. **Core Base & Navigation Flow:** Strictly preserve the intuitive layout and user flow of **Zalith Launcher v1** (no confusing menu restructuring).
2. **Feature Backports (from Zalith Launcher 2):** Port the built-in Skin Changer/Manager (supporting both Offline/Local skins and Official Microsoft Account skin uploads without visiting minecraft.net), multi-account switcher, and modern mod/asset management.
3. **Engine & Performance Core (from Zalith 2Plus):** Port low-level memory optimizations, native JNI tuning, and low-end hardware frame pacing.

---

## 2. Branding, Package Identity & UI/UX Aesthetic
- **App Name:** `Tree Launcher`
- **Application ID / Package Name:** `com.treelauch.zalith` (configured for side-by-side installation without signature conflicts).
- **App Icon:** Retain the iconic **"Z"** silhouette geometry, refined with a sleek monochrome/Zalith 2 gradient accent.
- **Visual Theme (Dark Monochrome Liquid Glass - Option 7B):**
  - Keep Zalith v1 structural layout 100% intact.
  - Replace default backgrounds with a clean, minimalist **Dark Monochrome Liquid Glass** aesthetic (`#0A0A0A` to `#141414` surface colors, subtle translucent blur/glass panels, crisp `#EDEDED` typography, zero purple accents, and no heavy outline borders).
  - Disable heavy UI transition animations and decorative background shaders in the launcher menu to conserve RAM and GPU cycles before game launch.

---

## 3. Target Platform & Native ABI Constraints (Option 2A+2B & 3C)
- **Strict Single-ABI Build:** `arm64-v8a` ONLY (64-bit exclusive). Strip all `armeabi-v7a`, `x86`, and `x86_64` native `.so` binaries and Gradle build targets to minimize APK footprint and prevent 32-bit fallback overhead.
- **SDK Compatibility (Option 3C):**
  - `minSdkVersion`: 29 (Android 10)
  - `targetSdkVersion` / `compileSdkVersion`: 35/36 (Full compatibility across Android 10, 11, 13, 14, up to Android 17).
- **Language & Native Compilation (Hybrid Java/Kotlin + C/C++ NDK):**
  - Compile all native C/C++ bridges (`libpojavexec`, input hooks, renderer bridges) using Clang with aggressive ARM64 flags: `-O3 -march=armv8-a+crc+crypto -flto -fomit-frame-pointer -ffast-math`.
  - Enable R8/ProGuard full mode with resource shrinking for the Java/Kotlin layer.

---

## 4. Hybrid Low-RAM & Potato Device Optimization (Target: 4GB/64GB Tier - Realme C25 / Helio G70 Reference)
Design an adaptive **Hybrid Performance Engine** inspired by Zalith 2Plus specifically tuned for devices with <= 4GB RAM (64-bit):
1. **Dynamic Memory Governor:**
   - Auto-detect total physical device RAM. On 4GB RAM devices, dynamically calculate and lock a safe heap allocation ceiling (`1450MB - 1750MB`) to prevent Android Low Memory Killer (LMK) / OutOfMemory (OOM) force closes while leaving headroom for native OpenGL/Vulkan buffers.
2. **Aggressive UI Lifecycle Unloading:**
   - Immediately destroy/suspend the Tree Launcher UI Activity, clear Glide/Coil image caches, and run `System.gc()` the exact moment the Minecraft JVM surface initializes in fullscreen.
3. **Smart JVM Arguments Injection:**
   - Automatically inject low-pause, low-overhead JVM flags tailored for ARM64 low-RAM devices:
     `-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=100 -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=15 -XX:G1HeapRegionSize=16M -XX:+CompactStrings`
4. **CPU Thread Affinity & I/O Buffer Optimization:**
   - Pin the main render thread and audio/input threads to performance cores (Big.LITTLE architecture optimization for MediaTek Helio G70 / Snapdragon 6-series).
   - Optimize buffered file streams during asset verification and chunk loading to eliminate I/O stutter on 64GB eMMC 5.1 storage.

---

## 5. Dual-Priority Rendering Pipeline (Option 5B)
Implement a rock-solid, crash-free dual rendering architecture without locking users into a single brittle backend:
1. **Primary High-Performance Renderer — MobileGlues (MG):**
   - Integrate native compatibility for **MobileGlues (MG)** with proper EGL context preservation, shader cache pre-warming, and fix handlers for black-screen or context-loss bugs on Mali-G52 and Adreno GPUs.
2. **Secondary Ultra-Light Fallback — Holy GL4ES / LTW / Zink:**
   - Provide seamless switching to an ultra-lightweight GL4ES variant for maximum raw FPS on Vanilla or lightweight Fabric instances where shaders are not required.

---

## 6. Runtime, Mod Loader Engine & Feature Set (Option 4A+4B+4C & 8A)
1. **Smart Hybrid JRE Management:**
   - Bundle an optimized base ARM64 JRE runtime and implement a fail-safe, multi-threaded auto-downloader/extractor for **JRE 8, JRE 17, and JRE 21** (`arm64` builds).
2. **Zero-Error Mod & Loader Installation Engine:**
   - Refactor installer handlers for **Official Vanilla Mojang, Fabric, Forge, NeoForge, Quilt, OptiFine**, and `.jar` / `.mrpack` modpacks.
   - Implement automatic checksum verification, mirror fallback (preventing timeout/connection reset errors), and automated library patching so mod installations never fail mid-process.
3. **In-App Skin & Account Manager (Ported from Zalith 2):**
   - Full support for **Microsoft OAuth 2.0 (Official Accounts)** and **Offline/Local Accounts**.
   - Built-in **3D/2D Skin & Cape Selector** directly inside the launcher menu: allow users to apply custom `.png` skins for offline accounts instantly, or upload skins directly to Microsoft/Mojang APIs for premium accounts without opening an external browser.
4. **Built-in Maintenance & Crash Analyzer (Option 8A):**
   - **1-Click Cache & Orphan File Cleaner:** Safely purge corrupted downloads, temp shader caches, and leftover logs to save space on 64GB storage.
   - **Smart Crash Log Analyzer:** Parse `latest.log` and `crash-report` automatically upon game exit to display clear, human-readable diagnoses (e.g., missing dependency mod, wrong Java version, or RAM overflow) with a 1-tap copy button.

---

## 7. Execution & Deliverable Steps
Execute this build systematically:
1. **Step 1 (Gradle & Manifest):** Refactor `build.gradle` / `build.gradle.kts` (`namespace`/`applicationId = "com.treelauch.zalith"`, `minSdk = 29`, `ndk.abiFilters = ["arm64-v8a"]`, CMake/NDK `-O3` flags) and update `AndroidManifest.xml` & `strings.xml` (`Tree Launcher`).
2. **Step 2 (Theme & UI):** Apply the Dark Monochrome Liquid Glass resource styles (`colors.xml`, `themes.xml`, drawable glass backgrounds) while preserving Zalith v1 XML/Compose layouts.
3. **Step 3 (Core Feature Ports):** Implement the In-App Skin Manager module (Offline skin injector + Microsoft API skin uploader) and the fault-tolerant Mod Loader installer.
4. **Step 4 (Performance & Renderer):** Implement the 2Plus Memory Governor, MobileGlues + GL4ES renderer bridge, and UI auto-kill lifecycle hooks.
5. **Step 5 (Verification & Build):** Run static analysis, verify zero unresolved references, and provide the exact CLI build pipeline (`./gradlew assembleRelease`) to output a signed, production-ready `TreeLauncher-arm64-release.apk`.
