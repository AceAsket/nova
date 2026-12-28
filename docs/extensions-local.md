# Built-in Overview extensions

These four cards use the active server's existing Overview data. They work with the demo server and require no separate credentials. Reading a card does not send extra queries.

| Card | ID | What you can do |
| --- | --- | --- |
| Docker favorites | `favorites` | Star a container in Docker. Tap its row on Overview to open its details. Tap the card heading to open Docker. |
| Disk monitor | `disks` | Review the three highest reported temperatures and tap through to the array. |
| System history | `history` | Choose a 1, 5 or 15 minute window for CPU, memory, receive and transmit rates. |
| Docker Compose | `compose` | Open a project, inspect its containers and optionally send start or stop requests. |

## Favorites and projects

The favorites card matches names on the current server so a recreated container opens with its new ID. Live CPU and memory figures appear for running containers when Docker provides them.

Project groups use the same `com.docker.compose.project` label as the Docker tab. Containers without a label remain individually accessible. Bulk controls appear only for a named project with Docker control access and eligible containers.

The confirmation lists the exact targets in request order. Start includes stopped and paused containers and resumes paused ones. Stop includes running containers only. NOVA uses the existing per-container API and has no Compose file or dependency information. A batch cannot create, remove or rebuild a stack.

The app checks the selected server, access and targets before sending commands. Backgrounding the app, a failed request, lost access or a change to a pending target stops the remaining requests. Cancelling leaves any earlier changes in place. Check the refreshed container states before retrying.

## Disk readings

Warning and critical levels follow the same per-disk, global and fallback thresholds as the array screen. Counts include all disks even when only three temperatures are shown. A disk with an error status or a positive error counter counts once. Standby disks contribute no temperature. This view does not request SMART data or wake disks.

## History lifetime

While Overview is visible and the card is enabled and unhidden, NOVA samples available values every two seconds, even if the card is scrolled off screen. The chart spans the available part of the selected window. CPU and memory share a percentage scale. Both network directions use a common scale based on the visible peak. Unknown values and long gaps break the lines.

Samples live in memory for up to 15 minutes. Leaving Overview, hiding the card or switching servers discards its session. Backgrounding pauses sampling. NOVA writes no history file.

## Demo check

1. Star `plex` in Docker and open it from Favorites.
2. Check that Disk monitor shows one standby disk and the hottest value of 41 °C.
3. Scroll away from System history for a few seconds. Return and change the time window.
4. Open `media` in Docker Compose. Review and cancel Stop for the three running containers. Start the remaining `jellyfin` container and verify its state in the demo.
