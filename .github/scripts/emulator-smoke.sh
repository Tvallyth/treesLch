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

# Landscape like a real phone in game, and seed example skins so the skin
# showcase/library screenshots show real content instead of an empty screen.
adb shell settings put system accelerometer_rotation 0 || true
adb shell settings put system user_rotation 1 || true
python3 - << 'PYEOF'
import struct,zlib,json,os
def png(path,body,arms,legs,hair):
    W=H=64; px=[[ (0,0,0,0)]*W for _ in range(H)]
    def rect(x,y,w,h,c):
        for yy in range(y,y+h):
            for xx in range(x,x+w): px[yy][xx]=c
    skin=(198,150,110,255)
    rect(8,8,8,8,skin); rect(24,8,8,8,skin); rect(0,8,8,8,skin); rect(16,8,8,8,skin)
    rect(40,8,8,8,hair); rect(56,8,8,8,hair); rect(32,8,8,8,hair); rect(48,8,8,8,hair); rect(8,0,8,8,hair); rect(40,0,8,8,hair)
    rect(9,11,2,2,(40,30,90,255)); rect(13,11,2,2,(40,30,90,255))
    dark=tuple(max(0,c-60) for c in body[:3])+(255,)
    rect(16,20,4,12,dark); rect(28,20,4,12,dark); rect(16,36,4,12,dark); rect(28,36,4,12,dark)
    dark=tuple(max(0,c-60) for c in body[:3])+(255,)
    rect(16,20,4,12,dark); rect(28,20,4,12,dark); rect(16,36,4,12,dark); rect(28,36,4,12,dark)
    rect(20,20,8,12,body); rect(32,20,8,12,body); rect(20,36,8,12,body); rect(32,36,8,12,body)
    rect(20,16,8,4,body); rect(20,32,8,4,body)
    rect(20,16,8,4,body); rect(20,32,8,4,body)
    for (x,y) in [(44,20),(36,52),(44,36),(52,52)]: rect(x,y,4,12,arms)
    for (x,y) in [(52,20),(44,52),(52,36),(60,52)]: rect(x,y,4,12,arms)
    for (x,y) in [(4,20),(20,52),(4,36),(4,52)]: rect(x,y,4,12,legs)
    for (x,y) in [(12,20),(28,52),(12,36),(12,52)]: rect(x,y,4,12,legs)
    raw=b''.join(b'\x00'+b''.join(struct.pack('4B',*c) for c in row) for row in px)
    def chunk(t,d): return struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d)&0xffffffff)
    data=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',W,H,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b'')
    open(path,'wb').write(data)
os.makedirs('/tmp/seedskins',exist_ok=True)
entries=[]
for i,(name,model,body) in enumerate([('Crimson Classic','classic',(190,30,40,255)),('Ocean Slim','slim',(30,90,200,255)),('Forest Classic','classic',(35,140,70,255))]):
    fn=f'seed{i}.png'; png('/tmp/seedskins/'+fn,body,body,(35,35,45,255),(45,30,20,255))
    entries.append({"id":f"seed-{i}","name":name,"fileName":fn,"addedAt":1700000000000+i,"appliedAccounts":[],"model":model})
open('/tmp/seedskins/index.json','w').write(json.dumps(entries))
PYEOF
adb push /tmp/seedskins /data/local/tmp/seedskins >/dev/null 2>&1 || true
adb shell run-as "$PKG" mkdir -p files/user_skin_lib || true
adb shell run-as "$PKG" cp /data/local/tmp/seedskins/seed0.png /data/local/tmp/seedskins/seed1.png /data/local/tmp/seedskins/seed2.png /data/local/tmp/seedskins/index.json files/user_skin_lib/ || true
adb shell run-as "$PKG" ls -la files/user_skin_lib || true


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
  sleep 2
  shot "11-skin"
  # Drag-rotate the 3D preview: swipe across the preview panel (left 40%).
  adb shell input swipe 700 500 250 500 400 || true
  sleep 1
  shot "11b-skin-rotated"
  adb shell input swipe 700 500 150 500 400 || true
  sleep 1
  shot "11c-skin-back"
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
