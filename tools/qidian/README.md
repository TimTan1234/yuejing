# Qidian ranking snapshot

The bundled `android/app/src/main/assets/qidian/catalog.json` contains public ranking metadata from [QiDianRankTracker](https://siweimidu.github.io/QiDianRankTracker/). Each board has its own source date; `updatedAt` is the upstream index timestamp, not the refresh time. Empty author or metric fields reflect missing upstream values. The snapshot contains no chapter text.

Run `python3 tools/qidian/refresh_catalog.py` to refresh the bundled snapshot, or `python3 tools/qidian/refresh_catalog.py --output /path/to/catalog.json` to produce a server-hosted copy. Schedule the latter daily with your server scheduler, for example:

```cron
0 3 * * * /usr/bin/python3 /path/to/android-book/tools/qidian/refresh_catalog.py --source-base https://your-feed.example/ --max-age-days 2 --output /var/www/catalog.json
```

Cron uses the server time zone. Replace the source placeholder with a compatible feed publishing fresh data. `--max-age-days 2` checks each board’s date against the Beijing calendar and leaves the last published file in place when any board is stale.

The output directory must be writable by the scheduled user and served over HTTPS for clients. The script fetches and validates all six boards before atomically replacing the destination. Network errors, invalid data, and regressing board dates leave the previous snapshot in place and return a nonzero exit status. The feed can itself be stale; clients should display the board date.

To configure the Android app to refresh from your hosted snapshot, build with `cd android && ./gradlew assembleDebug -PcatalogUrl=https://your-host.example/catalog.json`. The app attempts a refresh when the bookstore is opened with a cache at least 24 hours old. Without this property, it uses its bundled snapshot.

On 2026-12-11, the original QiDianRankTracker index still returned 2026-10-13 for all six boards. The original feed can still be used to reproduce the bundled snapshot. Live daily publishing needs a newer compatible feed or an upstream integration validated against all six boards.

The proposed server-side Crawl4AI pilot starts with the public Qidian monthly ticket ranking and publishes a separate verification file during the trial. See the [crawl pilot plan](../../docs/05-qidian-discovery.md#自建榜单采集试点待验证) for the current access checks and rollout criteria.

## Automatic bookshelf covers

The Android app checks missing covers as the bookshelf loads and when books are added. It uses the online source's supplied cover or recognized Jinjiang or Qidian work link first. For imported books, it searches Jinjiang's public mobile catalogue and the available Qidian index by exact title and author. A missing author requires a single matching work across the available results. The generated text cover remains visible while a lookup runs or when no match is available.

For wider coverage, expose your own Qidian metadata index through the HTTPS cover lookup endpoint. The app sends `GET` with `title` and, when known, `author`. Return `{"books":[{"id":"1047811247","title":"时间停止只是考古学技能的一部分","author":"迷路的太阳帆"}]}` for a match. Return `{"books":[]}` for a missing or ambiguous title. Supply the entire set of exact candidates if implementing your own matcher so the client can detect duplicates by ID and reject ambiguous results. The app downloads the cover from Yuewen using the matched ID.

```sh
python3 tools/qidian/cover_lookup.py /var/www/catalog.json /var/lib/yuejing/qidian-books.json
```

The second file is optional and uses the same `{"books":[...]}` format. Populate it with Qidian metadata available to your deployment. The service binds to `127.0.0.1:8087` by default and picks up file updates without restarting. Route `/qidian/cover-lookup` through your HTTPS reverse proxy and build Android with `-PcoverLookupUrl=https://your-host.example/qidian/cover-lookup`. Configure the proxy to omit query strings from access logs if you want to avoid retaining requested titles and authors. The endpoint is disabled in builds that omit the property.
