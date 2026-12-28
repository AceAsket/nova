# ADR-0054: Register optional Overview cards by stable ID

- **Status**: Proposed
- **Date**: 2026-12-28
- **Tags**: ui, data, extensions

## Context

Users want to arrange Overview independently for each server. Optional cards need to survive localization, upgrades and server switches without adding work to a default installation.

## Decision

Keep the existing Overview IDs and give optional cards the `ext.` prefix. Register reviewed Kotlin implementations of `NovaExtension` in a Hilt set. The host resolves the active profile's enabled IDs, saved order and hidden state before composing cards. JSON import is available even when that set is empty, so `hasCatalog` is always true and both Overview and Settings offer the catalog.

New cards start disabled. The editor keeps at least one card visible and ignores unknown IDs. Disabling a card retains its saved position. Deleting a profile clears its preferences. Hiding or disabling a card removes its observer. Implementations must scope in-memory state to the server, stop work in the background, provide an offline demo and check the target and permissions again before commands.

Compiled cards share the application's privileges. Treat them as application code during review. A data-only renderer handles [imported JSON definitions](../json-cards.md) separately. Never load executable code from a definition or expose the server key to it. Unraid's installed plugins remain a separate server feature.

## Consequences

- Users can opt into additional work per server. New built-in cards do not require changes in the grid or layout editor.
- Card IDs become persistent data. Renaming one requires migration. New native modules require an APK update.
- Revisit this boundary if a card needs background scheduling or credentials outside the selected Unraid profile. Those require separate privacy and lifecycle decisions.

## Alternatives considered

A fixed enum works for the default tiles but ties every optional card to the central layout and settings code. Downloaded executable plugins would cross the application's credential boundary and require isolation and a trust model.

## References

- [Demo mode](0050-demo-mode.md)
- [Server capabilities](0047-server-capabilities.md)
- [Discussion in #399](https://github.com/hellwand/nova/pull/399)
