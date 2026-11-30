# Desktop sources

`kotlin/com/andy/jellywave/` is the Android app's own code (features and screens), so the Windows, macOS and
Linux apps do exactly what the phone does. Files there are kept as close to `app/src/main/java/...` as possible;
the differences are where the desktop has no Android (playback runs on `DesktopPlayback` and the desktop audio
engine instead of Media3, files are picked with the desktop's dialogs).

`kotlin/android/` holds small stand-ins for the few Android classes that code touches (settings storage, the main
thread, Uri, Log, Base64), written for the desktop JVM. They are not Android: just enough of the same names for the
shared code to run unchanged.
