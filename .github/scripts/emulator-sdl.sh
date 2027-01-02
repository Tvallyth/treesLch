#!/usr/bin/env bash
# SDL proof: launch Minecraft 26.4.1 (offline pre-seed, GL4ES/SwiftShader)
# through the real Tree Launcher path and require title-screen evidence:
# SDL init log, OpenGL backend, game process alive, screenshot, input tap.
set -u
PKG="com.treelaunch.zalith.debug"
ACT="com.treelaunch.zalith.ui.activity.SplashActivity"
OUT="emulator-artifacts"
mkdir -p "$OUT"
APK=$(find TreeLauncher/build/outputs/apk -name "*.apk" | head -1)
echo "APK: $APK"
[ -n "$APK" ] || { echo "::error::no APK found"; exit 1; }
[ -d mc-seed/.minecraft ] || { echo "::error::mc-seed missing"; exit 1; }

adb wait-for-device
adb shell getprop ro.product.cpu.abi | tee "$OUT/abi.txt"
adb install -r "$APK" 2>&1 | tee "$OUT/install.txt"
grep -q "Success" "$OUT/install.txt" || { echo "::error::install failed"; exit 1; }
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher >/dev/null 2>&1 || true
adb shell pm disable-user --user 0 com.android.launcher3 >/dev/null 2>&1 || true
adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
adb shell settings put system accelerometer_rotation 0 || true
adb shell settings put system user_rotation 1 || true

shot() { adb exec-out screencap -p > "$OUT/$1.png" || true; echo "screenshot $1"; }
dump_ui() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  adb pull /sdcard/ui.xml "$OUT/ui-$1.xml" >/dev/null 2>&1 || true
}
tap_text() {
  dump_ui "tap"
  python3 - "$OUT/ui-tap.xml" "$1" <<'PY' > /tmp/tap.txt
import re, sys
try: xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
except Exception: sys.exit(1)
want = sys.argv[2].lower()
for m in re.finditer(r'(?:text|content-desc)="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if want in m.group(1).lower():
        print((int(m.group(2))+int(m.group(4)))//2, (int(m.group(3))+int(m.group(5)))//2)
        break
PY
  if [ -s /tmp/tap.txt ]; then
    read -r X Y < /tmp/tap.txt
    echo "tap '$1' at $X,$Y"
    adb shell input tap "$X" "$Y"
    sleep 3
    return 0
  fi
  echo "tap '$1': not found"
  return 1
}

# First launch: splash unpacks components/JRE (incl. lwjgl341).
adb logcat -c || true
adb shell am start -n "$PKG/$ACT" 2>&1 | tee "$OUT/launch.txt"
sleep 8
shot "01-launch"
# Immersive cling / ANR dialogs can appear late; keep dismissing and
# (re)starting the component install until the real home is reached.
for i in $(seq 1 8); do
  dump_ui home
  grep -qi "Skins" "$OUT/ui-home.xml" && break
  if grep -qi "isn't responding" "$OUT/ui-home.xml"; then
    tap_text "Close app" || tap_text "Wait" || true
    adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
    sleep 3
    continue
  fi
  tap_text "Got it" || true
  if tap_text "Agree and Install"; then
    for j in $(seq 1 16); do
      sleep 15
      shot "02-unpack-$j"
      dump_ui unpack
      grep -qi "Skins" "$OUT/ui-unpack.xml" && break
      grep -qi "Agree and Install" "$OUT/ui-unpack.xml" || break
    done
  fi
  sleep 3
done
shot "03-home"
dump_ui home
grep -qi "Skins" "$OUT/ui-home.xml" || { echo "::error::home not reached"; adb logcat -d > "$OUT/logcat.txt" 2>&1 || true; exit 1; }

# Seed offline account + settings + Minecraft files, then relaunch.
UUID="11111111-2222-3333-4444-555555555555"
adb shell am force-stop "$PKG" || true
sleep 2
python3 - <<PYEOF
import json
account = {
    "accessToken": "0", "clientToken": "0",
    "profileId": "00000000-0000-0000-0000-000000000000",
    "username": "Steve", "msaRefreshToken": "0",
    "accountType": "Local", "customSkin": False,
    "uniqueUUID": "$UUID",
}
open("/tmp/account.json", "w").write(json.dumps(account))
settings = [
    {"key": "currentAccount", "value": "$UUID"},
    {"key": "allocation", "value": "1536"},
    {"key": "checkLibraries", "value": "false"},
    {"key": "verifyManifest", "value": "false"},
    {"key": "versionIsolation", "value": "false"},
    {"key": "autoSetGameLanguage", "value": "false"},
    {"key": "localAccountReminders", "value": "false"},
    {"key": "notification_permission_request", "value": "true"},
    {"key": "launcherProfile", "value": "seed"},
]
open("/tmp/launcher_settings.json", "w").write(json.dumps(settings))
open("/tmp/profile_path.json", "w").write(json.dumps(
    {"seed": {"title": "Seed", "path": "/sdcard/TreeSeed"}}))
PYEOF
adb push /tmp/account.json /data/local/tmp/account.json >/dev/null
adb push /tmp/launcher_settings.json /data/local/tmp/launcher_settings.json >/dev/null
adb push /tmp/profile_path.json /data/local/tmp/profile_path.json >/dev/null
adb shell run-as "$PKG" cp /data/local/tmp/profile_path.json profile_path.json || { echo "::error::profile path seed failed"; exit 1; }
adb shell run-as "$PKG" mkdir -p files/accounts || true
adb shell run-as "$PKG" cp /data/local/tmp/account.json "files/accounts/$UUID" || { echo "::error::account seed failed"; exit 1; }
adb shell run-as "$PKG" cp /data/local/tmp/launcher_settings.json files/launcher_settings.json || { echo "::error::settings seed failed"; exit 1; }

EXT="/sdcard/TreeSeed"
echo "pushing Minecraft seed tar to $EXT/.minecraft ..."
tar -cf /tmp/mc-seed.tar -C mc-seed .minecraft
ls -la /tmp/mc-seed.tar
adb push /tmp/mc-seed.tar /data/local/tmp/mc-seed.tar 2>&1 | tail -3
adb shell mkdir -p "$EXT" || true
adb shell tar -xf /data/local/tmp/mc-seed.tar -C "$EXT" || { echo "::error::seed tar extract failed"; exit 1; }
adb shell ls "$EXT/.minecraft/versions/26.4.1" | tee "$OUT/seed-version.txt"
grep -q "26.4.1.jar" "$OUT/seed-version.txt" || { echo "::error::seed jar missing on device"; exit 1; }
adb shell run-as "$PKG" ls files/accounts | tee "$OUT/seed-account.txt" || true

adb logcat -c || true
adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
sleep 10
shot "04-home-seeded"
dump_ui home-seeded
cat "$OUT/ui-home-seeded.xml" | head -c 2000; echo

# Tap Play (home column). Try labels, then fall back to right-column tap.
if ! tap_text "Launch Game"; then
  if ! tap_text "Play"; then
    echo "Play label not found; tapping right column"
    adb shell input tap 2100 700 || true
    sleep 3
  fi
fi
shot "05-after-play-tap"

# Wait for title screen evidence in latestlog/logcat (up to ~8 minutes).
GAME_HOME="$EXT/.minecraft"
TITLE=0
for i in $(seq 1 32); do
  sleep 15
  adb shell cat "/sdcard/Android/data/$PKG/files/latestlog.txt" > "$OUT/latestlog.txt" 2>/dev/null || true
  adb shell run-as "$PKG" cat files/latestlog.txt >> "$OUT/latestlog.txt" 2>/dev/null || true
  adb shell cat "$GAME_HOME/logs/latest.log" >> "$OUT/latestlog.txt" 2>/dev/null || true
  adb logcat -d > "$OUT/logcat.txt" 2>&1 || true
  echo "wait $i: log bytes $(wc -c < "$OUT/latestlog.txt" 2>/dev/null || echo 0)"
  if grep -qiE "Setting user:|Backend library:|OpenGL|SDL support enabled|Created:.*atlas|title" "$OUT/latestlog.txt" "$OUT/logcat.txt" 2>/dev/null; then
    grep -iE "Setting user:|Backend library:|OpenGL|SDL|atlas" "$OUT/latestlog.txt" "$OUT/logcat.txt" 2>/dev/null | head -20
  fi
  if grep -q "Setting user:" "$OUT/latestlog.txt" 2>/dev/null \
     && adb shell pidof "$PKG:game" >/dev/null 2>&1; then
    # Give the title screen time to render after user setup.
    sleep 30
    TITLE=1
    break
  fi
  if grep -qiE "FATAL EXCEPTION|Fatal signal|UnsatisfiedLinkError|Could not create window|SDL_Init.*[Ee]rror" "$OUT/logcat.txt" "$OUT/latestlog.txt" 2>/dev/null; then
    echo "::error::fatal SDL/game error in log"
    grep -iE "FATAL|Fatal signal|UnsatisfiedLinkError|Could not create window|SDL" "$OUT/logcat.txt" "$OUT/latestlog.txt" | head -40
    shot "06-fatal"
    adb shell run-as "$PKG" ls -lR natives-sdl cache/natives lwjgl341-natives > "$OUT/native-dirs.txt" 2>&1 || true
    exit 1
  fi
done
shot "06-title"
adb shell dumpsys activity activities > "$OUT/activity.txt" 2>&1 || true
adb logcat -d > "$OUT/logcat.txt" 2>&1 || true
adb shell cat "/sdcard/Android/data/$PKG/files/latestlog.txt" > "$OUT/latestlog.txt" 2>/dev/null || true
adb shell run-as "$PKG" cat files/latestlog.txt >> "$OUT/latestlog.txt" 2>/dev/null || true
adb shell cat "$GAME_HOME/logs/latest.log" >> "$OUT/latestlog.txt" 2>/dev/null || true
adb shell "ls -t $GAME_HOME/crash-reports/ 2>/dev/null | head -1" > "$OUT/crash-name.txt" || true
CRASH=$(tr -d '\r' < "$OUT/crash-name.txt")
[ -n "$CRASH" ] && adb shell cat "$GAME_HOME/crash-reports/$CRASH" > "$OUT/crash-report.txt" 2>/dev/null || true
adb shell "cat $GAME_HOME/hs_err_pid*.log 2>/dev/null | head -n 200" > "$OUT/hs-err.txt" || true
adb shell run-as "$PKG" ls -lR natives-sdl cache/natives lwjgl341-natives > "$OUT/native-dirs.txt" 2>&1 || true
tail -100 "$OUT/latestlog.txt" || true

FAIL=0
[ "$TITLE" = "1" ] || { echo "::error::title screen not reached (no Setting user + game pid)"; FAIL=1; }
grep -qi "SDL" "$OUT/logcat.txt" || { echo "::error::no SDL evidence in logcat"; FAIL=1; }
if grep -qiE "Failed to create backend|No supported graphics backend|Java Exit code" "$OUT/latestlog.txt"; then
  echo "::error::graphics backend failed / game exited"; FAIL=1
fi
grep -qiE "opengl|GL4ES|libgl4es" "$OUT/latestlog.txt" "$OUT/logcat.txt" \
  || { echo "::error::no OpenGL evidence in logs"; FAIL=1; }
if grep -qi "preferredGraphicsBackend.*vulkan" "$OUT/latestlog.txt"; then
  echo "::error::Vulkan backend selected"; FAIL=1
fi

# Input proof: tap centre (Singleplayer area), then Esc/back, screenshot each.
adb shell input tap 1200 540 || true
sleep 5
shot "07-after-tap"
adb shell input keyevent 111 || true
sleep 3
shot "08-after-esc"
adb shell pidof "$PKG:game" | tee "$OUT/game-pid.txt" || true
[ -s "$OUT/game-pid.txt" ] || { echo "::error::game process died after input"; FAIL=1; }

if [ "$FAIL" != "0" ]; then
  echo "::error::SDL emulator proof failed"
  exit 1
fi
echo "SDL emulator proof passed"
