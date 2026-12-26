#!/usr/bin/env bash
# Adds a signed Novrin Parent or Novrin Study APK to the Android release assets.
# Usage: scripts/android-signed-release-asset.sh Parent|Study <signed-apk> <signed-kids-apk> <tag> <out-dir>
# (scripts/android-parent-release-asset.sh is this with Parent.)
# Run after scripts/android-release-assets.sh, which writes <out-dir>/SHA256SUMS-android.txt.
# Verifies both APKs with apksigner and fails unless each has exactly one signing certificate and it is the same
# one. Parent: the website's /.well-known/assetlinks.json names that certificate, so a Parent APK signed with any
# other key would show a browser address bar instead of running full screen. Study: Novrin Kids installs it and
# trusts it only when it carries Novrin Kids' own certificate (docs/ADR/0001-novrin-study-separate-app.md).
# Writes <out-dir>/Novrin<App>-Android-<tag>.apk and appends its line to <out-dir>/SHA256SUMS-android.txt.
# APKSIGNER overrides the apksigner path; default: newest $ANDROID_HOME/build-tools/*/apksigner.
set -euo pipefail

if [ "$#" -ne 5 ]; then
  echo "usage: $0 Parent|Study <signed-apk> <signed-kids-apk> <tag> <out-dir>" >&2
  exit 2
fi
app=$1
other_apk=$2
kids_apk=$3
tag=$4
out=$5
case "$app" in
  Parent) key_hint="Both must use the release key whose SHA-256 is in apps/parent/public/.well-known/assetlinks.json." ;;
  Study) key_hint="Both must use the release key: Novrin Kids trusts Novrin Study only with its own certificate." ;;
  *) echo "error: app '$app' must be Parent or Study" >&2; exit 2 ;;
esac

if ! [[ $tag =~ ^v[0-9A-Za-z._+-]+$ ]]; then
  echo "error: tag '$tag' must start with v and use only letters, digits and . _ + -" >&2
  exit 2
fi
if [ ! -f "$out/SHA256SUMS-android.txt" ]; then
  echo "error: $out/SHA256SUMS-android.txt not found; run scripts/android-release-assets.sh first" >&2
  exit 1
fi

apksigner=${APKSIGNER:-}
if [ -z "$apksigner" ]; then
  apksigner=$(find "${ANDROID_HOME:?ANDROID_HOME is not set}/build-tools" -name apksigner -type f | sort -V | tail -n 1)
fi
if [ -z "$apksigner" ]; then
  echo "error: apksigner not found; set APKSIGNER" >&2
  exit 1
fi

# Prints the APK's signing certificate SHA-256 (lowercase hex) on stdout and apksigner's report on stderr.
# Fails if the APK is missing (Gradle names an unsigned build *-release-unsigned.apk), unsigned, or has other than
# exactly one signer.
signer_sha256() {
  local apk=$1 certs hex
  if [ ! -f "$apk" ]; then
    echo "error: $apk not found (an unsigned release build is named *-release-unsigned.apk)" >&2
    return 1
  fi
  if ! certs=$("$apksigner" verify --print-certs "$apk"); then
    echo "error: apksigner could not verify $apk; it is unsigned or its signature is invalid" >&2
    return 1
  fi
  printf '%s\n' "$certs" >&2
  hex=$(printf '%s\n' "$certs" | sed -n 's/^.*[Ss]igner.* certificate SHA-256 digest: *\([0-9A-Fa-f]\{64\}\)$/\1/p' \
    | tr 'A-F' 'a-f' | sort -u)
  if [ -z "$hex" ] || [ "$(printf '%s\n' "$hex" | wc -l)" -ne 1 ]; then
    echo "error: expected exactly one signing certificate SHA-256 digest for $apk, got: ${hex:-none}" >&2
    return 1
  fi
  printf '%s\n' "$hex"
}

other_sha=$(signer_sha256 "$other_apk")
kids_sha=$(signer_sha256 "$kids_apk")
printf 'Novrin %-6s certificate SHA-256: %s\n' "$app" "$other_sha"
echo "Novrin Kids   certificate SHA-256: $kids_sha"
if [ "$other_sha" != "$kids_sha" ]; then
  echo "error: Novrin $app and Novrin Kids are signed with different certificates ($other_sha vs $kids_sha)." \
    "$key_hint" >&2
  exit 1
fi

apk_name="Novrin$app-Android-$tag.apk"
cp "$other_apk" "$out/$apk_name"
(cd "$out" && sha256sum "$apk_name" >> SHA256SUMS-android.txt)
cat "$out/SHA256SUMS-android.txt"
