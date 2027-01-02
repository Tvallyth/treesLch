# Third-Party Notices

## MobileGlues (TEngine built-in renderer)

Tree Launcher bundles `libmobileglues.so` (arm64-v8a) as a separate,
replaceable shared library. It powers the built-in **TEngine (MobileGlues)**
renderer. The external MobileGlues plugin, when installed, remains
selectable as an override.

- Copyright (c) 2025-2026 MobileGL-Dev
- License: GNU Lesser General Public License v2.1 (LGPL-2.1).
  Full text: `TreeLauncher/src/main/assets/licenses/LGPL-2.1.txt`
  (also shipped inside the APK under `assets/licenses/`).
- Version: MobileGlues 2.0.1.1 (core 2.0.1).

### Corresponding source (source offer)

The bundled library was rebuilt from the exact upstream source below,
without source modifications. The only build difference from the official
release is the addition of 16 KB page-size linker flags
(`-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`), because the
official 2.0.1.1 arm64 binary has 4 KB ELF alignment and cannot load on
16 KB page-size devices.

- Core source: https://github.com/MobileGL-Dev/MobileGlues
  commit `99c5dbf69077621124bcd8ba97204aa295f7c955`
- Plugin 2.0.1.1: https://github.com/MobileGL-Dev/MobileGlues-plugin
  commit `60bf5134cb853db98d5c0071a803616892166232`
- Release: https://github.com/MobileGL-Dev/MobileGlues-release/releases/tag/V2.0.1.1
- Rebuild script (pinned commits, NDK 27.3.13750724, flags, verification):
  `tools/mobileglues/build-mobileglues.sh`
- ELF verification (AArch64, 16 KB alignment, system-only dependencies):
  `tools/mobileglues/verify-elf.py`
- Bundled binary provenance (size, SHA-256, alignment): see
  `tools/mobileglues/BUNDLED_BINARY.md`.

Under LGPL-2.1 you may modify MobileGlues and relink/replace the shared
library in your copy of Tree Launcher. The library is not statically
linked into the launcher; it is loaded at runtime as `libmobileglues.so`.

### Components inside MobileGlues

As declared by the upstream project at the pinned commit:

| Component | License | Pinned revision |
|---|---|---|
| SPIRV-Cross | Apache-2.0 | `a0fba56c34a6700f1724bf9b751da5b488a3775c` |
| glslang | BSD-3-Clause and others (see upstream) | `f5f664dee8146676b04a332a7233959fc3ce9681` |
| cJSON | MIT | vendored in core tree |
| FidelityFX-FSR | MIT | vendored in core tree |
| xxHash | BSD-2-Clause | `c2866db364b6ea3a11933e62235ddc166ba18565` |
| flat_hash_map (ska) | Boost Software License 1.0 | `21c1cec95abee1beef827e4a7c95f692875d9594` |
| khash.h (klib) | MIT | vendored in core tree |
| libc++ (statically linked, NDK 27.3) | Apache-2.0 with LLVM exception | Android NDK 27.3.13750724 |

Perfetto is present in the upstream tree but is not compiled into the
bundled library (upstream `MOBILEGLUES_ENABLE_PROFILING` defaults OFF).
License texts for these components are available in their respective
upstream repositories at the pinned revisions above.

## Other bundled components

Tree Launcher is derived from Zalith Launcher / PojavLauncher (GPL-3.0,
see `LICENSE`). Other native libraries shipped in `jniLibs` (GL4ES, Mesa,
ANGLE, OpenAL, etc.) retain their upstream licenses.

## SDL3 + LWJGL 3.4.1 (Minecraft 26.3+ SDL layer)

Tree Launcher bundles an SDL3 layer for Minecraft 26.3+ (which windows and
inputs through SDL instead of GLFW). Versions <= 26.2 keep the existing
LWJGL 3.3.6/GLFW path unchanged.

- SDL3 (`libSDL3.so`, plus `libSDL2.so` sdl2-compat) and the
  `org.libsdl.app` Java bridge: zlib license.
  Texts: `assets/licenses/SDL3-zlib.txt`,
  `assets/licenses/SDL2-compat-zlib.txt` in the APK.
- LWJGL 3.4.1 (Java bindings in `jre_lwjgl341/`, Android natives in
  `TreeLauncher/libs/lwjgl-3.4.1-natives-release.aar`): BSD-3-Clause.
  Text: `assets/licenses/LWJGL-BSD.txt` in the APK; the natives AAR also
  carries per-component license texts under `assets/licenses/`
  (freetype, shaderc, nanovg, stb/spng, tinyfd, vma, khronos, libffi,
  liburing, glfw, blendish, nanosvg, openal-soft).
- JSpecify 1.0.1 (`jre_lwjgl341/libs/jspecify.jar`): Apache-2.0.
- SDL integration code adapted from Zalith Launcher 2
  (https://github.com/ZalithLauncher/ZalithLauncher2, release 2.9.3):
  the SDL hook (`sdl_hook.c`, `sdl_dlopen_hook.c`), `SdlBridge`,
  `CallbackBridge` SDL routing, LWJGL 3.4.1 source overrides and the
  modified `org.libsdl.app` sources. Copyright (C) 2025-2026 MovTery
  and contributors, GNU General Public License v3.0 or later, the same
  license as Tree Launcher. Adapted files carry attribution headers.
  Only SDL/version/Java integration was adapted; no Zalith UI or
  unrelated features were imported.
- Bundled binary provenance (source, sizes, SHA-256, ELF alignment):
  `tools/sdl/BUNDLED_BINARY.md`.

Known limitation: the bundled `libSDL3.so` arm64 binary has 4 KB ELF LOAD
alignment, so it cannot load on 16 KB page-size devices. The launcher
detects that case and blocks SDL-required launches with a clear message
instead of crashing. Rebuilding SDL from source with NDK 27+ and
`-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384` is the
documented path to lift this limitation (see `tools/sdl/BUNDLED_BINARY.md`).
