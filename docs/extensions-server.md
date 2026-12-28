# UPS and system log

Use **Settings → Extensions** on the active server to enable these read-only Overview cards. Try them in the **Tower** demo without a network connection. Neither card runs in the background.

| Card | When NOVA reads | Required access |
| --- | --- | --- |
| UPS monitor (`ups`) | On opening the card in Overview, then once a minute and on refresh | `CONFIG:READ_ANY` |
| System log (`logs`) | When you open its dialog and when you refresh it | `LOGS:READ_ANY` |

## UPS monitor

The demo shows a connected device and one that has lost communication. Only the connected device should have readings and a progress bar.

The card shows the device name, operating status, charge, load and estimated battery runtime. NOVA converts the reported seconds to minutes and seconds. A missing UPS, an unsupported query and a denied request are distinct results.

The [Unraid UPS resolver](https://github.com/unraid/api/blob/266e90436f5c3010d78022cccff5999f7f205d51/api/src/unraid-api/graph/resolvers/ups/ups.resolver.ts) fills missing measurements with 100% charge, 25% load and 60 minutes of runtime. NOVA hides all three readings when the UPS reports lost communication, an offline status or an unknown status. If the entire set matches the defaults even while online, NOVA shows a warning instead of presenting the numbers as live data. The API cannot distinguish an individual fallback from an identical real reading.

## System log

NOVA requests the newest 200 lines of `syslog` and shows them newest first. The file name and requested line count are fixed in the [GraphQL operation](../app/src/main/graphql/io/github/nofuturekid/nova/extensions.graphql). Search is case-insensitive and local to this snapshot. The warning and error filter looks for common English log keywords. The server returns text without structured severity. Lines longer than 2,048 characters are shortened with an ellipsis.

System logs can contain sensitive data. NOVA does not persist the log or search terms. Closing the dialog, stopping the host or switching profiles clears the transient view. A dialog that remains open when returning to the app loads a fresh snapshot. The Overview card itself never shows log text.
