# Bundled MobileGlues binary provenance

File: `TreeLauncher/src/main/jniLibs/arm64-v8a/libmobileglues.so`

| Field | Value |
|---|---|
| Upstream version | MobileGlues 2.0.1.1 (core 2.0.1) |
| Core source commit | `99c5dbf69077621124bcd8ba97204aa295f7c955` |
| Plugin commit | `60bf5134cb853db98d5c0071a803616892166232` |
| License | LGPL-2.1 (see `THIRD_PARTY_NOTICES.md`) |
| ABI | arm64-v8a only |
| Size | 6,451,960 bytes |
| SHA-256 | `36384bd6cba8e61d78924a28d78aea958c0a4f6634c3f41c70db9005130d5124` |
| SONAME | `libmobileglues.so` |
| DT_NEEDED | `libandroid.so`, `liblog.so`, `libm.so`, `libdl.so`, `libc.so` (system only) |
| ELF LOAD alignment | `0x4000` (16 KB) on all LOAD segments |
| NDK | 27.3.13750724 |
| Build | Release, android-21, c++_static, stripped (`--strip-unneeded`) |
| Linker flags added | `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384` |
| Source modifications | none |
| Built by | GitHub Actions run 52534659203 (`Build MobileGlues (arm64, 16 KB)`) via `tools/mobileglues/build-mobileglues.sh` |
| Verified by | `tools/mobileglues/verify-elf.py` in the build workflow and in Android CI against the packaged APK |

Why not the official APK library: the official 2.0.1.1 arm64
`libmobileglues.so` (6,168,656 bytes, SHA-256
`c50a436eac5f70a77cd446ebbe1978dd6c2bb4089b1bf4468020a09a9f169fbc`) has
4 KB ELF LOAD alignment (`0x1000`) and cannot load on 16 KB page-size
devices. The size difference is alignment padding.

`libmobileglues_info_getter.so` from the official plugin APK is not
bundled: it serves the plugin's own info UI and is not a runtime
dependency of the game renderer (DT_NEEDED above is system-only).

Audit 2026-12-30 (Tree Launcher v1.28.2): the latest release on
https://github.com/MobileGL-Dev/MobileGlues-release/releases is still
MobileGlues v2.0.1.1, a hotfix whose renderer is identical to v2.0.1 —
exactly the pinned source above, so the bundled binary was not rebuilt.
Re-verified against the file in this repo: 6,451,960 bytes, SHA-256
`36384bd6cba8e61d78924a28d78aea958c0a4f6634c3f41c70db9005130d5124`,
ELF AArch64, all LOAD segments aligned `0x4000` (16 KB).
