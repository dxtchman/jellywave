#!/bin/sh
# Starts Jellyfin with Sonica Web inside it: Jellyfin's web page gets one script tag (hook.js, which opens
# Sonica for Music) and Sonica is served at /web/sonica/.
#
# The container is made fresh from the image at every start, and its web folder is read-only, so a copy of the web
# folder is made each time (about a second) and Jellyfin is pointed at it. If anything here fails, Jellyfin starts
# exactly as it would without this.
src="${JELLYFIN_WEB_DIR:-/jellyfin/jellyfin-web}"
web=/tmp/jellyfin-web
if rm -rf "$web" && cp -a "$src" "$web" \
    && sed -i 's|</head>|<script defer src="sonica/hook.js"></script></head>|' "$web/index.html" \
    && ln -s /sonica/web "$web/sonica"; then
    # The address it had as Sonicwave keeps working (bookmarks, a page left open).
    ln -s /sonica/web "$web/sonicwave" 2>/dev/null || true
    export JELLYFIN_WEB_DIR="$web"
    echo "sonica: Jellyfin's web page has the Sonica hook; Sonica Web is at /web/sonica/"
else
    echo "sonica: couldn't add the hook; starting Jellyfin as it is"
fi
exec /jellyfin/jellyfin "$@"
