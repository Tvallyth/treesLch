# SDL3 / LWJGL 3.4.1 bundled binaries — provenance

Source for all binaries below: Zalith Launcher 2 release **2.9.3**
(https://github.com/ZalithLauncher/ZalithLauncher2), the proven SDL pairing
(modified `org.libsdl.app` Java + matching native). The exact upstream SDL
commit inside that AAR is not identified by a version string in the binary;
the Java/native pair is shipped exactly as in Zalith 2.9.3. Official SDL
3.4.22 Java sources differ from the modified bridge (extra JNI methods), so
mixing official natives with the modified Java was rejected as unproven.

## TreeLauncher/libs/SDL-release.aar

- Size: 4,217,563 bytes
- SHA-256: `f1a5d1616b67fa1ddcde840be8b85c92d28eb5d6ab4824fbf27aa83b1c48edfd`
- Contents: `jni/<abi>/libSDL3.so` + `libSDL2.so` (sdl2-compat) for
  arm64-v8a, armeabi-v7a, x86, x86_64; empty classes.jar; zlib license texts.
- libSDL3.so sizes: arm64-v8a 2,140,256; armeabi-v7a 1,351,852;
  x86 2,396,812; x86_64 2,363,736 bytes.
- ELF LOAD alignment: **4096 on all ABIs** (arm64 included). 16 KB
  page-size devices cannot load it; the SDL guard blocks cleanly there.
- License: zlib (SDL3 and sdl2-compat).

## TreeLauncher/libs/lwjgl-3.4.1-natives-release.aar

- Size: 17,119,989 bytes
- SHA-256: `5a8c40b5b94525385a90b64eaac1df83bc12efcb89ddcfa6bd4b967b85a89ffb`
- Contents: `assets/app_runtime/lwjgl/3.4.1/natives/<abi>/*.so`
  (liblwjgl, liblwjgl_opengl, liblwjgl_stb, liblwjgl_nanovg,
  liblwjgl_spng, liblwjgl_tinyfd, liblwjgl_vma, libfreetype, libshaderc)
  for arm64-v8a, armeabi-v7a, x86, x86_64, plus license texts.
  There is intentionally no `liblwjgl_sdl.so`: LWJGL's SDL binding
  resolves SDL function pointers via dlsym into `libSDL3.so`.
- ELF LOAD alignment: mostly 4096 (same 16 KB limitation as above).
- License: BSD-3-Clause (LWJGL) + per-component texts in the AAR.
- Note: natives are APK assets, not ABI-split jniLibs, so every APK
  carries all ABIs (~17 MB before compression). Extracted at launch to
  `lwjgl341-natives/<abi>/` for SDL-required versions only.

## jre_lwjgl341/libs/*.jar (LWJGL 3.4.1)

Zalith 2.9.3 `LWJGL/3.4.1/libs/3.4.1` jars (BSD-3-Clause), except
`jspecify.jar` = JSpecify 1.0.1 from Maven Central (Apache-2.0,
SHA-256 `070d75f261fe4c5b8202508366715f7f2d4660f88c8ef7e6d3575e48c9683b66`).
`lwjgl-lwjglx.jar` and jemalloc are omitted (allocator is forced to
`system`); Minecraft 26.4.1 itself ships LWJGL 3.4.3-mojang desktop
jars, which the launcher skips in favour of this Android component.

## Rebuild path for 16 KB alignment

Build SDL3 from the matching upstream source with NDK 27+ and
`-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`, verify
`readelf -l` LOAD alignment >= 16384, keep the Java bridge in sync with
the native JNI surface, then replace the AAR and update hashes here.
CI (`Verify bundled SDL3 + LWJGL 3.4.1`) reports alignment on every build.

## TreeLauncher/libs/spirv-cross-natives.aar

- Source: Zalith Launcher 2 `ZalithLauncher/libs/spirv-cross-natives.aar`
  (main branch, fetched 2027-01-02). Minecraft 26.3+ bootstrap loads
  LWJGL spvc unconditionally (`NativeLibrariesBootstrap.loadSpvc`), so
  `libspirv-cross-c-shared.so` must be present even on the OpenGL path
  (SDL proof run 53279326295).
- Size: 31,824,343 bytes
- SHA-256: `7d3614880b8ae3019a21706045743af692d05711394f9cdaea58437bf07eeaee`
- Contents: `jni/<abi>/libspirv-cross-c-shared.so` for arm64-v8a
  (40,530,848), armeabi-v7a (32,251,928), x86 (31,750,804), x86_64
  (37,517,024) bytes, unstripped with debug sections; AGP strips
  native libs in release builds. ABI splits keep one ABI per APK.
- License: Apache-2.0 (SPIRV-Cross).

## TreeLauncher/libs/SimpleFPEWrapper-release.aar

- Source: Zalith Launcher 2 `ZalithLauncher/libs/SimpleFPEWrapper-release.aar`
  (main branch, fetched 2027-01-02), GPL-3.0.
- Size: 8,558,630 bytes
- SHA-256: `2b6e7d24e91786aeda82f219f1c9a2df45f6811eddc86cc568d1011f581454a8`
- Contents: `jni/<abi>/libSimpleFPEWrapper.so` for arm64-v8a, armeabi-v7a,
  x86, x86_64. EGL/GL compatibility layer enabled for SDL launches on
  non-TEngine renderers (SFPEW_LAYER/SFPEW_EGL env).
