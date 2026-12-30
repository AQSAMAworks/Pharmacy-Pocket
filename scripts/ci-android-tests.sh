#!/usr/bin/env bash
# Runs the instrumentation tests from built APKs on the emulator that ci-emulator.sh started. Nothing is compiled.
set -euo pipefail
apks="${1:?Pass the folder of the APKs}"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
evidence="$PWD/ci-evidence"
mkdir -p "$evidence"
collect() {
  adb logcat -d > "$evidence/logcat.txt" 2>&1 || true
  adb exec-out screencap -p > "$evidence/device-final.png" || true
}
trap collect EXIT

adb install -r "$apks"/Pharmacy-Pocket-*-debug.apk
adb install -r "$apks/androidTest.apk"
# Installing sends broadcasts of its own. Let them finish before launching any test Activity.
timeout 60s adb shell cmd activity wait-for-broadcast-idle --flush-broadcast-loopers
adb shell am instrument -w -r com.aqsama.pharmacypocket.debug.test/androidx.test.runner.AndroidJUnitRunner \
  | tee "$evidence/instrumentation.txt"
# am instrument can exit zero even after a test failure or instrumentation crash.
grep -Eq '^OK \([1-9][0-9]* tests?\)' "$evidence/instrumentation.txt"
