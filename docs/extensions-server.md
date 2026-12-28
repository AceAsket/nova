# Read-only server extensions

These are compiled-in NOVA cards. Enabling one adds no background work. They do not install anything on Unraid. Test all three with the **Tower** demo profile without sending a network request.

| Card | When NOVA reads | Required access |
| --- | --- | --- |
| UPS monitor (`ups`) | While the enabled card is composed on the active Overview, then once a minute and on refresh | `CONFIG:READ_ANY` |
| System log (`logs`) | When you open its dialog and when you refresh it | `LOGS:READ_ANY` |
| Server monitor (`servers`) | When you press **Check now** in the dialog | The saved API key of each profile, with read access to notifications and the array |

## UPS monitor

The card shows the device name, operating status, charge, load and estimated battery runtime. NOVA converts the reported seconds to minutes and seconds. A missing UPS, an unsupported query and a denied request are distinct results. The [Unraid UPS resolver](https://github.com/unraid/api/blob/266e90436f5c3010d78022cccff5999f7f205d51/api/src/unraid-api/graph/resolvers/ups/ups.resolver.ts) can supply fallback numbers when the device omits readings. Treat these numbers as estimates. The card does not control shutdown or change UPS settings.

## System log

NOVA requests the newest 200 lines of `syslog` and shows them newest first. The file name and requested line count are fixed in the [GraphQL operation](../app/src/main/graphql/io/github/nofuturekid/nova/extensions.graphql). Search is case-insensitive and local to this snapshot. The warning and error filter looks for common English log keywords. The server returns text without structured severity. Lines longer than 2,048 characters are shortened with an ellipsis.

System logs can contain sensitive data. NOVA does not persist the log or search terms. Closing the dialog, stopping the host or switching profiles clears the transient view. A dialog that remains open when returning to the app loads a fresh snapshot. The Overview card itself never shows log text.

The operations follow the upstream [GraphQL schema](https://github.com/unraid/api/blob/266e90436f5c3010d78022cccff5999f7f205d51/api/generated-schema.graphql), [log resolver](https://github.com/unraid/api/blob/266e90436f5c3010d78022cccff5999f7f205d51/api/src/unraid-api/graph/resolvers/logs/logs.resolver.ts) and [log service](https://github.com/unraid/api/blob/266e90436f5c3010d78022cccff5999f7f205d51/api/src/unraid-api/graph/resolvers/logs/logs.service.ts). UPS and log requests use the active profile and NOVA's existing endpoint and certificate policy.

## Server monitor

**Check now** makes one pass over the saved non-demo profiles. The same read-only probe as background alerts uses each profile's own API key and certificate pin. It skips HTTP-only servers. It does not enable alerts, send notifications, change the active server or save results.

Each row reports whether the server returned data, the array state and the combined unread warning and alert count. Missing data stays unknown even if the other query succeeded. Closing the dialog, leaving the foreground or changing profiles cancels the pass. On the demo profile the dialog shows only fictional servers.
