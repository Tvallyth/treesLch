#!/usr/bin/env bash
# Smoke test Tree Launcher on an emulator: install, launch, walk the main
# screens, try an offline account, capture screenshots + logcat.
# Best-effort navigation; hard-fails only on install failure, process death,
# or a FATAL EXCEPTION in our package.
set -u
PKG="com.treelaunch.zalith.debug"
ACT="com.treelaunch.zalith.ui.activity.SplashActivity"
OUT="emulator-artifacts"
mkdir -p "$OUT"
APK=$(find TreeLauncher/build/outputs/apk -name "*.apk" | head -1)
echo "APK: $APK"
[ -n "$APK" ] || { echo "::error::no APK found"; exit 1; }
ls -la "$APK" | tee "$OUT/apk.txt"

adb wait-for-device
adb shell getprop ro.build.version.release | tee "$OUT/android-version.txt"
adb shell getprop ro.product.cpu.abi | tee -a "$OUT/android-version.txt"

echo "Installing..."
adb install -r "$APK" 2>&1 | tee "$OUT/install.txt"
grep -q "Success" "$OUT/install.txt" || { echo "::error::install failed"; exit 1; }

adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
adb logcat -c || true

shot() { adb exec-out screencap -p > "$OUT/$1.png" || true; echo "screenshot $1"; }
dump_ui() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  adb pull /sdcard/ui.xml "$OUT/ui-$1.xml" >/dev/null 2>&1 || true
}
# tap first element whose text/content-desc contains $1 (case-insensitive)
tap_text() {
  dump_ui "tap"
  python3 - "$OUT/ui-tap.xml" "$1" <<'PY' > /tmp/tap.txt
import re, sys
try: xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
except Exception: sys.exit(1)
want = sys.argv[2].lower()
for m in re.finditer(r'(?:text|content-desc)="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if want in m.group(1).lower():
        x=(int(m.group(2))+int(m.group(4)))//2; y=(int(m.group(3))+int(m.group(5)))//2
        print(x, y); break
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
alive() { adb shell pidof "$PKG:launcher" >/dev/null 2>&1 || adb shell pidof "$PKG" >/dev/null 2>&1; }

echo "Launching..."
adb shell am start -n "$PKG/$ACT" 2>&1 | tee "$OUT/launch.txt"
# Splash unpacks JRE components on first run; give it time, screenshot along the way.
sleep 8
shot "01-launch"
tap_text "Got it" || true
tap_text "Wait" || true
sleep 2
shot "02-after-dialogs"
# First run: component/JRE install screen.
if tap_text "Agree and Install"; then
  for i in $(seq 1 12); do
    sleep 15
    shot "03-unpack-$i"
    alive && echo "alive unpack $((i*15))s" || echo "not alive unpack $((i*15))s"
    dump_ui unpack
    grep -qi "Agree and Install" "$OUT/ui-unpack.xml" || break
  done
fi
tap_text "Got it" || true
sleep 3
dump_ui home
adb shell dumpsys activity activities > "$OUT/activity-home.txt" 2>&1 || true
shot "10-home"

# Skin + About screens (labels from strings.xml: skin_changer_title="Skins",
# about_tab="About %s"; both buttons live on the home/launcher screen).
# Best-effort like the rest of the navigation: a missing label is logged,
# never a hard failure, and we always return to home afterwards.
if tap_text "Skins"; then
  shot "11-skin"
  dump_ui "skin"
  adb shell input keyevent 4 || true
  sleep 2
fi
if tap_text "About"; then
  shot "12-about"
  dump_ui "about"
  # About is a ViewPager; swipe once to capture the next info page too.
  adb shell input swipe 900 1200 200 1200 300 || true
  sleep 2
  shot "13-about-page2"
  adb shell input keyevent 4 || true
  sleep 2
fi
shot "14-home-after-skin-about"

# Walk main screens (labels guessed from launcher UI; best-effort).
for label in Account Accounts Profile Settings Download Downloads Versions Home; do
  if tap_text "$label"; then
    shot "20-$label"
    dump_ui "$label"
    adb shell input keyevent 4 || true
    sleep 2
  fi
done
shot "30-after-nav"

# Try creating an offline account.
if tap_text "Account" || tap_text "Profile" || tap_text "Add"; then
  shot "40-account"
  tap_text "Offline" || tap_text "Local" || tap_text "Add account" || tap_text "Create" || true
  shot "41-account-add"
  # Type a username into the first focused/visible text field.
  dump_ui account-form
  python3 - "$OUT/ui-account-form.xml" <<'PY' > /tmp/field.txt
import re, sys
try: xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
except Exception: sys.exit(1)
for m in re.finditer(r'class="android\.widget\.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    print((int(m.group(1))+int(m.group(3)))//2, (int(m.group(2))+int(m.group(4)))//2); break
PY
  if [ -s /tmp/field.txt ]; then
    read -r X Y < /tmp/field.txt
    adb shell input tap "$X" "$Y"; sleep 1
    adb shell input text "TreeTester"; sleep 1
    shot "42-account-typed"
    tap_text "Create" || tap_text "Login" || tap_text "Save" || tap_text "OK" || tap_text "Add" || true
    sleep 3
    shot "43-account-done"
  fi
fi

# JRE unpack evidence (debug build is debuggable, run-as works).
adb shell run-as "$PKG" ls files > "$OUT/app-files.txt" 2>&1 || true
adb shell run-as "$PKG" sh -c 'ls -la; du -sh files 2>/dev/null; find . -maxdepth 3 -iname "*jre*" 2>/dev/null | head -50' >> "$OUT/app-files.txt" 2>&1 || true
cat "$OUT/app-files.txt" || true

adb shell dumpsys activity activities > "$OUT/activity-final.txt" 2>&1 || true
adb logcat -d > "$OUT/logcat.txt" 2>&1 || true
grep -E "FATAL EXCEPTION|AndroidRuntime" -A 15 "$OUT/logcat.txt" > "$OUT/crashes.txt" || true
shot "50-final"

FAIL=0
if ! alive; then echo "::error::app process not alive at end"; FAIL=1; fi
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "treelaunch"; then echo "::error::FATAL EXCEPTION in app"; FAIL=1; fi
ls -la "$OUT"
exit $FAIL
