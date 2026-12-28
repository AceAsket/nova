#!/usr/bin/env bash
# Release bundle verification (ADR-0049 decision 3, ADR-0014 amendment): the
# bundle itself is the source of truth, not the text of app/build.gradle.kts.
# Runs in release.yml after the CI artifact was downloaded and BEFORE anything
# is uploaded. Fails unless the bundle reports the expected package,
# versionName == tag, the versionCode the release guard derived from source,
# and is signed by the pinned upload key.
#
# Env:
#   BUNDLE                 path to the .aab to verify (required)
#   TAG                    tag name, e.g. v0.1.49 (required)
#   EXPECTED_VERSION_CODE  versionCode the source at the tagged commit declares
#                          (required); release-guard.sh has checked it is > the
#                          previous tag's
#   EXPECTED_PACKAGE       optional, default io.github.nofuturekid.nova
#   BUNDLETOOL             path to the bundletool jar (required; a bundle's
#                          manifest is binary AXML, read with `dump manifest`)
#   EXPECTED_CERT_SHA256_OVERRIDE
#                          optional, rehearsal only: replaces the pinned signer
#                          digest below (ci.yml signs with a throwaway key);
#                          refused outside ci.yml
set -euo pipefail

fail() { echo "::error::Bundle verify: $*" >&2; exit 1; }

# SHA-256 of the upload signing certificate (public information). The upload
# key is separate from the release key (ADR-0049 decision 3); it signs the
# bundle, Play re-signs the delivered APKs with the release key. Generated
# 2026-12-26, stored as nova/upload-keystore in creds (alias nova-upload).
# If the upload key is ever rotated, update this value in the same PR.
EXPECTED_CERT_SHA256="0fdeb5f5c4cf74828b1f33795d3fd75ed49ed16a197afe2ae74d782d2fdec596"

# Rehearsal only (ci.yml): the PR run signs the bundle with a throwaway key and
# sets EXPECTED_CERT_SHA256_OVERRIDE to that key's certificate digest, so every
# other check runs against the real script. release.yml never sets it, and it is
# refused in any other workflow.
if [ -n "${EXPECTED_CERT_SHA256_OVERRIDE:-}" ]; then
  # Fail closed: only a run of ci.yml may replace the pinned digest. GitHub sets
  # GITHUB_WORKFLOW_REF itself (<owner>/<repo>/<workflow file>@<ref>), so a run of
  # release.yml, or any caller without it, stops here instead of being weakened.
  [[ "${GITHUB_WORKFLOW_REF:-}" =~ ^[^/@]+/[^/@]+/\.github/workflows/ci\.yml@ ]] \
    || fail "EXPECTED_CERT_SHA256_OVERRIDE is accepted only in a run of ci.yml, not in '${GITHUB_WORKFLOW_REF:-no workflow}'."
  EXPECTED_CERT_SHA256=$(printf '%s' "$EXPECTED_CERT_SHA256_OVERRIDE" | tr 'A-F' 'a-f')
  [[ "$EXPECTED_CERT_SHA256" =~ ^[0-9a-f]{64}$ ]] || fail "EXPECTED_CERT_SHA256_OVERRIDE is not a 64-digit hexadecimal SHA-256."
  echo "::warning::REHEARSAL ONLY: EXPECTED_CERT_SHA256_OVERRIDE is set; the signer is compared with $EXPECTED_CERT_SHA256, NOT with the pinned upload key. A release run must never see this."
fi

: "${BUNDLE:?BUNDLE is required}" "${TAG:?TAG is required}" "${EXPECTED_VERSION_CODE:?EXPECTED_VERSION_CODE is required}" \
  "${BUNDLETOOL:?BUNDLETOOL is required (path to the bundletool jar)}"
EXPECTED_PACKAGE="${EXPECTED_PACKAGE:-io.github.nofuturekid.nova}"
[ -f "$BUNDLE" ] || fail "bundle not found: $BUNDLE"
[ -f "$BUNDLETOOL" ] || fail "bundletool not found: $BUNDLETOOL"

# --- package, versionName, versionCode as the bundle declares them ----------
# The bundle's base/manifest/AndroidManifest.xml is binary AXML; bundletool
# decodes it. The opening <manifest> tag carries package and android:versionCode
# / android:versionName.
MANIFEST=$(java -jar "$BUNDLETOOL" dump manifest --bundle="$BUNDLE" 2>/dev/null) \
  || fail "bundletool dump manifest failed for $BUNDLE."
attr() { printf '%s\n' "$MANIFEST" | sed -nE "s/.*(android:)?$1=\"([^\"]+)\".*/\2/p" | head -1; }
PKG=$(attr package); VNAME=$(attr versionName); VCODE=$(attr versionCode)
[ -n "$PKG" ] && [ -n "$VNAME" ] && [ -n "$VCODE" ] \
  || fail "could not read package/versionName/versionCode from the bundle manifest (package=$PKG versionName=$VNAME versionCode=$VCODE)."

[ "$PKG" = "$EXPECTED_PACKAGE" ] || fail "bundle package is $PKG, expected $EXPECTED_PACKAGE."
[ "v$VNAME" = "$TAG" ] \
  || fail "bundle reports versionName \"$VNAME\" but the tag is $TAG. The artifact CI built is not this release."
[ "$VCODE" = "$EXPECTED_VERSION_CODE" ] \
  || fail "bundle versionCode is $VCODE but the source at the tagged commit declares $EXPECTED_VERSION_CODE; source and artifact disagree."
echo "ok: bundle package $PKG, versionName $VNAME == tag, versionCode $VCODE == source"

# --- signature: valid, single signer, pinned certificate --------------------
# A bundle is JAR-signed (v1); jarsigner verifies it, keytool prints the signer
# certificate. The single-signer rule is enforced here by deduplicating the
# digest lines (a second signer would add a second, different digest).
jarsigner -verify -certs "$BUNDLE" >/dev/null 2>&1 \
  || fail "jarsigner verify failed (bundle unsigned or signature invalid)."
CERTS=$(keytool -printcert -jarfile "$BUNDLE" 2>/dev/null) \
  || fail "keytool -printcert -jarfile failed for $BUNDLE."
DIGESTS=$(printf '%s\n' "$CERTS" | sed -nE 's/.*SHA256: *([0-9A-Fa-f:]+).*/\1/p' \
  | tr -d ':' | tr 'A-F' 'a-f' | sort -u) || true
[ -n "$DIGESTS" ] || fail "no SHA256 fingerprint in keytool output for $BUNDLE."
[ "$(printf '%s\n' "$DIGESTS" | grep -c .)" = 1 ] || fail "signer certificates differ: ${DIGESTS//$'\n'/, }."
[ "$DIGESTS" = "$EXPECTED_CERT_SHA256" ] \
  || fail "signer certificate SHA-256 is $DIGESTS, expected the pinned upload key $EXPECTED_CERT_SHA256."
echo "ok: bundle signature valid, signer certificate matches the pinned upload key"
