#!/usr/bin/env bash
# Usage: bash ci/fixture/build.sh /path/to/fixture.apk
# Builds only the disposable test UI. It does not use the app's signing key.
set -euo pipefail
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME}}
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-36/android.jar"
src=$(cd "$(dirname "$0")" && pwd)
output=${1:?Specify the output APK path}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/generated" "$work/classes"
"$tools/aapt2" compile --dir "$src/res" -o "$work/res.zip"
"$tools/aapt2" link -o "$work/base.apk" -I "$platform" \
    --manifest "$src/AndroidManifest.xml" --java "$work/generated" "$work/res.zip"
javac --release 11 -cp "$platform" -d "$work/classes" "$src/"*.java \
    "$work/generated/dev/meowback/fixture/R.java"
"$tools/d8" --min-api 30 --lib "$platform" --output "$work" \
    "$work/classes/dev/meowback/fixture/"*.class
zip -q -j "$work/base.apk" "$work/classes.dex"
"$tools/zipalign" 4 "$work/base.apk" "$work/aligned.apk"
keytool -genkeypair -alias fixture -keyalg RSA -keysize 2048 -validity 10 \
    -keystore "$work/test.p12" -storepass android -dname "CN=Ephemeral Test Fixture"
"$tools/apksigner" sign --ks "$work/test.p12" --ks-pass pass:android \
    --out "$output" "$work/aligned.apk"
"$tools/apksigner" verify "$output"
