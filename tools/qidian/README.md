# Qidian ranking snapshot

The bundled `android/app/src/main/assets/qidian/catalog.json` contains public ranking metadata from [QiDianRankTracker](https://siweimidu.github.io/QiDianRankTracker/). Each board has its own source date; `updatedAt` is the upstream index timestamp, not the refresh time. Empty author or metric fields reflect missing upstream values. The snapshot contains no chapter text.

Run `python3 tools/qidian/refresh_catalog.py` to refresh the bundled snapshot, or `python3 tools/qidian/refresh_catalog.py --output /path/to/catalog.json` to produce a server-hosted copy. Schedule the latter daily with your server scheduler, for example:

```cron
0 3 * * * /usr/bin/python3 /path/to/android-book/tools/qidian/refresh_catalog.py --output /var/www/catalog.json
```

The output directory must be writable by the scheduled user and served over HTTPS for clients. The script fetches and validates all six boards before atomically replacing the destination. Network errors, invalid data, and regressing board dates leave the previous snapshot in place and return a nonzero exit status. The feed can itself be stale; clients should display the board date.

To configure the Android app to refresh from your hosted snapshot, build with `cd android && ./gradlew assembleDebug -PcatalogUrl=https://your-host.example/catalog.json`. Without this property, the app uses its bundled snapshot.
