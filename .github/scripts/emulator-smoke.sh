#!/usr/bin/env bash
# Smoke test Tree Launcher on an emulator: install, launch, walk the main
# screens, try an offline account, capture screenshots + logcat.
# Best-effort navigation; hard-fails only on install failure, process death,
# or a FATAL EXCEPTION in our package.
set -u
PKG="com.treelaunch.zalith.debug"
ACT="com.treelaunch.zalith.ui.activity.SplashActivity"
OUT="emulator-artifacts"
VOXEL_FAIL=0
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
# Pixel Launcher ANRs on loaded runners and its dialog blocks first-run
# install; it is not needed for this test.
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher >/dev/null 2>&1 || true
adb shell pm disable-user --user 0 com.android.launcher3 >/dev/null 2>&1 || true
adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
adb logcat -c || true

# Landscape like a real phone in game, and seed example skins so the skin
# showcase/library screenshots show real content instead of an empty screen.
adb shell settings put system accelerometer_rotation 0 || true
adb shell settings put system user_rotation 1 || true
python3 - << 'PYEOF'
import struct,zlib,json,os
def png(path,height,model,overlay_alpha):
    W=64; H=height; px=[[(0,0,0,0)]*W for _ in range(H)]
    def rect(x,y,w,h,c):
        for yy in range(y,min(H,y+h)):
            for xx in range(x,min(W,x+w)): px[yy][xx]=c
    skin=(198,150,110,255); hair=(45,30,20,255)
    red=(205,35,45,255); blue=(35,80,210,255); green=(35,170,80,255); yellow=(240,190,35,255)
    orange=(240,120,30,255); purple=(135,60,190,255); pants=(35,45,80,255)
    rect(0,0,32,16,skin); rect(24,8,8,8,hair); rect(0,8,8,8,green); rect(16,8,8,8,yellow)
    rect(9,11,2,2,(25,25,70,255)); rect(13,11,2,2,(25,25,70,255))
    rect(16,16,24,16,red); rect(32,20,8,12,blue); rect(16,20,4,12,green); rect(28,20,4,12,yellow)
    rect(40,16,16,16,orange); rect(52,20,4,12,purple)
    rect(0,16,16,16,pants); rect(12,20,4,12,blue)
    if H == 64:
        rect(32,48,16,16,orange); rect(44,52,4,12,purple)
        rect(16,48,16,16,pants); rect(28,52,4,12,blue)
    if overlay_alpha:
        def oc(c): return c[:3]+(overlay_alpha,)
        for yy in range(16):
            for xx in range(32,64):
                if (xx+yy) % 2 == 0: px[yy][xx]=oc(hair)
        if H == 64:
            rect(16,32,24,16,oc((120,20,30,255)))
            for xx in range(20,28,2): rect(xx,36,1,12,oc(yellow))
            rect(40,32,16,16,oc((120,20,30,255)))
            rect(48,48,16,16,oc((120,20,30,255)))
            rect(0,32,16,16,oc((20,20,30,255)))
            rect(0,48,16,16,oc((20,20,30,255)))
    if model == 'slim':
        for (x,y) in [(54,16),(54,32),(62,48)]:
            rect(x,y,2,16,(0,0,0,0))
    raw=b''.join(b'\x00'+b''.join(struct.pack('4B',*c) for c in row) for row in px)
    def chunk(t,d): return struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d)&0xffffffff)
    data=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',W,H,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b'')
    open(path,'wb').write(data)
os.makedirs('/tmp/seedskins',exist_ok=True)
specs=[('SeedClassic',64,'classic',255),('SeedSlim',64,'slim',255),
       ('SeedLegacy',32,'classic',255),('SeedTransparent',64,'classic',0),
       ('SeedSemi',64,'classic',128)]
entries=[]
for i,(name,height,model,alpha) in enumerate(specs):
    fn=f'seed{i}.png'; png('/tmp/seedskins/'+fn,height,model,alpha)
    entries.append({"id":f"seed-{i}","name":name,"fileName":fn,
                    "addedAt":1700000000000+i,"appliedAccounts":[],"model":model})
open('/tmp/seedskins/index.json','w').write(json.dumps(entries))
PYEOF
adb push /tmp/seedskins /data/local/tmp/seedskins >/dev/null || VOXEL_FAIL=1
adb shell run-as "$PKG" mkdir -p files/user_skin_lib || VOXEL_FAIL=1
adb shell run-as "$PKG" cp /data/local/tmp/seedskins/seed0.png /data/local/tmp/seedskins/seed1.png /data/local/tmp/seedskins/seed2.png /data/local/tmp/seedskins/seed3.png /data/local/tmp/seedskins/seed4.png /data/local/tmp/seedskins/index.json files/user_skin_lib/ || VOXEL_FAIL=1
adb shell run-as "$PKG" ls files/user_skin_lib | tee "$OUT/seed-skins.txt" || VOXEL_FAIL=1
for f in seed0.png seed1.png seed2.png seed3.png seed4.png index.json; do
  grep -qx "$f" "$OUT/seed-skins.txt" || { echo "::error::seed file missing: $f"; VOXEL_FAIL=1; }
done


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
# tap element whose text/content-desc equals $1 exactly (case-insensitive);
# needed when a hint sentence contains the button label as a substring.
tap_exact() {
  dump_ui "tap"
  python3 - "$OUT/ui-tap.xml" "$1" <<'PY' > /tmp/tap.txt
import re, sys
try: xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
except Exception: sys.exit(1)
want = sys.argv[2].lower()
for m in re.finditer(r'(?:text|content-desc)="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if m.group(1).strip().lower() == want:
        x=(int(m.group(2))+int(m.group(4)))//2; y=(int(m.group(3))+int(m.group(5)))//2
        print(x, y); break
PY
  if [ -s /tmp/tap.txt ]; then
    read -r X Y < /tmp/tap.txt
    echo "tap exact '$1' at $X,$Y"
    adb shell input tap "$X" "$Y"
    sleep 3
    return 0
  fi
  echo "tap exact '$1': not found"
  return 1
}
alive() { adb shell pidof "$PKG:launcher" >/dev/null 2>&1 || adb shell pidof "$PKG" >/dev/null 2>&1; }
# Pixel Launcher ANR dialog steals focus on loaded emulator runners and the
# install screen never progresses behind it. Dismiss + bring app to front.
dismiss_anr() {
  dump_ui anr
  if grep -qi "isn't responding" "$OUT/ui-anr.xml"; then
    echo "ANR dialog detected, dismissing"
    tap_text "Close app" || tap_text "Wait" || true
    sleep 2
    adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
    sleep 3
  fi
}
tap_seed() {
  dump_ui "tap-seed"
  python3 - "$OUT/ui-tap-seed.xml" "$1" <<'PY' > /tmp/tap.txt
import re, sys
try: xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
except Exception: sys.exit(1)
want = sys.argv[2].lower()
for m in re.finditer(r'(?:text|content-desc)="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    x=(int(m.group(2))+int(m.group(4)))//2; y=(int(m.group(3))+int(m.group(5)))//2
    if want in m.group(1).lower() and x > 960:
        print(x, y); break
PY
  if [ -s /tmp/tap.txt ]; then
    read -r X Y < /tmp/tap.txt
    echo "tap seed '$1' at $X,$Y"
    adb shell input tap "$X" "$Y"
    sleep 2
    return 0
  fi
  echo "tap seed '$1': not found in grid"
  return 1
}
voxel_mesh_count() { adb logcat -d 2>/dev/null | grep -c "VOXEL_MESH" || true; }

echo "Launching..."
adb shell am start -n "$PKG/$ACT" 2>&1 | tee "$OUT/launch.txt"
# Splash unpacks JRE components on first run; give it time, screenshot along the way.
sleep 8
shot "01-launch"
tap_text "Got it" || true
dismiss_anr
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
# Pixel Launcher ANR dialog can appear late and block the install screen;
# dismiss and retry the component install until the real home is reached.
for i in $(seq 1 6); do
  dump_ui home
  grep -qi "Skins" "$OUT/ui-home.xml" && break
  dismiss_anr
  if tap_text "Agree and Install"; then
    for j in $(seq 1 12); do
      sleep 15
      shot "03-unpack-retry-$j"
      dismiss_anr
      dump_ui unpack
      grep -qi "Agree and Install" "$OUT/ui-unpack.xml" || break
    done
  fi
  sleep 3
done
sleep 3
dump_ui home
adb shell dumpsys activity activities > "$OUT/activity-home.txt" 2>&1 || true
shot "10-home"
# v1.28.1: TEngine must be a visible home entry (after About), and merely
# reaching home must already have seeded files/mobileglues/config.json --
# before any dialog, Confirm, save, launch, or plugin scan.
TENGINE_FAIL=0
grep -q 'text="TEngine (MobileGlues)"' "$OUT/ui-home.xml" \
  || { echo "::error::TEngine home entry not visible on home screen"; TENGINE_FAIL=1; }
adb shell run-as "$PKG" cat files/mobileglues/config.json > "$OUT/tengine-config-at-home.json" 2>&1 || true
cat "$OUT/tengine-config-at-home.json" || true
grep -q '"enableANGLE"' "$OUT/tengine-config-at-home.json" \
  || { echo "::error::files/mobileglues/config.json not seeded at home"; TENGINE_FAIL=1; }

# Skin voxel viewer: hard-fail stage. Four drag angles, five seed skins
# (classic/slim/legacy/transparent/semi), mesh/frame log contract, PID
# stability, and HOME->resume while still on the Skins screen.
adb logcat -c || true
VOXEL_PID_BEFORE=$(adb shell pidof "$PKG:launcher" 2>/dev/null || adb shell pidof "$PKG" 2>/dev/null || true)
if tap_text "Skins"; then
  for i in $(seq 1 10); do
    [ "$(voxel_mesh_count)" -ge 1 ] && break
    sleep 1
  done
  shot "11-skin"
  shot "11a-voxel-initial"
  adb shell input swipe 390 420 590 420 2500 || true
  sleep 1; shot "11b-voxel-side"
  adb shell input swipe 390 420 590 420 2500 || true
  sleep 1; shot "11c-voxel-back"
  adb shell input swipe 390 420 590 420 2500 || true
  sleep 1; shot "11d-voxel-other-side"
  dump_ui "skin"
  tap_seed "SeedSlim" || VOXEL_FAIL=1
  shot "11e-voxel-slim"
  tap_seed "SeedLegacy" || VOXEL_FAIL=1
  shot "11f-voxel-legacy"
  adb shell input swipe 1700 800 1700 320 800 || true
  sleep 1
  adb shell input swipe 1700 800 1700 320 800 || true
  sleep 1
  shot "11g0-voxel-grid-row2"
  tap_seed "SeedTransparent" || VOXEL_FAIL=1
  sleep 3
  shot "11g-voxel-transparent"
  tap_seed "SeedSemi" || VOXEL_FAIL=1
  sleep 3
  shot "11h-voxel-semi"
  MESH_BEFORE_RESUME=$(voxel_mesh_count)
  adb shell input keyevent 3 || true
  sleep 1
  adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
  sleep 3
  shot "11j-voxel-after-resume"
  adb logcat -d > "$OUT/voxel-logcat.txt" 2>&1 || true
  grep -E "VOXEL_MESH|VOXEL_FRAME|VOXEL_YAW" "$OUT/voxel-logcat.txt" > "$OUT/voxel-log.txt" || true
  cat "$OUT/voxel-log.txt" || true
  MESH_COUNT=$(grep -c "VOXEL_MESH" "$OUT/voxel-log.txt" || true)
  [ "$MESH_COUNT" -ge 5 ] || { echo "::error::VOXEL_MESH count $MESH_COUNT < 5"; VOXEL_FAIL=1; }
  grep -q "model=slim" "$OUT/voxel-log.txt" || { echo "::error::no slim VOXEL_MESH"; VOXEL_FAIL=1; }
  grep -q "skin=SeedTransparent" "$OUT/voxel-log.txt" || { echo "::error::SeedTransparent mesh missing"; VOXEL_FAIL=1; }
  grep -q "skin=SeedSemi" "$OUT/voxel-log.txt" || { echo "::error::SeedSemi mesh missing"; VOXEL_FAIL=1; }
  grep -q "transparentOverlayPixels=[1-9]" "$OUT/voxel-log.txt" || { echo "::error::no semi-transparent overlay pixels"; VOXEL_FAIL=1; }
  grep -q "layout=compact" "$OUT/voxel-log.txt" || { echo "::error::no compact VOXEL_MESH"; VOXEL_FAIL=1; }
  grep -q "VOXEL_FRAME firstDraw glError=0" "$OUT/voxel-log.txt" || { echo "::error::no clean VOXEL_FRAME"; VOXEL_FAIL=1; }
  if grep -Eq "vertices=0( |$)" "$OUT/voxel-log.txt"; then echo "::error::empty voxel mesh"; VOXEL_FAIL=1; fi
  MESH_AFTER_RESUME=$(grep -c "VOXEL_MESH" "$OUT/voxel-log.txt" || true)
  [ "$MESH_AFTER_RESUME" -gt "$MESH_BEFORE_RESUME" ] || { echo "::error::voxel mesh not recreated after resume"; VOXEL_FAIL=1; }
  VOXEL_PID_AFTER=$(adb shell pidof "$PKG:launcher" 2>/dev/null || adb shell pidof "$PKG" 2>/dev/null || true)
  if [ -n "$VOXEL_PID_BEFORE" ] && [ "$VOXEL_PID_BEFORE" != "$VOXEL_PID_AFTER" ]; then
    echo "::error::launcher PID changed during skin walk: $VOXEL_PID_BEFORE -> $VOXEL_PID_AFTER"
    VOXEL_FAIL=1
  fi
  adb shell input keyevent 4 || true
  sleep 2
else
  echo "::error::Skins screen not reachable"
  VOXEL_FAIL=1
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

# TEngine: open from the HOME entry with an exact tap (the duplicate
# Settings > Video config row was removed in v1.28.2 and is checked
# afterwards). Dialog state must match the
# device ABI: built-in MobileGlues is arm64-only, so on the x86_64 emulator
# it must say unavailable, never claim built-in readiness.
DEVICE_ABI="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
echo "device abi: $DEVICE_ABI" | tee "$OUT/tengine.txt"
shot "14b-home-before-tengine"
dump_ui "home-before-tengine"
grep -q 'text="TEngine (MobileGlues)"' "$OUT/ui-home-before-tengine.xml" \
  || { echo "::error::TEngine home entry missing before tap"; TENGINE_FAIL=1; }
if tap_exact "TEngine (MobileGlues)"; then
  sleep 2; shot "18-tengine-dialog"; dump_ui "tengine"
  # Config must already exist BEFORE Confirm is ever tapped.
  adb shell run-as "$PKG" cat files/mobileglues/config.json > "$OUT/tengine-config-before-confirm.json" 2>&1 || true
  grep -q '"enableANGLE"' "$OUT/tengine-config-before-confirm.json" \
    || { echo "::error::config.json missing before Confirm"; TENGINE_FAIL=1; }
  if [ "$DEVICE_ABI" = "arm64-v8a" ]; then
    grep -q "Built-in TEngine (MobileGlues) is ready" "$OUT/ui-tengine.xml" \
      || { echo "::error::arm64 dialog does not report built-in ready"; TENGINE_FAIL=1; }
  else
    grep -q "not available on this device" "$OUT/ui-tengine.xml" \
      || { echo "::error::non-arm64 dialog does not report built-in unavailable"; TENGINE_FAIL=1; }
    if grep -q "Built-in TEngine (MobileGlues) is ready" "$OUT/ui-tengine.xml"; then
      echo "::error::non-arm64 dialog falsely claims built-in ready"; TENGINE_FAIL=1
    fi
  fi
  grep -q "LGPL" "$OUT/ui-tengine.xml" \
    || { echo "::error::LGPL credit/source offer missing in dialog"; TENGINE_FAIL=1; }
  grep -q "GPU:" "$OUT/ui-tengine.xml" \
    || { echo "::error::GPU detection line missing in dialog"; TENGINE_FAIL=1; }
  grep -q "Diagnostics:" "$OUT/ui-tengine.xml" \
    || { echo "::error::diagnostics line missing in dialog"; TENGINE_FAIL=1; }
  grep -q "Sodium" "$OUT/ui-tengine.xml" \
    || { echo "::error::Sodium opt-in section missing in dialog"; TENGINE_FAIL=1; }
  grep -q "not bundled" "$OUT/ui-tengine.xml" \
    || { echo "::error::Sodium not-bundled explanation missing"; TENGINE_FAIL=1; }
  if grep -q 'text="Enable OpenGL 4.3 extensions"' "$OUT/ui-tengine.xml"; then
    echo "::error::legacy GL43 switch still offered"; TENGINE_FAIL=1
  fi
  # Scroll until the preset row is reachable (dialog grew in v1.28.1).
  for i in 1 2 3 4 5 6 7 8; do
    dump_ui "tengine-scroll"
    grep -q 'text="Safe"' "$OUT/ui-tengine-scroll.xml" && break
    adb shell input swipe 1200 820 1200 280 400 || true; sleep 1
  done
  shot "18b-tengine-presets"; dump_ui "tengine-presets"
  tap_text "Pengaturan lanjutan" || true; sleep 1; dump_ui "tengine-presets"
  grep -q "MultiDraw" "$OUT/ui-tengine-presets.xml" \
    || { echo "::error::MultiDraw status missing in dialog"; TENGINE_FAIL=1; }
  if tap_exact "Safe"; then
    sleep 1; dump_ui "tengine-safe"
    grep -q "preset ready" "$OUT/ui-tengine-safe.xml" \
      || { echo "::error::Safe preset did not apply"; TENGINE_FAIL=1; }
  else
    echo "::error::Safe preset button not reachable"; TENGINE_FAIL=1
  fi
  tap_exact "Confirm" || tap_text "Confirm" || true; sleep 2; shot "19-tengine-saved"
else
  echo "::error::TEngine home entry not tappable"; TENGINE_FAIL=1
fi
adb shell run-as "$PKG" cat files/mobileglues/config.json > "$OUT/tengine-config.json" 2>&1 || true
cat "$OUT/tengine-config.json" || true
grep -q "enableANGLE" "$OUT/tengine-config.json" \
  || { echo "::error::TEngine config.json not saved to app-private dir"; TENGINE_FAIL=1; }
grep -q '"enableExtComputeShader": 0' "$OUT/tengine-config.json" \
  || { echo "::error::Safe preset config does not disable compute shader"; TENGINE_FAIL=1; }
grep -q '"enableNoError": 0' "$OUT/tengine-config.json" \
  || { echo "::error::Safe preset config enableNoError is not Auto (0)"; TENGINE_FAIL=1; }
if grep -q "enableExtGL43" "$OUT/tengine-config.json"; then
  echo "::error::legacy enableExtGL43 written to config"; TENGINE_FAIL=1
fi
# Settings > Video must NOT duplicate the TEngine config row any more
# (single entry point on home), but the Renderer selector must remain so
# TEngine (MobileGlues) stays selectable as a renderer.
adb shell input tap 2280 60 || true
sleep 2; shot "16-settings"
tap_text "Video" || true; sleep 2; shot "17-video-settings"
dump_ui "video-settings"
if grep -q "Configure MobileGlues rendering, cache and logs" "$OUT/ui-video-settings.xml"; then
  echo "::error::duplicate TEngine config row still in Video Settings"; TENGINE_FAIL=1
fi
grep -q 'text="Renderer"' "$OUT/ui-video-settings.xml" \
  || { echo "::error::Renderer selector missing from Video Settings"; TENGINE_FAIL=1; }
adb shell input keyevent 4 || true; sleep 1
adb shell input keyevent 4 || true; sleep 1


# Stage-1 lifecycle stress: hammer HOME -> resume. Plugin scanning must stay
# off the main thread and coalesce, so resumes stay responsive and crash-free.
for i in 1 2 3 4 5; do
  adb shell input keyevent 3 || true   # HOME
  sleep 1
  adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
  sleep 2
  alive && echo "alive after resume cycle $i" || echo "NOT alive after resume cycle $i"
done
shot "15-home-after-resume-stress"
dump_ui "after-resume-stress"
# Plugin-scan evidence: background scans + cache hits, and no token-shaped
# strings in logcat (accessToken=<value> must never be logged).
adb logcat -d > "$OUT/logcat-after-stress.txt" 2>&1 || true
grep -E "PluginLoader|Plugin scan|Plugin set unchanged" "$OUT/logcat-after-stress.txt" > "$OUT/plugin-scan.txt" || true
cat "$OUT/plugin-scan.txt" || true
if grep -Eq -- "--accessToken=[A-Za-z0-9._-]{8,}|--access-token=[A-Za-z0-9._-]{8,}" "$OUT/logcat-after-stress.txt"; then
  echo "::error::access token found in logcat"
  echo "TOKEN LEAK IN LOGCAT" > "$OUT/token-leak.txt"
else
  echo "no access token in logcat" | tee "$OUT/token-leak.txt"
fi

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

FAIL=$VOXEL_FAIL
if [ "${TENGINE_FAIL:-0}" != "0" ]; then FAIL=1; fi
if ! alive; then echo "::error::app process not alive at end"; FAIL=1; fi
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "treelaunch"; then echo "::error::FATAL EXCEPTION in app"; FAIL=1; fi
if grep -Eq "Fatal signal|SIGSEGV" "$OUT/logcat.txt"; then echo "::error::native fatal signal in logcat"; FAIL=1; fi
if grep -q "TOKEN LEAK" "$OUT/token-leak.txt" 2>/dev/null; then FAIL=1; fi
ls -la "$OUT"
exit $FAIL
