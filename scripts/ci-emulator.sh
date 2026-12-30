#!/usr/bin/env bash
# Prepares and starts the CI emulator. `prepare` installs the system image, creates the device and
# takes it through its slow first boot; the workflow caches the result. `start` boots that device.
set -euo pipefail

image='system-images;android-35;default;x86_64'
avd=pharmacy-pocket-ci
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
# Runners set XDG_CONFIG_HOME, which would move new devices away from the path the workflow caches.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
evidence="$PWD/ci-evidence"
mkdir -p "$evidence"

wait_until() {
  local what="$1" seconds="$2"
  shift 2
  local deadline=$((SECONDS + seconds))
  until "$@"; do
    if ((SECONDS >= deadline)); then
      echo "::error::$what did not happen within $seconds seconds" >&2
      tail -n 40 "$evidence/emulator.txt" >&2 || true
      exit 1
    fi
    sleep 0.5
  done
}

booted() { [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
themed() { [[ "$(adb shell cmd overlay list --user 0 android 2>/dev/null)" == *'[x] com.android.systemui:dynamic'* ]]; }
stopped() { ! pgrep -f "qemu-system.*$avd" >/dev/null; }

boot() {
  nohup emulator -avd "$avd" -no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim \
    -camera-back none -no-metrics >"$evidence/emulator.txt" 2>&1 &
  wait_until 'Android boot' 300 booted
  # An overloaded boot can make the launcher miss its input deadline. Android then puts up a "Quickstep
  # isn't responding" dialog that keeps window focus from every later test. Tests still fail on their own crashes.
  adb shell settings put global hide_error_dialogs 1
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
}

prepare() {
  yes 2>/dev/null | sdkmanager --install emulator "$image" >/dev/null || true
  test -x "$ANDROID_HOME/emulator/emulator"
  echo no | avdmanager create avd --force --name "$avd" --package "$image" --device pixel_2 >/dev/null
  printf 'hw.cpu.ncore=%s\nhw.ramSize=3072\n' "$(nproc)" >>"$ANDROID_AVD_HOME/$avd.avd/config.ini"
  boot
  for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb shell settings put global "$setting" 0
  done
  # A fresh AOSP image applies its wallpaper color overlays after boot_completed. That asset-path change
  # recreates the Compose test host and discards setContent, so let it happen before the device is saved.
  wait_until 'The initial theme overlay' 60 themed
  timeout 60s adb shell cmd activity wait-for-broadcast-idle --flush-broadcast-loopers
  adb shell sync
  adb emu kill
  wait_until 'Emulator shutdown' 60 stopped
}

case "${1:-}" in
  prepare) prepare ;;
  start) boot ;;
  *) echo "Usage: $0 prepare|start" >&2; exit 2 ;;
esac
