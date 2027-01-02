# Maintainer runbook — Google Play go-live

The steps only the maintainer can do, in execution order. Consolidates issue
#328 (§6) and #338; the source URLs live in those issues. Google extends its
developer verification worldwide from January 2027 (§2, issue #338).

Decisions marked **(your call)** are the maintainer's own; the recommendation
is stated, the legal/ethical one is not made here.

## Status (2027-01-02)

| Step | State |
| --- | --- |
| Developer account | **Done** — personal account, developer name "HellWand" |
| Trader status | **Done** — declared non-trader ("Kein Händler") |
| Identity, device and phone checks | **Done** — 2026-12-26 to 2026-12-28 |
| Developer verification | **Done** — package name registered with F-Droid's key and the release key |
| App in the Console | **Done** — "NOVA for Unraid®", free, en-US, category Tools; Google's "automatic protection" (installer check) switched off on purpose: it would add code to the Play build that is not in our source |
| Play App Signing | **Done** — the existing release key; separate upload key registered |
| Listing and declarations | **Done** — store listing, contact details and all 10 app content declarations saved; no AI label on the assets |
| Closed test | **In review** — release 0.1.50 (142), submitted 2027-01-02 |
| 14-day gate | **Open** — at least 12 testers for 14 days in a row (§5) |
| Production | **Open** — §6 |
| Website (account field) | Not set (optional, not public) |

## 0. Decisions to take first

| Decision | Recommendation | When it matters |
| --- | --- | --- |
| Trader status (EU DSA) | **Non-trader** — NOVA is free, no ads, no payments, a GPL hobby project. Legal statement, yours alone. | At sign-up; changeable later. |
| Register F-Droid's key (`a566f760…`) | **Yes** per #338, against F-Droid's public advice — only you can; unregistered means F-Droid users hit the advanced flow from 2027. **(your call)** | Decided 2026-12-28: yes. |
| Play signing key | **Give Google the existing release key** (`9f86baa1…`, ADR-0049 decision 3), separate upload key | Done 2027-01-02, before the first closed-test release. |

## 1. Developer account — done

Personal account (a private person has no D-U-N-S number for an organisation
account), one-time US$25, non-trader, identity, device and phone checks. Public
facts: legal name, country, developer email (non-trader shows no address or
phone).

## 2. Developer verification — done

Google's global rollout begins in January 2027 with seven app stores and then
expands over several months to all installation sources. The Console refuses to
create the app until the package name is registered, because NOVA is already
installed from elsewhere.

- `app/src/main/assets/adi-registration.properties` holds the identifier of the
  developer account. It is public by design and grants nothing. Keep it.
- F-Droid's key (`a566f760…`) was proven with an F-Droid APK that carries that
  file.
- The release key (`9f86baa1…`) was added as a second key; it needed only its
  fingerprint, no APK upload.

## 3. Play App Signing and upload key — done

- Play signs with the existing release key (`9f86baa1…`), transferred with PEPK.
  The command the Console shows:
  `java -jar pepk.jar --keystore=foo.keystore --alias=foo --output=output.zip --include-cert --rsa-aes-encryption --encryption-key-path=/path/to/encryption_public_key.pem`
- The key had to be changed **before** the first closed-test release: the Console
  says testers on internal and closed tracks get no more updates after a change,
  and uploaded versions cannot be used any more.
- The upload key is a separate key; its certificate is registered and pinned in
  `.github/scripts/release-verify-bundle.sh`. Keep it backed up offline; losing it
  is recoverable (Play upload-key reset), unlike the app signing key.

## 4. App setup, listing and first upload — done

The listing and declarations come from `docs/store/`, the graphics from
`fastlane/metadata/android/en-US/images/`. The first bundle was uploaded by hand:
the `signed-bundle` artifact of the release run (job `sign-bundle` in
`release.yml`). The artifact expires after 7 days; CI does not upload to Play.

## 5. Closed test (the 14-day gate) — open

- Release 0.1.50 (142), all countries, in review since 2027-01-02.
- Testers come from a Google Group that anyone can join (issue #420).
- Recruit **15–20 testers** (buffer for drop-outs), keep **≥ 12 opted in
  continuously for ≥ 14 days**.
- Sources: GitHub issue, the Unraid forum, r/unRAID. Collect feedback (the
  production application asks about it).

## 6. Production

1. Apply for production (3-section form) after the closed test.
2. First production release — cannot be staged.
3. After go-live, finish the small doc cleanups listed in
   `docs/store/PLAY-GO-LIVE.md` §"Missing — project side", item 2.

## Timing (best case, from issue #328 §1.8)

Still ahead: closed-test review: up to 7 days · closed test: ≥ 14 days ·
production application: ~7 days · first production release: up to 7 days.
