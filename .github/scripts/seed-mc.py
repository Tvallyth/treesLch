#!/usr/bin/env python3
"""Pre-seed Minecraft 26.4.1 (offline) for the SDL emulator proof.

Downloads the official client/libraries/assets from Mojang at CI time into
mc-seed/.minecraft. Nothing Minecraft-owned is committed to the repo; the
seed directory is cached by CI keyed on the version id only.
"""
import concurrent.futures
import hashlib
import json
import os
import sys
import urllib.request

VERSION = os.environ.get("MC_VERSION", "26.4.1")
ROOT = os.path.join(os.getcwd(), "mc-seed", ".minecraft")
UA = {"User-Agent": "TreeLauncher-CI-seed/1.0"}


def fetch(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read()


def download(url, dest, sha1=None, size=None):
    if os.path.isfile(dest) and size and os.path.getsize(dest) == size:
        return dest
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    data = fetch(url)
    if size and len(data) != size:
        raise RuntimeError(f"size mismatch {dest}: {len(data)} != {size}")
    if sha1 and hashlib.sha1(data).hexdigest() != sha1:
        raise RuntimeError(f"sha1 mismatch {dest}")
    tmp = dest + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, dest)
    return dest


def main():
    manifest = json.loads(fetch(
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
    entry = next(v for v in manifest["versions"] if v["id"] == VERSION)
    version_json = json.loads(fetch(entry["url"]))
    vdir = os.path.join(ROOT, "versions", VERSION)
    os.makedirs(vdir, exist_ok=True)
    with open(os.path.join(vdir, f"{VERSION}.json"), "w") as f:
        json.dump(version_json, f)
    client = version_json["downloads"]["client"]
    download(client["url"], os.path.join(vdir, f"{VERSION}.jar"),
             client.get("sha1"), client.get("size"))
    print(f"client jar ok {client['size']}")

    jobs = []
    for lib in version_json.get("libraries", []):
        name = lib.get("name", "")
        if name.startswith("org.lwjgl"):
            continue  # Android LWJGL 3.4.1 component replaces Mojang LWJGL
        artifact = (lib.get("downloads") or {}).get("artifact")
        if not artifact:
            continue
        dest = os.path.join(ROOT, "libraries", artifact["path"])
        jobs.append((artifact["url"], dest, artifact.get("sha1"),
                     artifact.get("size")))
    print(f"libraries: {len(jobs)}")
    with concurrent.futures.ThreadPoolExecutor(max_workers=16) as ex:
        list(ex.map(lambda j: download(*j), jobs))

    asset_index = version_json["assetIndex"]
    index_dest = os.path.join(ROOT, "assets", "indexes",
                              f"{asset_index['id']}.json")
    download(asset_index["url"], index_dest,
             asset_index.get("sha1"), asset_index.get("size"))
    index = json.load(open(index_dest))
    objects = index["objects"]
    print(f"assets: {len(objects)} objects, index {asset_index['id']}")
    ajobs = []
    for info in objects.values():
        h = info["hash"]
        dest = os.path.join(ROOT, "assets", "objects", h[:2], h)
        if os.path.isfile(dest) and os.path.getsize(dest) == info["size"]:
            continue
        ajobs.append((f"https://resources.download.minecraft.net/{h[:2]}/{h}",
                      dest, None, info["size"]))
    print(f"assets to download: {len(ajobs)}")
    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as ex:
        list(ex.map(lambda j: download(*j), ajobs))

    # Version config: Vulkan Zink renderer (GL4ES ES2 cannot provide the
    # OpenGL 3.3 context Minecraft 26.4.1 requires; MobileGlues is arm64-only).
    cfg_dir = os.path.join(vdir, "TreeLauncher")
    os.makedirs(cfg_dir, exist_ok=True)
    with open(os.path.join(cfg_dir, "VersionConfig.json"), "w") as f:
        json.dump({
            "isolationType": "DISABLE",
            "javaDir": "",
            "javaArgs": "",
            "renderer": "0fa435e2-46df-45c9-906c-b29606aaef00",
            "driver": "",
            "control": "",
            "customPath": "",
            "customInfo": "",
        }, f)
    with open(os.path.join(ROOT, "options.txt"), "w") as f:
        f.write(
            "lang:en_us\n"
            "preferredGraphicsBackend:\"opengl\"\n"
            "fullscreen:false\n"
            "renderDistance:2\n"
            "simulationDistance:5\n"
            "maxFps:30\n"
            "frameRate:30\n"
            "guiScale:2\n"
            "onboardAccessibility:false\n"
            "skipMultiplayerWarning:true\n"
        )
    total = 0
    for root, _dirs, files in os.walk(ROOT):
        for name in files:
            total += os.path.getsize(os.path.join(root, name))
    print(f"seed complete: {total} bytes under {ROOT}")


if __name__ == "__main__":
    sys.exit(main())
