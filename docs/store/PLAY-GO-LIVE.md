# Play Store go-live: gap assessment

Status of the Google Play launch, checked against the repository at
`35be1ae` (versionName `0.1.49-beta1`, versionCode `135`).

This is a consolidation of the decision ADR-0049, the plan in issue #328
and the material in `docs/store/`. It is a *gap assessment*, not a new plan:
everything listed as "done" already exists in the repo; everything under
"missing" is what still stands between today and a live Play listing.

## Goal

Publish NOVA on Google Play in parallel to F-Droid:

- the **`store` flavor** (no updater, no `REQUEST_INSTALL_PACKAGES`) as an
  **Android App Bundle** (`:app:bundleStoreRelease`);
- same `applicationId` (`io.github.nofuturekid.nova`) and same `versionCode`
  as the GitHub and F-Droid channels;
- signed so that **GitHub and Play installs update each other in place**
  (same app signing key), per ADR-0049 decision 3.

## What is already done

| Area | Item | Evidence |
| --- | --- | --- |
| Flavor | `store` flavor, `HAS_UPDATER = false`, no install permission | `app/build.gradle.kts:31-40`, `AndroidManifest.xml` |
| Play requirements | `targetSdk = 36`, `minSdk = 26` | `app/build.gradle.kts:15-18` |
| Decision record | ADR-0049 (Play as third channel), ADR-0050 (demo mode) | `docs/adr/0049-…`, `docs/adr/0050-…` |
| Reviewer access | Demo mode: `DemoUnraid`, `UnraidGateway` | `app/src/main/kotlin/…/data/demo/DemoUnraid.kt`, `…/data/repository/UnraidGateway.kt` |
| Listing texts | Title, short and full description | `docs/store/play-listing/*.txt` |
| Declarations | Data safety, content rating, app content, app access | `docs/store/{data-safety,content-rating,app-content,app-access}.md` |
| Trademark | Title `NOVA for Unraid®`, Lime attribution short + long form | `docs/store/play-listing/title.txt`, `full_description.txt` |
| Graphics | Icon 512×512 RGBA, feature graphic 1024×500 RGB, screenshots 1080×1920 RGB | `fastlane/metadata/android/en-US/images/` |
| CI coverage | `store` flavor is compiled and minified in CI (`assembleRelease` builds both flavors), but **not bundled, signed or uploaded** | `.github/workflows/ci.yml` (`build-release`) |

## Missing — project side (code / CI / docs)

These are the gaps that live in the repository and can be worked on here.

### 1. AAB build + upload-key signing (the main gap)

Nothing builds a bundle today. `ci.yml` runs `assembleRelease` (APKs only);
`release.yml` signs and publishes only the `direct` APK. Per ADR-0049
decision 3 and issue #328 §2.2 the Play build must be a bundle signed with a
**separate upload key**, distinct from the release key that signs the GitHub
APK.

Work items:

- A job (in the `release` environment, limited to `v*` tags) that builds
  `:app:bundleStoreRelease` and signs it with a **new upload key**, kept as a
  workflow artifact (not a release asset). The upload key is new and lives in
  `release` as its own secrets.
- `apksigner` cannot sign a bundle — signing goes through `jarsigner` or the
  Gradle signing config (`issue #328 §2.2`). This must fit the tag-time
  signing design of #295 and needs a spike first (ADR-0049 decision 6).
- A bundle-verify script analogous to `.github/scripts/release-verify-apk.sh`:
  package, `versionName == tag`, `versionCode`, and exactly the upload-key
  signer, before anything is uploaded.
- New secrets in the `release` environment: upload keystore + passwords
  (names TBD, e.g. `UPLOAD_KEYSTORE_B64`, `UPLOAD_KEYSTORE_PASSWORD`,
  `UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD`).
- `dependenciesInfo { includeInBundle = false }` (`app/build.gradle.kts`)
  strips the dependency-graph metadata that Play Console otherwise reads
  (SDK detection / data-safety prefill). NOVA has no third-party SDKs, so the
  manual data-safety answer stands; still, confirm this is acceptable for the
  bundle before the first upload. Not a publish blocker.

### 2. Play upload job (later, optional first)

After the first manual upload, a job that drafts the AAB to the closed or
production track via the Play Developer API. Needs a Cloud project, the API
enabled, and a service account with minimal rights (JSON key as a secret in
`release`). Issue #328 §4. Not started; blocked on the first manual upload.

### 3. Small text / doc cleanups (blocking go-live, trivial)

- Add the one sentence naming the demo mode to
  `docs/store/play-listing/full_description.txt` (explicitly left for later in
  `docs/store/app-access.md`).
- `docs/privacy/POLICY.md:63` — change "and, in the future, the Google Play
  Store" to present tense once the listing is live.
- `.github/SECURITY.md:6-7` — still names the removed "in-app updater
  (ADR-0008)"; ADR-0046 removed it.
- `site/index.html` — add the Play channel next to F-Droid/GitHub; note it in
  `HANDOFF.md`.

## Missing — maintainer only

Steps that cannot be done from the repository; listed for completeness and
ordering (from issue #328 §6).

1. Dedicated developer mailbox + personal Play Console account ($25, ID,
   device check on a non-rooted Android 10+ phone).
2. Trader declaration (recommended: **non-trader**).
3. Create the app `io.github.nofuturekid.nova`; enter the listing and all
   declarations from `docs/store/`.
4. Play App Signing: export the existing release key (cert SHA-256
   `9f86baa1…`, pinned in `release-verify-apk.sh`) via PEPK **before any
   open-testing or production rollout**; register the new upload-key cert.
5. Upload the first AAB by hand to the closed track, send for review.
6. Closed test: ≥ 12 testers opted in continuously for ≥ 14 days.
7. Apply for production (3-section form).
8. First production release (cannot be staged).
9. Developer verification for the package, before the app is created (issue #338,
   order in MAINTAINER-RUNBOOK.md §2).

## Verification points / risks to settle before go-live

- **Demo mode vs. reviewer credentials.** If Google rejects the demo mode as
  a substitute for credentials, the fallback is a permanently reachable
  read-only reviewer server (ADR-0049 trigger a).
- **TrustManager pattern.** `Tls.kt` catches `CertificateException` from the
  platform manager before enforcing pinning; it is not trust-all, but the
  pattern resembles what Play's scanner flags. Watch the pre-launch report
  after the first upload (`docs/store/data-safety.md`).
- **16 KB page size.** The APK already passes; verify the bundle with
  `bundletool dump config` for `PAGE_ALIGNMENT_16K` once it builds.
- **Play Protect.** Whether the `store` flavor is rated differently than the
  GitHub APK is unknown until the first upload.

## Suggested order

1. (project) AAB build + upload-key signing spike, then the CI job — the
   long-lead item.
2. (project) the small text/doc cleanups — independent, can be parallel.
3. (maintainer) account, trader, app creation, signing export — can run in
   parallel with 1.
4. (maintainer) first manual AAB upload to the closed track.
5. (maintainer) closed test (the 14-day gate starts here).
6. (project) Play upload job, after the first manual upload.
7. (maintainer) production application and first production release.

## References

- ADR-0049, ADR-0050 (`docs/adr/`)
- Issue hellwand/nova#328 (the plan), #338 (developer verification)
- `docs/store/README.md` (what lives where, rendering the graphics)
