# Play Store go-live: gap assessment

Status of the Google Play launch on 2027-01-02, checked against the repository at
`434f26b` (versionName `0.1.50`, versionCode `142`). The closed-test release is
in review; Play is not live yet.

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
| Flavor | `store` flavor, `HAS_UPDATER = false`, no install permission | `app/build.gradle.kts`, `AndroidManifest.xml` |
| Play requirements | `targetSdk = 36`, `minSdk = 26` | `app/build.gradle.kts` (`defaultConfig`) |
| Decision record | ADR-0049 (Play as third channel), ADR-0050 (demo mode) | `docs/adr/0049-…`, `docs/adr/0050-…` |
| Reviewer access | Demo mode: `DemoUnraid`, `UnraidGateway` | `app/src/main/kotlin/…/data/demo/DemoUnraid.kt`, `…/data/repository/UnraidGateway.kt` |
| Listing texts | Title, short and full description | `docs/store/play-listing/*.txt` |
| Declarations | Data safety, content rating, app content, app access | `docs/store/{data-safety,content-rating,app-content,app-access}.md` |
| Trademark | Title `NOVA for Unraid®`, Lime attribution short + long form | `docs/store/play-listing/title.txt`, `full_description.txt` |
| Graphics | Icon 512×512 RGBA, feature graphic 1024×500 RGB, screenshots 1080×1920 RGB | `fastlane/metadata/android/en-US/images/` |
| Bundle build | CI builds `:app:bundleStoreRelease` (debug-signed, no secret) and rehearses the signing and verify scripts with a throwaway key | `.github/workflows/ci.yml` (`build-release`) |
| Bundle signing | At a `v*` tag the `sign-bundle` job re-signs it with the separate upload key, verifies it and keeps it as the `signed-bundle` artifact (7 days) | `.github/workflows/release.yml`, `.github/scripts/release-sign-bundle.sh`, `release-verify-bundle.sh` |
| Bundle metadata | `dependenciesInfo { includeInBundle = false }` | `app/build.gradle.kts` |
| Play Console | Package name registered, app created, Play App Signing with the release key, upload key registered, listing and declarations saved, closed-test release 0.1.50 (142) submitted | `MAINTAINER-RUNBOOK.md`, status table |

## Missing — project side (code / CI / docs)

These are the gaps that live in the repository and can be worked on here.

### 1. Play upload job (later)

A job that drafts the AAB to the closed or production track via the Play Developer API. Needs a Cloud project, the API
enabled, and a service account with minimal rights (JSON key as a secret in
`release`). Issue #328 §4. Not started; the first manual upload is done.

### 2. Small text / doc cleanups (due at go-live, trivial)

- `docs/privacy/POLICY.md`, "Per-flavor differences" — change "and, in the
  future, the Google Play Store" to present tense once the listing is live.
- `.github/SECURITY.md`, "Supported versions" — still names the
  removed "in-app updater (ADR-0008)"; ADR-0046 removed it.
- `site/index.html` — add the Play channel next to F-Droid/GitHub; note it in
  `HANDOFF.md`.

## Missing — maintainer only

1. Closed-test review (submitted 2027-01-02).
2. Closed test: ≥ 12 testers opted in continuously for ≥ 14 days (issue #420).
3. Apply for production (3-section form).
4. First production release (cannot be staged).

## Verification points / risks to settle before go-live

- **Demo mode vs. reviewer credentials.** The review is running. If Google
  rejects the demo mode as a substitute for credentials, the fallback is a
  permanently reachable read-only reviewer server (ADR-0049 trigger a).
- **TrustManager pattern.** `Tls.kt` catches `CertificateException` from the
  platform manager before enforcing pinning; it is not trust-all, but the
  pattern resembles what Play's scanner flags. Watch the pre-launch report
  (`docs/store/data-safety.md`).
- **16 KB page size.** The APK already passes and the Console accepted the
  bundle; `bundletool dump config` was not used to check `PAGE_ALIGNMENT_16K`.
- **Play Protect.** Whether the `store` flavor is rated differently than the
  GitHub APK is not known yet.

## Suggested order

1. (maintainer) closed test: the 14-day gate.
2. (maintainer) production application and first production release.
3. (project) the text/doc cleanups at go-live.
4. (project) Play upload job, optional.

## References

- ADR-0049, ADR-0050 (`docs/adr/`)
- Issue hellwand/nova#328 (the plan), #338 (developer verification)
- `docs/store/README.md` (what lives where, rendering the graphics)
