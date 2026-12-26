#!/usr/bin/env bash
# Release bundle signing at the tag (ADR-0049 decision 3, ADR-0004 amendment).
# Runs in the `sign-bundle` job of release.yml, the only job that has the
# upload key (environment `release`, limited to v* tags). CI built the store
# bundle once, without any secret, signed by the debug fallback of
# app/build.gradle.kts; this script replaces that signature with the
# upload-key signature and proves that nothing else changed.
#
# An app bundle is a plain zip signed with JAR (v1) signing only — there is no
# APK Signing Block, so `apksigner` refuses it and `jarsigner` is the tool
# (Android docs "Build your app from the command line"). Unlike apksigner,
# jarsigner signs in place, so the script signs a COPY.
#
#   release-sign-bundle.sh sign <in.aab> <out.aab>
#       strips the debug JAR signature from a copy, signs it with jarsigner,
#       then checks: jarsigner verifies the result, exactly one signer, and
#       the entry list with CRC-32 equals the input's, signature files
#       excluded. Env (all required): KEYSTORE (path), KEYSTORE_PASSWORD,
#       KEY_ALIAS, KEY_PASSWORD. The passwords reach jarsigner through
#       `-storepass:env` / `-keypass:env`, never through the command line,
#       and are never printed.
#   release-sign-bundle.sh compare <a.aab> <b.aab>
#       the entry comparison alone (the same logic as release-sign.sh).
#
# The pinned certificate and the single-signer rule are checked again by
# release-verify-bundle.sh, which runs right after this script.
set -euo pipefail

fail() {
	echo "::error::Bundle sign: $*" >&2
	exit 1
}

# One line per zip entry: "<name> crc=<crc32> size=<length> method=<method>",
# sorted, without the JAR signature files. Same extraction as release-sign.sh
# (a bundle is a zip); fails on an unreadable or empty zip.
entry_list() { # $1 = aab
	local listing
	listing=$(unzip -v "$1") || fail "cannot list the entries of $1."
	printf '%s\n' "$listing" | awk '
    $1 ~ /^[0-9]+$/ && length($7) == 8 && $7 ~ /^[0-9a-f]+$/ {
      name = $0
      for (i = 1; i <= 7; i++) sub(/^ *[^ ]+/, "", name)
      sub(/^ +/, "", name)
      if (name ~ /^META-INF\/(MANIFEST\.MF|[^\/]+\.(SF|RSA|DSA|EC))$/) next
      print name " crc=" $7 " size=" $1 " method=" $2
    }' | sort
}

compare_entries() { # $1 = ci-built bundle, $2 = signed bundle
	local a b na nb
	a=$(entry_list "$1")
	b=$(entry_list "$2")
	na=$(printf '%s\n' "$a" | grep -c .) || true
	nb=$(printf '%s\n' "$b" | grep -c .) || true
	[ "$na" -gt 0 ] || fail "no entries found in $1."
	if [ "$a" != "$b" ]; then
		echo "Entries that differ (< $1, > $2):" >&2
		diff <(printf '%s\n' "$a") <(printf '%s\n' "$b") | head -50 >&2 || true
		fail "the signed bundle does not contain exactly the entries of the bundle CI built ($na vs $nb entries)."
	fi
	echo "ok: $nb entries, names, sizes, methods and CRC-32 identical to the CI build (JAR signature files excluded)"
}

sign() { # $1 = in.aab, $2 = out.aab
	local in="$1" out="$2"
	: "${KEYSTORE:?KEYSTORE is required}" "${KEYSTORE_PASSWORD:?KEYSTORE_PASSWORD is required}" \
		"${KEY_ALIAS:?KEY_ALIAS is required}" "${KEY_PASSWORD:?KEY_PASSWORD is required}"
	[ -f "$in" ] || fail "input bundle not found: $in"
	[ -s "$KEYSTORE" ] || fail "keystore file missing or empty."
	[ "$in" != "$out" ] && [ ! -e "$out" ] || fail "the output must be a new file, not the input and not an existing file: $out"

	# What the CI build was signed with (informational: the debug fallback).
	jarsigner -verify -certs "$in" 2>&1 | sed 's/^/  input  /' | head -5 || true

	# Sign a copy: jarsigner signs in place. Strip the debug JAR signature
	# first so the upload key is the only signer (jarsigner would otherwise
	# add a second signature beside the debug one). `zip -d` reports
	# "nothing to do" when a pattern matches no entry, which is fine — an
	# unsigned bundle has nothing to strip. The result is re-verified below.
	cp "$in" "$out"
	zip -d "$out" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.DSA' 'META-INF/*.EC' 'META-INF/MANIFEST.MF' >/dev/null 2>&1 || true

	jarsigner \
		-keystore "$KEYSTORE" \
		-storepass:env KEYSTORE_PASSWORD \
		-keypass:env KEY_PASSWORD \
		-sigalg SHA256withRSA \
		"$out" "$KEY_ALIAS" || fail "jarsigner failed (wrong keystore, alias or password?)."

	# The result verifies, and exactly one signer is present.
	out_v=$(jarsigner -verify -certs "$out" 2>&1) || {
		printf '%s\n' "$out_v" | grep -v -i password >&2 || true
		fail "jarsigner verify rejected the signed bundle."
	}
	echo "ok: jarsigner verifies the signed bundle"

	# No leftover debug signature: one JAR signer means exactly one .SF file
	# (jarsigner also writes a .RSA/.DSA/.EC block and MANIFEST.MF, so those
	# are not counted here). A leftover debug signature would be a second .SF.
	sf=$(unzip -Z1 "$out" | grep -cE '^META-INF/[^/]+\.SF$' || true)
	[ "$sf" = 1 ] || fail "expected exactly one signer (.SF file) in the signed bundle, found ${sf:-0} (a leftover debug signature?)."

	compare_entries "$in" "$out"
}

case "${1:-}" in
sign)
	[ "$#" = 3 ] || fail "usage: release-sign-bundle.sh sign <in.aab> <out.aab>"
	sign "$2" "$3"
	;;
compare)
	[ "$#" = 3 ] || fail "usage: release-sign-bundle.sh compare <a.aab> <b.aab>"
	compare_entries "$2" "$3"
	;;
*) fail "usage: release-sign-bundle.sh sign <in.aab> <out.aab> | compare <a.aab> <b.aab>" ;;
esac
