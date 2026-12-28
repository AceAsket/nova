# ADR-0053: Choose the local or the remote address automatically

- **Status**: Accepted (2026-12-28)
- **Date**: 2026-12-28
- **Tags**: security, data, network, ui

## Context

A server entry has a local and a remote address, and the user switched between them by hand (#326). Whoever leaves home sees "Local · Offline" until they tap the pill, and has to tap it again at home.

Every request with data carries the API key. A local address means something only on the user's own network: elsewhere the same IP address or name can belong to another machine. If the app chooses the address by itself, nobody is there to notice that. ADR-0051 already keeps the key on the address the user entered; here the address is right and the machine behind it may be wrong.

The network name (SSID) would need the location permission, which NOVA does not ask for, and is no proof: anybody can use the same name. The same is true for the gateway or DNS server that Android reports.

## Decision

**A third choice, Automatic: the local address when the user's server answers there, otherwise the remote one. "The user's server" is proven by its certificate, never by the address or the network.**

1. **Where it takes effect.** `SettingsStore` stores `Automatic` in place of the mode. `ServerRepository.resolved` fills in Local or Remote, so everything behind it (streams, actions, capability detection) still sees one of the two. With one address, and for the demo, nothing changes and nothing is probed.
2. **The probe** (`LocalProbe`) is one `GET <local address>/graphql` without the API key, over https only, without redirects, with a new connection each time and 2 seconds in total. It uses the same certificate check as the requests with the key: the system's, or the pinned fingerprint of ADR-0041. Any status counts as an answer; a redirect does not, because no request with the key would follow it.
3. **The probe is not what protects the key.** It decides which address is worth using. Each connection with the key makes the same certificate check itself, before anything is sent. If the network changes between probe and request, a foreign machine still gets no request.
4. **Plain http at the local address is left out.** Over http nothing distinguishes the user's server from another machine at the same address, and the key would go out in clear text to whichever it is. No condition we could check without the location permission (Wi-Fi, gateway, private address range) is proof. Automatic then always uses the remote address and the menu says why. The user can still choose Local.
5. **Plain http at the remote address is used.** It is the address the user entered for use away from home, typically inside a VPN that encrypts it. Automatic sends there what choosing Remote would send. This does mean that somebody who can block the local https address can make the app use the http one; who does not want that needs https on both, or chooses Local.
6. **No trust prompt in automatic mode.** An unknown or changed certificate at the local address is what a foreign network looks like, and "Trust" would hand over the key. Automatic uses the remote address and the menu says that the certificate is not confirmed. Choosing Local at home brings the prompt of ADR-0041.
7. **When it probes** (`AddressSelector`): when the app comes to the foreground, when Android reports another default network (or other transports under a VPN), when the active server, its local address or its pin changes, and when a poll could not connect (at most every 15 seconds). Nothing runs in the background, and no timer runs while the connection works.
8. **Against flapping.** For a new server or on another network one probe decides. On the same network the local address is left only after two failed probes 2 seconds apart, and used again 60 seconds after it was left at the earliest. A burst of network changes is probed once, one second after the last.
9. **Before the first answer** nothing is requested and the pill says "Automatic". It takes 2 seconds at most.
10. **The switch itself.** Figures stay on screen until the new address answers, because they belong to the same entry (id and one of its two addresses); a failure belongs to the address it happened on. An action is bound to the server entry and takes the address in use when it is confirmed. One that is already on its way stays on its address and is never sent again: if its answer is lost, the user sees a failure and the next poll shows what happened.
11. **Who gets it.** A new install starts with Automatic when its first real server is saved. Everybody else keeps what they have, including Local for those who never used the switch and have nothing stored.
12. **The pill** opens a menu with the three choices instead of toggling. In automatic mode an "A" replaces its dot, and screen readers say "Local, chosen automatically".

The background alert check (ADR-0048) is unchanged. It ignores the mode, tries the local and then the remote address, and uses only https with a verified certificate, which is the same rule for the local address and a stricter one for the remote.

## Consequences

- **Positive.** Leaving and coming home needs no tap. The key never depends on what kind of network the phone is in.
- **Negative / trade-offs.** Many Unraid servers use plain http at home. They get no local connection from automatic mode, only the explanation. A self-signed certificate has to be confirmed once (Test in the server form, or Local) before automatic mode uses it. After the server was down, a phone that stayed in the app can remain on the remote address until the next event from decision 7. The start away from home can take up to 2 seconds longer.
- **Trigger to revisit.** Targeting Android API 37 brings the local network permission (see ADR-0048): without it the probe finds nothing and automatic mode stays on the remote address. If Unraid's API gains a way for the server to prove its identity without the key, plain http can be reconsidered.

## Alternatives considered

- **Decide by the network name.** Needs the location permission and proves nothing.
- **Allow plain http on the network where the user confirmed it.** Android gives no lasting identity for a network without that permission, so NOVA would have to guess from the gateway or DNS address, which are the same in countless homes.
- **Ask both addresses at once and take the faster one.** Sends the key to both, or needs the same probe anyway, and would change the address with every bit of jitter.
- **A pill that cycles through three states.** The user would have to pass through a state they do not want, and there is no room to explain why the local address is left out.

## References

- Issue hellwand/nova#326 (part 1; custom request headers are part 2 and not covered here).
- ADR-0041 (local certificate trust), ADR-0048 (background check), ADR-0051 (no redirects), ADR-0017 (polling only while visible).
