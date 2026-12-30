#!/usr/bin/env bash
# Everything CI checks without a device: the scripts' own tests, then the app in one Gradle run, so that nothing is
# compiled twice and what did not change is skipped.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 -B -m unittest discover -s scripts -p 'test_*.py'
cd native-android
./gradlew --continue --stacktrace --profile -Ppharmacy.testForks="$(($(nproc) / 2))" \
  assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug
