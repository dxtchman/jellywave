#!/bin/sh
# Puts the built web version (gradle :core:wasmJsBrowserDistribution) and the Jellyfin hook where the Jellyfin
# container reads them: ~/jellyfin/sonica, mounted in the container at /sonica. A new Sonica takes effect on
# the next page load; a new start.sh on Jellyfin's next start.
set -e
here=$(cd "$(dirname "$0")" && pwd)
dest="${1:-$HOME/jellyfin/sonica}"
dist="$here/../../core/build/dist/wasmJs/productionExecutable"
[ -f "$dist/sonica.js" ] || { echo "Build it first: gradle :core:wasmJsBrowserDistribution"; exit 1; }
mkdir -p "$dest"
rm -rf "$dest/web.new"
cp -r "$dist" "$dest/web.new"
rm -f "$dest/web.new"/*.map
cp "$here/hook.js" "$dest/web.new/"
rm -rf "$dest/web.old"
if [ -d "$dest/web" ]; then mv "$dest/web" "$dest/web.old"; fi
mv "$dest/web.new" "$dest/web"
rm -rf "$dest/web.old"
cp "$here/start.sh" "$dest/start.sh"
chmod +x "$dest/start.sh"
echo "Sonica Web is in $dest"
