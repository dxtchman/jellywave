# Sonicwave Web

The same app as on the iPhone (`core/src/commonMain`), running in a browser as WebAssembly. The browser-only parts
are in `core/src/wasmJsMain`:

- `WebPlatform.kt`: settings in localStorage, the app's files (library cache, queue, history) in IndexedDB, the
  screen kept on with the Screen Wake Lock, pictures and files saved as downloads.
- `WebEngine.kt`: the player. Two `<audio>` elements, the next song loading while one plays, and the browser's media
  session for media keys, the lock screen and Android's notification.
- `resources/index.html`: reads the saved files out of IndexedDB before the app starts.

## Build and run

```bash
gradle :core:wasmJsBrowserDistribution
```

The site is then in `core/build/dist/wasmJs/productionExecutable/`: plain files that any web server can serve. The
server only needs to send `.wasm` files as `application/wasm`. To try it locally:

```bash
python3 -m http.server 8099 -d core/build/dist/wasmJs/productionExecutable
```

(`.claude/launch.json` has the same as `sonicwave-web`.) It's about 16 MB, or about 5 MB with gzip/brotli. The
browser keeps it after the first visit.

## Jellyfin

Jellyfin answers browsers from any address (`Access-Control-Allow-Origin: *`), so Sonicwave Web can be hosted
anywhere and signed in to with the server address, a password or a Quick Connect code.

Serving it from the same address as Jellyfin (for example `/sonicwave` behind the same reverse proxy) is what lets
Jellyfin's own Music section open it later, and lets it reuse the Jellyfin web login that's saved in the same
browser.

## Browsers

It needs WebAssembly garbage collection: Chrome or Edge 119+, Firefox 120+, Safari 18.2+.

## Not in the web version yet

These need the Web Audio API in place of plain `<audio>`:
- the equalizer, crossfade and Automix blends
- even loudness above 0 dB
- the DJ's voice over the music
- the spectrum

Not possible in a browser, or not worth it there: downloads for offline (only the browser cache), local music
folders, exclusive or bit-perfect output.

Like the iPhone app, it doesn't have the newest Android features yet. Moving them into `core/src/commonMain` brings
them to the iPhone and the web together.

## Known limits

- The app is drawn on a canvas (Compose for the web). Text can't be selected and the browser's find doesn't search
  it.
- Phone browsers' on-screen keyboards haven't been tried yet. Compose for the web 1.7 handles key presses, and
  newer versions handle on-screen keyboards better.
