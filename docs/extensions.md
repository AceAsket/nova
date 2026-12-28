# NOVA extensions

[Руководство на русском](extensions-ru.md)

Extensions add cards to the Overview of one saved server. Open **Settings → Extensions** or the **Extensions** button at the bottom of Overview. Start with **Try example**. Review the fields, install the card and turn on its switch. Switches, definitions and layout stay local to the selected profile.

The catalog and the Overview editor serve different purposes. A switch enables a module. **Customize overview** moves or hides its card. Hiding stops that card's work, including sampling. Switching it off retains its settings. Switching it back on makes it visible again. Delete an imported card to remove its definition and position. The existing Plugins screen still lists software installed on Unraid.

## Included with the APK

| Catalog | Overview | Metrics and a JSON card |
| --- | --- | --- |
| ![Extension switches on a Lenovo tablet](screenshots/extensions/catalog.png) | ![Two-column Overview](screenshots/extensions/overview.png) | ![History, UPS and JSON card](screenshots/extensions/metrics.png) |

| Extensions | Guide |
| --- | --- |
| Docker favorites, Disk monitor, System history, Docker Compose | [Local cards and confirmed container operations](extensions-local.md) |
| UPS monitor, System log, Server monitor | [API permissions and data availability](extensions-server.md) |
| Download manager, Media center | [Connecting qBittorrent, SABnzbd, Sonarr, Radarr, Jellyfin and Plex](extensions-services.md) |

Use the demo profile to try all nine without contacting live services. A Compose batch sends individual commands in order after confirmation. It can stop partway through and cannot undo completed commands. Download and media cards display snapshots and offer links to the services. They do not change queues or libraries.

## Share a card or a repository

1. Copy the [example shipped in the APK](../app/src/main/assets/extensions/quick-check.json). Give the card its own ID, title and rows. Save it as UTF-8 JSON.
2. Share a file or host it at a direct HTTPS URL. For a repository, combine complete cards into a JSON array with distinct IDs, as in [repository.json](../examples/extensions/repository.json). A single file contains the entire catalog. No linked code or additional downloads are involved.
3. In **Extensions**, choose **From file** or **From URL**. For a Git repository, supply the direct raw JSON link. In demo mode use the sample or a file. Choose a card from the list, review the ID, version, source and fields, then confirm. Enable it separately.
4. To update a definition, increase `revision` and import it again. The same ID replaces the previous definition after confirmation and the switch turns off. An ID is local to the profile and does not authenticate a publisher. Check the source before replacing a card. NOVA does not poll repositories for updates.

### Schema 1

```json
{
  "schema": 1,
  "id": "array-load",
  "revision": 1,
  "title": { "en": "Storage", "de": "Speicher", "ru": "Хранилище" },
  "source": "nova",
  "rows": [
    {
      "label": { "en": "Array used", "de": "Belegt", "ru": "Занято" },
      "metric": "array.percent",
      "display": "bar",
      "max": 100,
      "unit": "%",
      "decimals": 1
    }
  ]
}
```

- A file can contain up to 16 cards and 32 KiB in total. Each profile can hold 16 imported cards. Unknown fields invalidate the import.
- `id` matches `[a-z][a-z0-9_-]{1,39}`. `revision` defaults to 1 and must be positive. Include English in each label and title. Optional keys are lowercase two or three letter language codes. NOVA selects the current language, then English. Each translation allows up to 72 characters.
- Provide 1–6 rows. `display` is `value` (default), `bar` or `chart`. The latter two use a zero baseline and a positive `max` (default 100). A chart keeps up to 60 changes or manual readings while its card stays on screen. `decimals` accepts 0–2, default 0. `unit` is an optional suffix of up to 12 characters. A dash means the reading is unavailable.
- The default source, `nova`, selects numbers already available to the active Overview. Cards cannot add Unraid queries, issue commands, run scripts, read credentials or choose a destination. Leave passwords and tokens out of all definitions.

| Available metrics | Values |
| --- | --- |
| CPU and memory | `cpu.percent`, `memory.usedGb`, `memory.totalGb` |
| Array and disks | `array.usedTb`, `array.totalTb`, `array.percent`, `disks.spinning`, `disks.errors` |
| Network, bytes per second | `network.rx`, `network.tx` |
| Docker, VMs and notifications | `docker.running`, `docker.updates`, `docker.favorites`, `vms.running`, `notifications.unread` |

### External readings

Set `source` to `https` and use paths like `room.temperature` or `sensors.0.value` in `metric`. Paths have up to six segments, using letters, digits, underscores and hyphens. The example room sensor reads a response like `{"room":{"temperature":21.5,"humidity":45}}`. Only finite numeric values are displayed.

The user enters the data address on the card and taps **Get data** for each request. URLs stay in memory while the card is open. Use trusted public or local services with a certificate trusted by Android. Choose a direct, read-only endpoint. The JSON client accepts HTTPS without embedded credentials, URL parameters, fragments or redirects. It sends no service credentials, Unraid metrics or cookies. A data response is limited to 128 KiB after decompression. No network imports or external readings are available in demo mode.

## Add a built-in module

Native modules are Kotlin code compiled and reviewed with the app. Use these for custom screens, authenticated services and actions. They share the app's permissions. NOVA has no dynamic code loader.

1. Implement [NovaExtension](../app/src/main/kotlin/io/github/nofuturekid/nova/extensions/NovaExtension.kt) with a stable unique ID and title and description resource IDs. Add matching resources under `values`, `values-de` and `values-ru` in an `extensions*.xml` file.
2. Bind the implementation to the Hilt set with `@Binds @IntoSet`. See [LocalExtensionsModule](../app/src/main/kotlin/io/github/nofuturekid/nova/extensions/local/LocalExtensionsModule.kt) and [FavoritesExtension](../app/src/main/kotlin/io/github/nofuturekid/nova/extensions/local/FavoritesExtension.kt). The registry and editor discover it automatically.
3. Render the card from `ExtensionData`. Handle missing readings and use `ExtensionActions` for standard navigation. Use `Observe` only for work that needs to survive scrolling while Overview remains active. Cancel work on backgrounding and profile changes. Keep credentials out of Compose saved state and logs.
4. Provide offline demo data, scope state to the server ID and check the active profile before every request. Verify access again before an action and confirm changes with the user. Add tests for empty and denied states, profile changes, translations and malformed data.

Run the extension suites and translation check with `./gradlew :app:testDirectDebugUnitTest --tests '*.extensions.*' --tests '*.TranslationCatalogTest'`. Run the full suite and `:app:lintDirectDebug` before shipping.
