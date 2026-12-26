#!/usr/bin/env bash
# Adds the signed Novrin Parent APK to the Android release assets.
# Usage: scripts/android-parent-release-asset.sh <signed-parent-apk> <signed-kids-apk> <tag> <out-dir>
# Fails unless it is signed with Novrin Kids' certificate; see scripts/android-signed-release-asset.sh.
set -euo pipefail

if [ "$#" -ne 4 ]; then
  echo "usage: $0 <signed-parent-apk> <signed-kids-apk> <tag> <out-dir>" >&2
  exit 2
fi
exec "$(dirname "$0")/android-signed-release-asset.sh" Parent "$@"
