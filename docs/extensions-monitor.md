# Server monitor

Enable **Server monitor** (`servers`) in **Settings → Extensions** and open the card on Overview. Each real profile needs an API key with read access to notifications and the array.

**Check now** makes one pass over the saved non-demo profiles. The same read-only probe as background alerts uses each profile's own API key and certificate pin. It skips HTTP-only servers. It does not enable alerts, send notifications, change the active server or save results.

Each row reports whether the server returned data, the array state and the combined unread warning and alert count. Missing data stays unknown even if the other query succeeded. Closing the dialog, leaving the foreground or changing profiles cancels the pass. On the demo profile the dialog shows only fictional servers.
