# Sonicwave

Andy's personal music player: Poweramp-style playback and sound with Finamp-style server support, for songs on the phone and on a Jellyfin, Emby or Plex server in one library. On Android, Windows, macOS, Linux and iPhone.

## Install

Every push to `main` builds a new release with every app. Open the latest [release](../../releases/latest) and pick yours:

- **Android:** tap **Sonicwave.apk** on the phone. New builds install over the old one and keep your settings and downloads.
- **Windows:** `Sonicwave-N-windows-setup.msi` (or `.exe`).
- **macOS:** the `.dmg` for your Mac (`apple-silicon` for M1 and newer, `intel` for older). The app isn't signed by Apple, so the first time right-click it and choose **Open** (on macOS 15: System Settings › Privacy & Security › Open Anyway).
- **Linux:** `.rpm` for Fedora/openSUSE (`sudo dnf install ./Sonicwave-N-linux-x86_64.rpm`), `.deb` for Ubuntu/Debian/Mint, the `.AppImage` for any distro (`chmod +x` it and run it), or the `.flatpak` (`flatpak install --user Sonicwave-N-linux-x86_64.flatpak`).
- **iPhone / iPad:** `Sonicwave-N-ios-unsigned.ipa`. Apple only lets signed apps install, so sign it with your Apple ID while installing, using [Sideloadly](https://sideloadly.io) or [AltStore](https://altstore.io) on a computer. With a free Apple ID it has to be reinstalled every 7 days; with a paid developer account ($99/year) it lasts a year and can go through TestFlight.

## How it's built

- `app/` is the Android app (Kotlin, Jetpack Compose, Media3).
- `core/` is shared by the desktop and iPhone apps (Kotlin Multiplatform + Compose Multiplatform): the Jellyfin, Emby and Plex clients, the library, lyrics, the queue, the equalizer and all the screens.
- `desktop/` is the Windows/macOS/Linux app: FFmpeg decodes, gapless or crossfaded, with the 10-band EQ. `gradle :desktop:run` runs it; `Sonicwave --check` tests that it can play on a computer.
- `iosApp/` is the small iPhone app around `core/` (Apple's player, background audio, lock screen controls).

## Features

**Library**
- Phone songs and Jellyfin songs together, with All / Phone / Jellyfin / Downloaded filters
- Songs, Albums, Artists, Playlists, Folders and Genres tabs, with sorting
- Search across songs, albums and artists
- Smart lists: Favorites, Recently added, Recently played, Most played, Downloaded
- Your own playlists (mixing phone and Jellyfin songs), plus your Jellyfin playlists

**Servers: Jellyfin, Emby and Plex (Finamp-style)**
- Pick your server type on first launch; add, switch and remove servers in Settings
- Jellyfin: password or Quick Connect. Emby: password. Plex: a code at plex.tv/link
- Stream in original quality or transcoded (separate quality for mobile data)
- Download songs, albums, artists or playlists for offline listening, plus an offline mode
- Favorites sync both ways, Instant mix, server lyrics
- Plays are reported to Jellyfin, so play counts and "continue listening" stay accurate

**Playback and sound (Poweramp-style)**
- Gapless playback
- Built-in 10-band EQ with bass, treble and preamp, 13 presets, custom presets, and a soft limiter
- ReplayGain / Jellyfin normalization volume leveling
- Speed and pitch control, skip silence
- Sleep timer with fade-out, or stop at the end of the song
- Synced lyrics (Jellyfin, or .lrc files next to phone songs) with tap-to-seek
- Queue: reorder, remove, play next, add to queue, clear
- Resumes your last queue and position
- Swipe the cover or mini player to change songs
- Lock screen, notification, Bluetooth and headset controls
- Now playing tinted by the album art, 8 accent colors
