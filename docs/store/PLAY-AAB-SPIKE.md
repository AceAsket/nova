# Play AAB build + upload-key signing — spike

Status: **proposal, not yet a decision.** Follow-up to ADR-0049 decision 6
("the app-bundle CI job and its signing … needs a spike"). Checked against
`35be1ae`; signing facts read from the Android docs and Play Console help on
2026-12-26.

## Question

How does NOVA build and sign its Play App Bundle — the `store` flavor, as an
`.aab` — inside the existing "build once, promote" release pipeline
(ADR-0004), using a **separate upload key** (ADR-0049 decision 3), without
touching the GitHub `direct` APK path and without breaking F-Droid?

## Findings (established)

1. **A bundle is signed with `jarsigner`, never `apksigner`.** `apksigner`
   refuses `.aab` files ("You cannot use apksigner to sign your app bundle").
   A bundle uses the classic JAR (v1) signature; there is no v2/v3/v4 APK
   Signing Block, so no scheme games and no `zipalign` apply. Issue #328 §2.2
   recorded the same fact.
2. **The upload key signs the bundle; Play strips it and re-signs the
   generated APKs with the app signing key.** The upload key is only proof of
   identity for the upload. It must be RSA 2048-bit or higher. Play App
   Signing keeps the two keys separate by design.
3. **`bundleStoreRelease` already exists as a standard AGP task**; the
   `store` product flavor (`app/build.gradle.kts:31-34`) plus the `release`
   build type select it. The release build type falls back to the **debug**
   signing config when `app/release.keystore` is absent
   (`app/build.gradle.kts:51-62`), so CI — which has no keystore — builds a
   **debug-signed bundle** exactly as it builds debug-signed APKs today. The
   "build once, re-sign at the tag" mechanism therefore carries over.
4. **`dependenciesInfo { includeInBundle = false }`** (`app/build.gradle.kts:97-105`)
   strips the dependency-graph metadata from the bundle. This is needed for
   F-Droid (it rejects extra signing blocks) and is harmless for Play: NOVA
   has no third-party SDKs, so the data-safety form is filled manually anyway.
   Not a blocker; flag for a maintainer decision below.
5. **Signing does not touch the app signing key.** The release key
   (`9f86baa1…`, pinned in `release-verify-apk.sh`) stays where it is. The
   upload key is a **new** key; losing it is recoverable via a Play upload-key
   reset, unlike the app signing key.

## Recommended design

Mirror the APK flow end to end. Today: `ci.yml` builds the APKs debug-signed,
`release.yml`'s `sign` job re-signs the `direct` APK with the release key
(`apksigner`, v2) and verifies entries are unchanged. For Play:

### 1. `ci.yml` — build the bundle, no secrets

In `build-release`, next to `assembleRelease`:

- Run `./gradlew :app:assembleRelease :app:bundleStoreRelease` (or a separate
  step). `bundleStoreRelease` produces
  `app/build/outputs/bundle/storeRelease/app-store-release.aab`, debug-signed.
- Check the `.aab` exists (fail loudly if not), and that it is **not** signed
  with the upload-key certificate (the "no key here" invariant, mirroring the
  existing "Confirm the release APKs are not release-signed" step).
- Upload the `.aab` as a new artifact `store-bundle`, and the store mapping
  `app/build/outputs/mapping/storeRelease/mapping.txt` as a new artifact
  `store-mapping` (or fold it into the existing mapping upload). `retention-days`
  mirrors the APK artifacts.

### 2. `release.yml` — sign the bundle at the tag

A new `sign-bundle` job (or an extension of `sign`), gated the same way:
`needs: guard`, `if: push` of a `v*` tag, `environment: release`. Steps:

- Download `store-bundle` from the CI run.
- Decode the **upload keystore** into `$RUNNER_TEMP` (mode 600, deleted in an
  `always()` step), like the release keystore today.
- Re-sign a copy with `jarsigner` using the upload key (new secrets
  `UPLOAD_KEYSTORE_B64`, `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS`,
  `UPLOAD_KEY_PASSWORD`).
- Verify (script below), then upload the signed bundle as an artifact
  (`signed-bundle`). **Not** a GitHub Release asset — Play gets it later, either
  by hand or through the upload job (gap 2 in `PLAY-GO-LIVE.md`).

`jarsigner` signs in place (no `--out`), so sign a copy, as `release-sign.sh`
already does.

### 3. New scripts (mirror `release-sign.sh` / `release-verify-apk.sh`)

- **`release-sign-bundle.sh`** — sign a copy with `jarsigner`
  (`-keystore`, `-storepass env:…`, `-keypass env:…`, `-sigalg SHA256withRSA`),
  then `jarsigner -verify` the result, and run the same entry comparison as
  `release-sign.sh compare` (it already excludes `META-INF/MANIFEST.MF`,
  `*.SF`, `*.RSA`, `*.DSA`, `*.EC`, so it applies to a JAR-signed zip as-is).
  The "signature replaced, nothing else changed" invariant is the same proof.
- **`release-verify-bundle.sh`** — the fail-closed gate before anything is
  uploaded: package (`io.github.nofuturekid.nova`), `versionName == tag`,
  `versionCode`, and **exactly one signer whose SHA-256 equals the pinned
  upload-key certificate**. The upload-key cert is a **new** pinned value
  (analogous to `EXPECTED_CERT_SHA256` in `release-verify-apk.sh`, but a
  different digest — it must never equal the release key's).

### 4. Verification mechanics (needs one new tool)

- **Signer:** `jarsigner -verify -certs` for validity, and
  `keytool -printcert -jarfile <bundle>` for the SHA-256 fingerprint of the
  single signer.
- **Version/package:** the bundle's `base/manifest/AndroidManifest.xml` is
  binary AXML; read it with **`bundletool dump manifest --bundle=…`**. The
  Docker image and `android-actions/setup-android` do not ship `bundletool`,
  so a pinned `bundletool.jar` must be downloaded in the image and in the CI
  job (same version, recorded in `docs/local-build.md`). `bundletool dump
  config` also answers the 16 KB page-size question (`PAGE_ALIGNMENT_16K`).

## Open questions / to validate empirically

1. **Re-sign cleanly** — confirm a Gradle debug-signed bundle, re-signed with
   `jarsigner` + the upload key, verifies and carries exactly one signer
   (debug signature fully replaced). High confidence (JAR signing is the only
   scheme in a bundle), but it is the load-bearing assumption: one local run
   through `./scripts/local-ci.sh` or a throwaway CI run proves it.
2. **Store mapping** — `assembleRelease` and `bundleStoreRelease` may run R8
   separately, so the Play deobfuscation mapping must come from
   `mapping/storeRelease`, not the APK's. Confirm the path exists after a
   bundle build.
3. **`bundletool` pinning** — pick a version, add it to `docker/Dockerfile`
   and the CI job, document in `docs/local-build.md`.
4. **`keytool -printcert -jarfile`** output format — confirm it prints the
   signer SHA-256 for an AAB (fallback: parse `jarsigner -verify -verbose
   -certs` or read the `.RSA` entry with `keytool -printcert -file`).

## Decisions needed from the maintainer

- Confirm the **separate upload key** approach and its provisioning: key name
  and alias, where the keystore is generated and backed up (recommend
  `keytool`/Android Studio, RSA 2048+), and that its private key never equals
  the release key.
- Confirm `dependenciesInfo { includeInBundle = false }` is acceptable for
  Play (no third-party SDKs to declare).
- Timing: `.github/` and `app/` changes land under R-FREEZE; the CI/workflow
  change cannot merge to `main` while a beta waits for on-device acceptance.

## References

- ADR-0049 (decision 3 and 6), ADR-0040, ADR-0004 (build-once-promote).
- `docs/store/PLAY-GO-LIVE.md` (gap 1).
- Android docs: "Build your app from the command line" (jarsigner for AAB),
  "Sign your app" (upload vs app signing key), Play Console help "Use Play
  App Signing" (upload key RSA 2048+, PEPK transfer), all read 2026-12-26.
