# NOVA v0.1.50-beta1 tablet test

30 December 2026 · [official release](https://github.com/hellwand/nova/releases/tag/v0.1.50-beta1) · version code 140 · Lenovo TB321FU · Android 16 · Russian · 2560 × 1600 at 400 dpi · default font scale

I tested the release APK on a physical tablet with Demo and a read-only GraphQL fixture over ADB reverse. The UPS, syslog and connection tests used synthetic responses. No live Unraid server or physical UPS was involved. The release predates the [home screen widget](https://github.com/hellwand/nova/pull/415).

## One wording issue when a redirect changes only the path

1. Save [the local endpoint](checks/24-cert-prompt.png) as `https://127.0.0.1:18489`. Confirm the fixture certificate.
2. Return HTTP 302 for POST `/graphql` with `Location: https://127.0.0.1:18489/unused`. Cold-start NOVA.
3. The [status turns red](checks/38-redirect-all.png) and the target receives zero requests, as intended. The message asks the user to enter `https://127.0.0.1:18489` in server settings. This is already the saved address.
4. Restore normal responses and cold-start again. [The same profile works](checks/40-qa-restored.png) without edits.

When scheme, host and effective port match, it would help to suggest checking the server or proxy redirect rule for `/graphql`. The destination path and query can stay hidden.

## Other results

- The Overview showed [three columns in landscape](checks/02-demo.png) and [two in portrait](checks/03-portrait.png). I moved CPU above Array and hid Memory on Tower. [QA150](checks/28-qa-default.png) kept the defaults. [Tower](checks/41-tower-restored.png) kept its changes and favorite after switching back. Attention items stayed at the top.
- I previewed and installed the [sample JSON card](checks/08-json-preview.png) and [enabled all eight cards](checks/11-all-eight.png). The sample displayed array usage, running containers and CPU. [Favorites](checks/21-favorites.png), [Compose details](checks/20-compose-media.png), [disk temperatures and history intervals](checks/19-disks-compose.png), and [server checks](checks/14-servers-checked.png) worked in Demo.
- [Demo UPS](checks/12-dashboard.png) showed both online and lost communication. The [fixture](checks/29-qa-ups.png) returned `ONBATT LOWBATT`. Both states were visible alongside 81% charge, 105% load and 15m 05s runtime.
- [An empty list](checks/34-qa-empty.png) and [the exact legacy error](checks/33-qa-legacy.png) `Failed to get UPS data: No UPS data returned from apcaccess` both showed no UPS. An [API error containing timeout](checks/35-qa-timeout.png) stayed an error. [FORBIDDEN](checks/36-qa-denied.png) with the legacy message correctly identified `CONFIG:READ_ANY`.
- Syslog showed newest first. Filtering for warnings and errors, then searching for uppercase `APCUPSD`, reduced the sample from 8 to 2 to [1 line](checks/18-search.png) in Demo and from 3 to 2 to [1 line](checks/32-qa-filter.png) on the fixture.
- With local certificate trust off, Test identified the switch. [Cancel](checks/26-cancel.png) offered Review certificate. The [reopened prompt](checks/27-review.png) showed the same SHA-256 fingerprint as the first prompt and the test certificate.
- The top bar showed the actual endpoint when I selected [Remote](checks/43-remote.png). With the local port unavailable, [Auto selected the second port](checks/44-auto-remote.png). Request counters agreed. After restoring the first port and restarting, [Auto preferred Local](checks/45-auto-local.png). Both endpoints ran on loopback. This did not exercise a Wi-Fi to cellular handoff.
- Android recorded no crashes or ANRs during this session. I did not execute container actions, test external JSON imports or measure long-running background behavior.
