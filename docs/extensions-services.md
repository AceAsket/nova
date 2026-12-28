# Download manager and Media center

Both extensions are built into NOVA. They display read-only snapshots and can open a service in your browser. The demo profile uses fictional local snapshots, with all connections and browser links disabled.

## Connect a service

1. Enable **Download manager** (`downloads`) or **Media center** (`media`) under **Extensions** for the selected Unraid profile.
2. Tap the card on **Overview**, select a service and choose **Connect**.
3. Enter its direct HTTPS base address. Include any reverse-proxy prefix, for example `https://home.example/sonarr/`. Omit API paths, user information, query parameters and fragments. Use a certificate trusted by Android. NOVA does not follow redirects or apply Unraid certificate exceptions to these services.
4. Enter credentials for that service. Prefer a dedicated account or a restricted token when available. Choose **Test and save**. NOVA keeps the previous connection if the test fails.

| Service | Credentials | Snapshot |
| --- | --- | --- |
| [qBittorrent](https://github.com/qbittorrent/qBittorrent/wiki/WebUI-API-%28qBittorrent-5.0%29) | Web UI username and password, or leave the username blank for an [API key on v5.2 or newer](https://github.com/qbittorrent/qBittorrent/wiki/API-Key-Authentication-%28%E2%89%A5v5.2.0%29) | Downloading torrents by speed, with progress and transfer rate |
| [SABnzbd](https://sabnzbd.org/wiki/advanced/api) | API key with queue access | Queue entries with status and progress |
| [Sonarr](https://github.com/Sonarr/Sonarr/blob/develop/src/Sonarr.Api.V3/openapi.json) and [Radarr](https://github.com/Radarr/Radarr/blob/develop/src/Radarr.Api.V3/openapi.json) | Separate API key for each service | First page of each v3 download queue |
| [Jellyfin](https://github.com/jellyfin/jellyfin/blob/master/Jellyfin.Api/Controllers/ItemsController.cs) | Jellyfin API key | Newest movies and episodes by creation date |
| [Plex Media Server](https://developer.plex.tv/pms/) | Plex token with library access | Library items sorted by date added |

## Refresh and manage access

Each card reads its connected services once when it appears on Overview. Scrolling away and back may trigger another read. Use **Refresh** to reload just the selected service. NOVA shows up to eight items per service and accepts responses up to 1 MiB. Progress requires valid size or percentage data. NOVA translates common queue statuses and keeps names and unfamiliar codes as supplied.

Leaving the foreground cancels outstanding requests and clears the credential form. There is no background polling. **Open Web UI** passes the base URL or the library web path to the browser. The browser handles its own login.

**Settings** lets you replace a connection or choose **Disconnect** and confirm deletion. NOVA encrypts each complete connection independently through its API key store. Changes to an address require fresh credentials. Disabling the card retains settings. Deleting the Unraid profile or resetting key storage clears them.

The service client has no Unraid authentication, logging interceptor or shared cookie jar. API keys travel in request headers or, for SABnzbd, a form body. For qBittorrent password login, NOVA accepts both the older `200 Ok.` response and an empty `204` response on 5.2+. Both require a usable session cookie. NOVA uses it for the single queue request and then discards it. No snapshot is saved to disk.
