#!/bin/bash
# Gets a running Waydroid session ready for the D-pad test: connects adb, (optionally) sets the screen size, installs the YAACC debug APK,
# lets the app run in the background and show notifications, so no system dialog is in the way.
# usage: waydroid-setup.sh [path/to/yaacc-debug.apk]
# environment: WAYDROID_IP (if `waydroid status` does not show it), DPAD_WM_SIZE (e.g. 1280x720),
#              WAYDROID_PUSH_KEY=1 (when adb says 'unauthorized' and no dialog shows up: trusts your adb key inside the container, sudo)
# afterwards:  export ANDROID_SERIAL=<the printed serial>; export ADB=$(command -v adb)
set -eu
apk=${1:-}
ip=${WAYDROID_IP:-$(waydroid status 2>/dev/null | sed -n 's/^IP address:[[:space:]]*//p' | head -1)}
if [ -z "$ip" ]; then
  echo "No IP address of the Waydroid container: is the session running (waydroid session start; waydroid show-full-ui)?" >&2
  echo "Set WAYDROID_IP=... by hand if 'waydroid status' does not print it." >&2
  exit 1
fi
serial="$ip:5555"
adb connect "$serial"
a() { timeout 180 adb -s "$serial" "$@"; }
# the state of the device, not a silent wait: "unauthorized" means Android asks "Allow USB debugging?" in the Waydroid window
state=""
push_key() {
  # trust the adb key of this computer inside the container (what the "Allow USB debugging?" dialog does): needs sudo
  pub="${ADB_KEY_PUB:-$HOME/.android/adbkey.pub}"
  [ -f "$pub" ] || { echo "no adb key at $pub (run 'adb start-server' once, or set ADB_KEY_PUB)" >&2; return 1; }
  echo "adding $pub to /data/misc/adb/adb_keys in the Waydroid container (sudo)"
  sudo waydroid shell -- sh -c "mkdir -p /data/misc/adb && echo '$(cat "$pub")' >> /data/misc/adb/adb_keys && chmod 640 /data/misc/adb/adb_keys"
  adb disconnect "$serial" >/dev/null; adb connect "$serial" >/dev/null
}
for i in $(seq 1 30); do
  state=$(adb -s "$serial" get-state 2>&1 || true)
  case "$state" in *unauthorized*) state=unauthorized ;; *offline*) state=offline ;; *"not found"*|*"no devices"*) state=unknown ;; esac
  [ "$state" = "device" ] && break
  if [ "$state" = "unauthorized" ] && [ "$i" = 4 ] && [ -n "${WAYDROID_PUSH_KEY:-}" ]; then push_key || true; fi
  if [ "$state" = "offline" ] && [ "$i" = 3 ]; then adb disconnect "$serial" >/dev/null; adb connect "$serial" >/dev/null; fi
  echo "adb state of $serial: ${state:-unknown} (waiting, $i/30) - if the Waydroid window asks 'Allow USB debugging?', tick 'Always allow' and press Allow"
  sleep 2
done
if [ "$state" != "device" ]; then
  echo "The device did not come up (state: ${state:-unknown}). 'adb devices -l' shows the state; 'adb kill-server && adb connect $serial' starts again." >&2
  [ "$state" = "unauthorized" ] && echo "Unauthorized: accept the dialog in the Waydroid window, or run again with WAYDROID_PUSH_KEY=1 (adds your adb key to the container with sudo)." >&2
  exit 1
fi
echo "connected: Android $(a shell getprop ro.build.version.release), SDK $(a shell getprop ro.build.version.sdk)"
if [ -n "${DPAD_WM_SIZE:-}" ]; then
  a shell wm size "$DPAD_WM_SIZE"
fi
echo "screen: $(a shell wm size | tr '\n' ' ')"
size=$(a shell wm size | tail -1 | sed 's/.*: *//' | tr -d '\r')
w=${size%x*}; h=${size#*x}
if [ "$w" -lt "$h" ]; then echo "WARNING: the screen is portrait; the D-pad test was written for landscape (DPAD_WM_SIZE=1280x720)." >&2; fi
a shell settings put global window_animation_scale 0
a shell settings put global transition_animation_scale 0
a shell settings put global animator_duration_scale 0
if [ -n "$apk" ]; then a install -r "$apk"; fi
a shell pm grant de.yaacc android.permission.POST_NOTIFICATIONS 2>/dev/null || true
a shell dumpsys deviceidle whitelist +de.yaacc >/dev/null 2>&1 || true
# the server of the rig is found by SSDP: show the network the container is on
echo "the host side of the network of the container:"; ip -4 -o addr show waydroid0 2>/dev/null || echo "  (no interface waydroid0 found: find yours with 'ip addr')"
echo
echo "export ANDROID_SERIAL=$serial ADB=$(command -v adb)"
