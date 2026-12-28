#!/usr/bin/env bash
# Pins the Android build-tools (apksigner, zipalign, aapt2) of the release
# scripts (issue #253). Without it release-sign.sh and release-verify-apk.sh
# take the highest version the runner image happens to have, and an image update
# between the pull request and the tag can change it: apksigner 37 changed its
# output that way and cost the tag v0.1.42-beta1.
#
#   release-build-tools.sh >> "$GITHUB_ENV"
#       installs the version if the image lacks it and prints one line,
#       BUILD_TOOLS_DIR=<dir>, which both scripts read.
#
# release.yml and the rehearsal in ci.yml call this same script, so a new
# version is rehearsed on the pull request that sets it.
set -euo pipefail

VERSION=37.0.0

fail() { echo "::error::Build tools: $*" >&2; exit 1; }

ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$ROOT" ] || fail "ANDROID_HOME/ANDROID_SDK_ROOT is unset."
DIR="$ROOT/build-tools/$VERSION"
if [ ! -d "$DIR" ]; then
  echo "build-tools $VERSION is not on this machine; installing it." >&2
  "$ROOT/cmdline-tools/latest/bin/sdkmanager" --install "build-tools;$VERSION" <<<y >&2 \
    || fail "sdkmanager could not install build-tools $VERSION."
fi
for tool in apksigner zipalign aapt2; do
  [ -x "$DIR/$tool" ] || fail "$tool missing in $DIR."
done
echo "BUILD_TOOLS_DIR=$DIR"
