#!/usr/bin/env bash
# Builds what .github/workflows/release.yml signs. It runs in the checked-out source, which may be an older commit than
# this file, and leaves its APK in out/unsigned. The workflow says what to build: NAME, VERSION, CODE, PREVIEW, ABIS
# and BUNDLE.
set -euo pipefail
kind=release package=com.aqsama.pharmacypocket
[ "$PREVIEW" != true ] || kind=preview package="$package.native"
tasks=("assemble${kind^}")
[ "$BUNDLE" != true ] || tasks+=("bundle${kind^}")
app=native-android/app/build
rm -rf "$app/outputs" out
# CI has linted every merged commit; only what is published is held to the release lint again.
skip=(); [ "$PREVIEW" != true ] || skip=(-x lintVitalPreview)
(cd native-android && ./gradlew "${tasks[@]}" "${skip[@]}" --stacktrace \
  -PversionCode="$CODE" -PversionName="$VERSION" -Ppharmacy.abis="$ABIS")

mkdir -p out/unsigned
cp "$app/outputs/apk/$kind/"*.apk "out/unsigned/$NAME.apk"
[ "$BUNDLE" != true ] || cp "$app/outputs/bundle/$kind/"*.aab "out/unsigned/$NAME.aab"
cp "$app/outputs/mapping/$kind/mapping.txt" out/mapping.txt
echo "package=$package" >> "$GITHUB_OUTPUT"
