# Sonicwave analyzer

Measures every song in a Jellyfin music library on the computer that has the files, so phones don't have to
stream songs to measure them. It uses the same math as the app (`shared/src`), so DJ beat-matching lines up
the same way whether a song was measured on the phone or here.

For each song it records tempo (BPM), the exact beat length and where the beats fall, and energy. The app
uses these for mood mixes, song radio, DJ set order and beat-matched transitions. With `--waves` it also draws
each song's waveform, so streamed songs get the waveform seek bar too.

## Build

```
gradle :analyzer:analyzerJar
```

This makes `analyzer/build/libs/jellywave-analyzer.jar`. Running it needs Java 17 or newer, plus `ffmpeg`
and `ffprobe`.

## Run

```
java -jar jellywave-analyzer.jar --songs songs.tsv --cache cache.tsv --out analysis.json [--waves waves.tsv] [--threads N]
```

- `songs.tsv`: one song per line, tab-separated: Jellyfin item id, length in ms (0 if unknown), a version
  that changes when the file changes (such as its modified date), and the file's path on this computer.
- `cache.tsv`: results from earlier runs. Songs whose version hasn't changed aren't measured again.
- `analysis.json`: `{"version":1,"algorithm":2,"generated":…,"songs":{"<id>":[bpm,energy,beatMs,firstBeatMs]}}`
- `waves.tsv` (optional): waveforms from earlier runs. With it, a `waves-<hash>.bin` file is written next to
  `analysis.json` (140 bytes per song), the JSON gets `"waves":"waves-<hash>.bin","bars":140`, and each song's
  entry gets its record number as a 5th value. The app reads its 140 bytes with a `Range` request to
  `<server>/jellywave/waves-<hash>.bin` when the song plays. The name changes with the contents, so serve the
  new file before the `analysis.json` that names it, and keep the previous one for phones that haven't synced.

Measuring takes about a quarter of a second per song per thread (two 40-second windows, decoded with ffmpeg).
Waveforms decode the whole song, so a first run over a large library is limited by how fast the disk reads.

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
location ~ "^/jellywave/(waves-[0-9a-f]{16}\.bin)$" {
    auth_request /_jellywave_auth;
    alias /var/www/jellywave/$1;
    default_type application/octet-stream;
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

## Artist popularity (optional)

The app's first-run picker ("pick your favorite genres, then your top artists") only offers artists people
have heard of. `popularity.py` (Python 3, standard library only) looks up how many fans each artist in the
Jellyfin library has on Deezer and adds them to `analysis.json`:

```
python3 popularity.py --db jellyfin.db --cache popularity.tsv --into analysis.json
```

It adds `"artists":{"<name>":fans,…}` (0 = Deezer doesn't know the artist). Only artist names are sent to
Deezer's public API. Results are cached and refreshed every 45 days, so after the first run (a few minutes for
a large library) it only looks up new artists. Run it after the analyzer and before publishing. Without it,
the app falls back to how many albums and songs of each artist the library has.
