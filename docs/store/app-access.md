# Google Play App access: instructions for reviewers

Play Console, App content, App access. Google's requirement: "Provide an active demo account, login information, and all other resources needed for Google Play to review your app" (<https://support.google.com/googleplay/android-developer/answer/10788890>, requirement 3.3). Credentials and resources "must be accessible at all times, reusable, and valid regardless of user location", and instructions must be in English (<https://support.google.com/googleplay/android-developer/answer/15748846>). Up to five sets of instructions fit into the form; "Any other instructions" takes free text (<https://support.google.com/googleplay/android-developer/answer/9859455>).

## Status

NOVA is a client for the user's own Unraid server. Without a server it shows "No server configured", "Add server" and, under it, "Try the demo". Adding a server needs a host and an API key, which a reviewer does not have; the demo mode (ADR-0050) needs neither. It shows a fictional server "Tower" with fictional data, answers every action from memory and makes no network request, so there is no account, password or server to keep alive for Google.

The text below was entered in Play Console on 2027-01-02, with the closed-test release 0.1.50 (142).

If a review is rejected because Google does not accept a demo mode instead of credentials, the fallback is a permanently reachable read-only Unraid server for reviewers (no code change, permanent exposure and upkeep); it needs its own decision.

## Entered text (English)

The form field takes at most 500 characters; this text has 494.

- Name: `Demo mode (no credentials needed)`
- Instructions:

```text
No login or credentials are needed. NOVA manages the user's own Unraid server. To review it without a server: open NOVA and tap "Try the demo" below "Add server". The tabs (Overview, Array, Docker, VMs), notifications (bell) and settings (gear) then work with fictional data, offline. Start, stop, restart and update can be tried. To leave: tap the server name, the bin icon next to "Tower", then "Remove demo". The app lock is optional and off by default. Background alerts need a real server.
```

- The Console requires ticking that the instructions give access to all functions.
- Sharing the instructions with test partners is switched off.

## When the text or the demo changes

1. Check each step of the text on the build that goes to Play (labels: "Try the demo", "Add server", "Remove demo").
2. Keep the text at 500 characters or less.
3. Keep the "Data safety" answer true: the demo mode must make no network request (`DemoUnraid` has no network client; `UnraidGatewayTest` checks that every demo screen and action is answered by `DemoUnraid` and that no network client is requested).
