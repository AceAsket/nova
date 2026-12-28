# JSON cards for Overview

On **Overview**, open **Extensions → Try example**. Review the fields, install the example and enable **Quick check**. Use **Customize overview** to move or hide the card. The sample uses existing metrics and works offline in the demo profile.

## Share a card or a repository

1. Copy the [example shipped in the APK](../app/src/main/assets/extensions/quick-check.json). Give the card its own ID, title and rows. Save it as UTF-8 JSON.
2. Share a file or host it at a direct HTTPS URL. For a repository, combine complete cards into a JSON array with distinct IDs, as in [repository.json](../examples/extensions/repository.json). A single file contains the entire catalog. No linked code or additional downloads are involved.
3. In **Extensions**, choose **From file** or **From URL**. For a Git repository, supply the direct raw JSON link. In demo mode use the sample or a file. Choose a card from the list, review the ID, version, source and fields, then confirm. Enable it separately.
4. To update a definition, increase `revision` and import it again. The same ID replaces the previous definition after confirmation and the switch turns off. An ID is local to the profile and does not authenticate a publisher. Check the source before replacing a card. NOVA does not poll repositories for updates.

## Schema 1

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

## External readings

Set `source` to `https` and use paths like `room.temperature` or `sensors.0.value` in `metric`. Paths have up to six segments, using letters, digits, underscores and hyphens. The example room sensor reads a response like `{"room":{"temperature":21.5,"humidity":45}}`. Only finite numeric values are displayed.

1. Enter a direct, read-only HTTPS data URL on the card. Choose a host with a certificate trusted by Android. Leave passwords, tokens and other secrets out of the entire address, including the path.
2. Tap **Save address**. NOVA stores the address in local app preferences for this server, card ID and revision. It remains available after scrolling, rotating the screen or restarting NOVA. Saving or restoring the address sends no request.
3. Tap **Get data** for each reading. The card shows the local date and time NOVA received the response. The sensor may have sampled the data earlier. The URL is independent of the file used to import the card. The import link, readings and receipt time stay in memory only.
4. To change the destination, edit and save it again. To remove it, clear the field and tap **Forget address**. Updating or deleting the card or removing the server also clears the stored address.

The client accepts HTTPS addresses of up to 2,048 characters without embedded credentials, URL parameters or fragments. It sends no API keys, Unraid metrics or cookies and follows no redirects. A data response is limited to 128 KiB after decompression. Network imports and external readings are unavailable in demo mode.
