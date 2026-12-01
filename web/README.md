# Sonicwave Web

The PC app itself, running in a browser as WebAssembly: its code (`core/src/desktopMain`, `shared/src`,
`shared/dj`) compiled for the browser too, so the web version looks and works exactly like it: the Android phone
layout in a narrow window, the PC's sidebar layout in a wide one. The browser-only parts are in `core/src/wasmJsMain`:

- `kotlin/jvm/`: stand-ins, under the same names, for the Java the PC code uses: `System`, `Thread`, `String.format`
  and friends for each package (`packages/`), `java.util` (dates, locales, executors as tasks on the page's one
  thread), `java.io` (files kept in IndexedDB), `java.net`/`security`/`nio`/`text`/`time`, `org.json` (on the
  browser's `JSON.parse`, fields converted on demand), OkHttp (requests through `XMLHttpRequest`; `Call.await()`
  doesn't make the page wait), Swing's main thread, and "none available" versions of sound lines, MIDI, folder
  pickers and tag reading. A browser can't sleep: `Thread.sleep` ends that "thread" instead of freezing the page.
- `resources/sonicwave-audio.js` and `kotlin/web/WebEngine.kt`: the player, on Web Audio. Two players with gapless
  changes; the PC's EQ (bands, Q, 105 Hz and 7.5 kHz shelves, headphone correction, the shared clipping guard),
  balance, width and mono, a limiter, volume leveling, the duck and the DJ's voice; Automix and crossfade blends
  scheduled on the audio clock with the shared `AutomixCore` curves. The DJ Deck: the browser pulls the shared
  engine's mix block by block and decodes songs with Web Audio.
- `kotlin/web/Main.kt`: starts the PC app (`startDesktop`, `DesktopWindowContent`) and tells it, through `WebHost`,
  that it's in a browser (and which Jellyfin it's served from).
- `resources/index.html`: reads the saved files out of IndexedDB before the app starts, and shows the loading screen
  until the app has drawn the library (its wave runs on the browser's compositor, so it keeps moving while the app
  reads a big library in). A first visit then shows the app's own loading page, and the songs as they arrive.

On the PC nothing here is used: `WebHost` stays off, and `desktopMain/kotlin/com/andy/jellywave/jvmonly/` holds the
PC-only versions of the few things the browser does differently.

The iPhone app (`iosApp/`) shows this same build, bundled inside it, in a full-screen web view.

## Build and run

```bash
gradle :core:wasmJsBrowserDistribution
```

The site is then in `core/build/dist/wasmJs/productionExecutable/`: plain files that any web server can serve. The
server only needs to send `.wasm` files as `application/wasm`. To try it locally:

```bash
python3 -m http.server 8099 -d core/build/dist/wasmJs/productionExecutable
```

(`.claude/launch.json` has the same as `sonicwave-web`.) It's about 19 MB, or about 6 MB with gzip/brotli. The
browser keeps it after the first visit.

## Jellyfin

Jellyfin answers browsers from any address (`Access-Control-Allow-Origin: *`), so Sonicwave Web can be hosted
anywhere and signed in to with the server address, a password or a Quick Connect code.

### Inside Jellyfin (Music opens Sonicwave)

`web/jellyfin/` serves Sonicwave Web from Jellyfin itself, at `<your Jellyfin>/web/sonicwave/`. Jellyfin's Music
library then opens it, and movies, shows and everything else stay Jellyfin's:

- `start.sh` runs at each container start, in place of Jellyfin's own start. It copies Jellyfin's web folder (the
  container's is read-only and made fresh from the image each time), adds one script tag (`hook.js`), links
  Sonicwave in at `sonicwave/`, and starts Jellyfin on that copy. If any of it fails, Jellyfin starts as it is.
- `hook.js` sends Jellyfin's Music page (`#/music?topParentId=…`) to Sonicwave: Music links and tiles, and the
  page switches Jellyfin makes with `history.pushState` (which no browser event reports). It also does this in Jellyfin's
  phone apps, which show the server's own web page.
- Opened there for the first time, Sonicwave signs in as whoever is signed in to Jellyfin's web page in that browser.
  It asks for a Quick Connect code and approves it with that page's sign-in (the `Authorization` header: newer servers
  turn `X-Emby-Token` off), so it gets its own sign-in instead of
  sharing the page's. Its settings are kept under `sonicwave.` so they never meet Jellyfin's in the same storage.
- `deploy.sh` copies the build and these files to `~/jellyfin/sonicwave`, which is mounted in the container. After a
  new build, run it again: browsers pick the new version up on the next load.

The Quadlet container file (`~/.config/containers/systemd/jellyfin.container`) has three extra lines for it:

```
Volume=%h/jellyfin/sonicwave:/sonicwave:ro,Z
Entrypoint=/bin/sh
Exec=/sonicwave/start.sh
```

Taking those out and restarting Jellyfin (`systemctl --user daemon-reload && systemctl --user restart jellyfin`) puts
Jellyfin back as it was.

## Browsers

It needs WebAssembly garbage collection: Chrome or Edge 119+, Firefox 120+, Safari 18.2+.

## Not in the web version

Not possible in a browser, or not worth it there: offline downloads (only the browser cache), local music folders,
exclusive or bit-perfect output, MIDI DJ controllers (Web MIDI could come later), room tuning with the microphone.
The DJ's voice needs the PC's voice service reachable from the browser.

## Known limits

- The app is drawn on a canvas (Compose for the web). Text can't be selected and the browser's find doesn't search
  it.
- Phone browsers' on-screen keyboards haven't been tried yet. Compose for the web 1.7 handles key presses, and
  newer versions handle on-screen keyboards better.
- It needs WebAssembly with garbage collection: older browsers, TVs from before about 2025 and the older Jellyfin
  Media Player keep Jellyfin's own Music (`hook.js` checks). LG and Samsung's Jellyfin apps are Jellyfin's web page,
  so newer ones get Sonicwave: the remote's arrows move between buttons (the picked one shows), OK presses it, Back
  goes back. Android TV's and Roku's Jellyfin apps are their own apps, not the web page, so they keep their Music.
- A device where Sonicwave doesn't start within a minute gets Jellyfin's own Music for three days (`index.html` notes
  it, `hook.js` reads it; a start that works clears it).
- Heavy work (sorting genres, making mixes) runs on the page's one thread, so the page can pause for about a second
  after a sync. The browser console shows how long each step takes ("Sonicwave: … took … ms").
