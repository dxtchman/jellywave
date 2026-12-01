#!/bin/sh
# Starts Jellyfin with Sonicwave Web inside it: Jellyfin's web page gets one script tag (hook.js, which opens
# Sonicwave for Music) and Sonicwave is served at /web/sonicwave/.
#
# The container is made fresh from the image at every start, and its web folder is read-only, so a copy of the web
# folder is made each time (about a second) and Jellyfin is pointed at it. If anything here fails, Jellyfin starts
# exactly as it would without this.
src="${JELLYFIN_WEB_DIR:-/jellyfin/jellyfin-web}"
web=/tmp/jellyfin-web
if rm -rf "$web" && cp -a "$src" "$web" \
    && sed -i 's|</head>|<script defer src="sonicwave/hook.js"></script></head>|' "$web/index.html" \
    && ln -s /sonicwave/web "$web/sonicwave"; then
    export JELLYFIN_WEB_DIR="$web"
    echo "sonicwave: Jellyfin's web page has the Sonicwave hook; Sonicwave Web is at /web/sonicwave/"
else
    echo "sonicwave: couldn't add the hook; starting Jellyfin as it is"
fi
exec /jellyfin/jellyfin "$@"
