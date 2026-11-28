#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ $# -ne 1 || ! -f "$1" ]]; then
  echo "Usage: $0 RELEASE_NOTES_FILE (path relative to the repository or absolute)" >&2
  exit 2
fi
notes="$1"
if [[ -n "$(git status --porcelain)" ]]; then
  echo "Commit source changes before publishing." >&2
  exit 1
fi

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk" ]]; then
  echo "Set ANDROID_SDK_ROOT before publishing." >&2
  exit 1
fi
tools="$sdk/build-tools/35.0.0"
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi

scripts/test.sh
scripts/build-apk.sh release
apk="build/miaosha-assistant-release.apk"
certs="$("$tools/apksigner" verify --print-certs "$apk")"
expected="$(cat app/release-cert.sha256)"
actual="$(awk -F ': ' '/^Signer #1 certificate SHA-256 digest:/ {print $2}' <<< "$certs")"
if [[ "$actual" != "$expected" ]]; then
  echo "APK signing certificate differs from the pinned release certificate." >&2
  exit 1
fi
badging="$("$tools/aapt2" dump badging "$apk")"
version="$(sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p" <<< "$badging")"
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "APK version name must use MAJOR.MINOR.PATCH." >&2
  exit 1
fi

asset="build/miaosha-assistant-${version}.apk"
cp "$apk" "$asset"
if command -v sha256sum >/dev/null; then
  (cd build && sha256sum "${asset##*/}" > "${asset##*/}.sha256")
else
  (cd build && shasum -a 256 "${asset##*/}" > "${asset##*/}.sha256")
fi
gh release create "v$version" "$asset" "$asset.sha256" --target "$(git rev-parse HEAD)" \
  --title "秒杀助手 v$version" --notes-file "$notes"
