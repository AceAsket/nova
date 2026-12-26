# Maintainer runbook — Google Play go-live

The steps only the maintainer can do, in execution order. Consolidates issue
#328 (§6) and #338; the source URLs live in those issues. **Two steps are
time-critical: the developer-verification window closes 2026-12-31** (Google
names no month for the 2027 rollout, issue #338). Today is 2026-12-26.

Decisions marked **(your call)** are the maintainer's own; the recommendation
is stated, the legal/ethical one is not made here.

## Status (2026-12-26)

| Step | State |
| --- | --- |
| Developer account | **Done** — personal account, developer name "HellWand", owner nofuturekid@gmail.com |
| Trader status | **Done** — declared non-trader ("Kein Händler") |
| Identity verification | **In progress** — ID documents uploaded 2026-12-26; Google reviews (a few days) |
| Device check | **Open** — sign in to the Play Console app on a non-rooted Android 10+ phone |
| Phone confirmation | **Blocked** — opens only after identity is verified |
| Developer verification (by 2026-12-31) | **Open** — create the app + Play App Signing (release key via PEPK), then register the F-Droid key |
| Website (account field) | Not set (optional, not public) |

The developer-verification deadline (2026-12-31) is independent of the listing
and does **not** wait for the identity review.

## 0. Decisions to take first

| Decision | Recommendation | When it matters |
| --- | --- | --- |
| Trader status (EU DSA) | **Non-trader** — NOVA is free, no ads, no payments, a GPL hobby project. Legal statement, yours alone. | At sign-up; changeable later. |
| Register F-Droid's key (`a566f760…`) | **Yes** per #338, against F-Droid's public advice — only you can; unregistered means F-Droid users hit the advanced flow from 2027. **(your call)** | By 2026-12-31. |
| Play signing key | **Give Google the existing release key** (`9f86baa1…`, ADR-0049 decision 3), separate upload key | Before the first open-testing/production rollout. |

## 1. Developer account (start this week)

1. Create a **dedicated developer mailbox** (not a private one) — it becomes
   public on the listing.
2. Sign up for a **personal** Play Console account (a private person has no
   D-U-N-S number for an organisation account). One-time **US$25**, credit or
   debit card (no prepaid).
3. Trader declaration: **non-trader** (decision above).
4. Identity check: be ready for a government ID under your legal name, and an
   OTP for email and phone.
5. Device check: verify a **physical, non-rooted Android 10+ phone** with the
   Play Console app. Required before anything can be published.
6. Mind the facts that become public: legal name, country, developer email
   (non-trader shows no address or phone).

## 2. Developer verification (by 2026-12-31)

Once the account exists, before the year ends:

1. **Create the app** `io.github.nofuturekid.nova` in the Console — this
   auto-registers the package name.
2. **Play App Signing with the release key**: before any open-testing or
   production rollout, transfer the release key (`9f86baa1…`) via PEPK
   ("Provide a copy of your app signing key"). This is what makes the GitHub
   build covered through Play (option (b), issue #338).
3. Register the **upload key** certificate (new key, see §3).
4. **F-Droid key**: add the fingerprint `a566f760c4632e2928b950b2c3976eec0552
   054fc87d534fd2cc2285eb050d1b` on the "Android developer verification" page,
   if you chose to register it. Ship the `adi-registration.properties` snippet
   only if the Console asks for proof (that needs an F-Droid build of a NOVA
   version carrying it — coordinate, it is an APK change).
5. Verify the GitHub key shows as registered (inferred automatic under
   option (b); confirm on the Console page).

## 3. Upload key (parallel with §2)

- Generate a **new, separate** upload key: RSA 2048+, `keytool` or Android
  Studio. Its private key must **never** equal the release key.
- Keep it offline-backed-up; losing it is recoverable (Play upload-key reset),
  unlike the app signing key.
- It is what signs the Play AAB (see `docs/store/PLAY-AAB-SPIKE.md`). Its
  certificate SHA-256 becomes the pinned value in a future
  `release-verify-bundle.sh`.

## 4. App setup, listing and first upload

1. Enter the listing and every declaration from `docs/store/` (title, short,
   full description from `play-listing/`; the data-safety, content-rating,
   app-content and app-access answers).
2. Upload the graphics from `fastlane/metadata/android/en-US/images/`
   (icon, feature graphic, six screenshots) — already Play-shaped.
3. Upload the **first AAB by hand** to the closed track (CI does not upload
   yet), send it for review.

## 5. Closed test (the 14-day gate)

- Recruit **15–20 testers** (buffer for drop-outs), keep **≥ 12 opted in
  continuously for ≥ 14 days**.
- Sources: GitHub issue, the Unraid forum, r/unRAID. Collect feedback (the
  production application asks about it).

## 6. Production

1. Apply for production (3-section form) after the closed test.
2. First production release — cannot be staged.
3. After go-live, finish the small doc cleanups listed in
   `docs/store/PLAY-GO-LIVE.md` §"Missing — project side", item 3.

## Timing (best case, from issue #328 §1.8)

Account + ID + device: days · first AAB review: up to 7 days · closed test:
≥ 14 days · production application: ~7 days · first production release: up to
7 days. **Total ~5 weeks**, clock starts once the bundle and account are ready.
The 2026-12-31 developer-verification step is independent of the listing and
must not wait for it.
