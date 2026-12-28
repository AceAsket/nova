# Disks, system history and Docker Compose

These three cards use the active server's existing Overview data. They work with the demo server and require no separate credentials. Reading a card does not send extra queries.

| Card | ID | What you can do |
| --- | --- | --- |
| Disk monitor | `disks` | Review the three highest reported temperatures and tap through to the array. |
| System history | `history` | Choose a 1, 5 or 15 minute window for CPU, memory, receive and transmit rates. |
| Docker Compose | `compose` | Open a project, inspect its containers and optionally send start or stop requests. |

## Docker Compose projects

Project groups use the same `com.docker.compose.project` label as the Docker tab. Containers without a label remain individually accessible. Bulk controls appear only for a named project with Docker control access and eligible containers.

The confirmation lists the exact targets in request order. Start includes stopped and paused containers and resumes paused ones. Stop includes running containers only. NOVA uses the existing per-container API and has no Compose file or dependency information. A batch cannot create, remove or rebuild a stack.

The app checks the selected server, access and targets before sending commands. Backgrounding the app, a failed request, lost access or a change to a pending target stops the remaining requests. Cancelling leaves earlier changes in place.

If a batch is interrupted, NOVA reports the project, the operation and how many commands it attempted. An in-flight command may have reached the server even when NOVA did not receive a reply. Refresh the container states before trying again. No requests resume automatically.

The notice appears when Overview is active on the original profile, even if its Compose card is off screen. It survives activity recreation and is dismissed with **Close**. The notice stays in memory only. If Android terminates the process it is lost.

## Disk readings

Warning and critical levels follow the same per-disk, global and fallback thresholds as the array screen. Counts include all disks even when only three temperatures are shown. A disk with an error status or a positive error counter counts once. Standby disks contribute no temperature. This view does not request SMART data or wake disks.

## History lifetime

While Overview is visible and the card is enabled and unhidden, NOVA samples available values every two seconds, even if the card is scrolled off screen. The chart spans the available part of the selected window. CPU and memory share a percentage scale. Both network directions use a common scale based on the visible peak. Unknown values and long gaps break the lines.

Samples live in memory for up to 15 minutes. Leaving Overview, hiding the card or switching servers discards its session. Backgrounding pauses sampling. NOVA writes no history file.

## Demo check

1. Check that Disk monitor shows one standby disk and the hottest value of 41 °C.
2. Scroll away from System history for a few seconds. Return and change the time window.
3. Open `media` in Docker Compose. Review and cancel Stop for the three running containers. Start the remaining `jellyfin` container and verify its state in the demo.
