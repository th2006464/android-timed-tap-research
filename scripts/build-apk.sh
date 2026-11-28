#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

mode="${1:-debug}"
case "$mode" in
  debug|release) ;;
  *) echo "Usage: $0 [debug|release]" >&2; exit 2 ;;
esac

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk" ]]; then
  echo "Set ANDROID_SDK_ROOT to an Android SDK with platform 35 and build-tools 35.0.0." >&2
  exit 1
fi
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
if [[ ! -f "$platform" || ! -x "$tools/aapt2" ]]; then
  echo "Install Android SDK packages platforms;android-35 and build-tools;35.0.0." >&2
  exit 1
fi
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
out="$PWD/build"
mkdir -p "$out"
staging="$(mktemp -d "$out/staging.XXXXXXXX")"
trap 'rm -rf "$staging"' EXIT
mkdir -p "$staging"/{generated,classes,dex}

"$tools/aapt2" compile --dir app/src/main/res -o "$staging/resources.zip"
"$tools/aapt2" link --manifest app/src/main/AndroidManifest.xml -I "$platform" \
  --java "$staging/generated" -o "$staging/resources.apk" "$staging/resources.zip"
find app/src/main/java "$staging/generated" -name '*.java' > "$staging/sources"
javac --release 8 -Xlint:-options -classpath "$platform" -d "$staging/classes" @"$staging/sources"
jar cf "$staging/classes.jar" -C "$staging/classes" .
if [[ "$mode" == release ]]; then
  java -cp "$tools/lib/d8.jar" com.android.tools.r8.R8 --release --lib "$platform" \
    --min-api 24 --pg-conf app/r8-release.pro --pg-map-output "$staging/mapping.txt" \
    --output "$staging/dex" "$staging/classes.jar"
else
  "$tools/d8" --lib "$platform" --min-api 24 --output "$staging/dex" "$staging/classes.jar"
fi
(cd "$staging/dex" && zip -q "$staging/resources.apk" classes.dex)
"$tools/zipalign" -f 4 "$staging/resources.apk" "$staging/aligned.apk"

if [[ "$mode" == release ]]; then
  signing_dir="${MIAOSHA_SIGNING_DIR:-$HOME/.config/miaosha-signing}"
  keys="$signing_dir/release.p12"
  password="$signing_dir/password"
  if [[ ! -f "$keys" || ! -f "$password" ]]; then
    echo "Release signing files are missing from $signing_dir." >&2
    exit 1
  fi
  sign_args=(--ks "$keys" --ks-type PKCS12 --ks-key-alias miaosha-release
    --ks-pass "file:$password")
  apk="$out/miaosha-assistant-release.apk"
else
  debug_keys="${MIAOSHA_DEBUG_KEYSTORE:-$out/debug.keystore}"
  if [[ ! -f "$debug_keys" ]]; then
    keytool -genkeypair -keystore "$debug_keys" -storepass android -keypass android \
      -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug'
  fi
  sign_args=(--ks "$debug_keys" --ks-key-alias androiddebugkey
    --ks-pass pass:android --key-pass pass:android)
  apk="$out/miaosha-assistant.apk"
fi
"$tools/apksigner" sign "${sign_args[@]}" --out "$staging/signed.apk" "$staging/aligned.apk"
"$tools/apksigner" verify "$staging/signed.apk"
if [[ "$mode" == release ]]; then cp "$staging/mapping.txt" "$out/release-mapping.txt"; fi
mv "$staging/signed.apk" "$apk"
printf '%s\n' "$apk"
