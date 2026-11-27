# Jellywave analyzer

Measures every song in a Jellyfin music library on the computer that has the files, so phones don't have to
stream songs to measure them. It uses the same math as the app (`shared/src`), so DJ beat-matching lines up
the same way whether a song was measured on the phone or here.

For each song it records tempo (BPM), the exact beat length and where the beats fall, and energy. The app
uses these for mood mixes, song radio, DJ set order and beat-matched transitions.

## Build

```
gradle :analyzer:analyzerJar
```

This makes `analyzer/build/libs/jellywave-analyzer.jar`. Running it needs Java 17 or newer, plus `ffmpeg`
and `ffprobe`.

## Run

```
java -jar jellywave-analyzer.jar --songs songs.tsv --cache cache.tsv --out analysis.json [--threads N]
```

- `songs.tsv`: one song per line, tab-separated: Jellyfin item id, length in ms (0 if unknown), a version
  that changes when the file changes (such as its modified date), and the file's path on this computer.
- `cache.tsv`: results from earlier runs. Songs whose version hasn't changed aren't measured again.
- `analysis.json`: `{"version":1,"algorithm":2,"generated":…,"songs":{"<id>":[bpm,energy,beatMs,firstBeatMs]}}`

Measuring takes about a quarter of a second per song per thread (two 40-second windows, decoded with ffmpeg).

## Serving it to the app

When signed in, the app downloads `<server>/jellywave/analysis.json` on each sync, sending its usual
`Authorization` header, and quietly ignores a 404. Serve the file at that path next to Jellyfin (for example
from the reverse proxy in front of it). To keep it private to your users, have the proxy check the request's
sign-in with Jellyfin first. With nginx:

```nginx
location = /jellywave/analysis.json {
    auth_request /_jellywave_auth;
    alias /var/www/jellywave/analysis.json;
    default_type application/json;
    gzip on;
    gzip_types application/json;
}
location = /_jellywave_auth {
    internal;
    proxy_pass http://127.0.0.1:8096/Users/Me;
    proxy_pass_request_body off;
    proxy_set_header Content-Length "";
    proxy_set_header Authorization $http_authorization;
}
```

The song list can come straight from Jellyfin's database, for example:

```
sqlite3 -readonly -separator $'\t' jellyfin.db \
  "SELECT lower(replace(Id,'-','')), COALESCE(RunTimeTicks,0)/10000, COALESCE(DateModified,''), Path
   FROM BaseItems WHERE Type='MediaBrowser.Controller.Entities.Audio.Audio'"
```

Change the paths if Jellyfin sees the files under a different folder than this computer does (in a container,
for example).
