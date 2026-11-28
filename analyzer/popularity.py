#!/usr/bin/env python3
"""
Adds how well known each artist is to analysis.json, so the app's first-run picker ("pick your favorite
genres, then your top artists") only offers artists people have heard of.

For every artist in the Jellyfin library it looks up the number of fans the artist has on Deezer (free public
API, no key; only artist names are sent). Results are cached in popularity.tsv and refreshed every 45 days, so
nightly runs only look up new artists. Adds "artists": {"<name>": fans, ...} to the end of analysis.json
(0 means Deezer doesn't know the artist).

  python3 popularity.py --db jellyfin.db --cache popularity.tsv --into analysis.json

Never fails the nightly run: if Deezer can't be reached, cached numbers are used.
"""
import argparse
import json
import os
import re
import sqlite3
import sys
import time
import unicodedata
import urllib.parse
import urllib.request

REFRESH_S = 45 * 24 * 3600
MAX_LOOKUPS = 4000  # per run
GAP_S = 0.12  # Deezer allows 50 requests per 5 seconds


def norm(name):
    s = unicodedata.normalize("NFKD", name).encode("ascii", "ignore").decode().lower()
    s = s.replace("&", " and ").replace("$", "s")
    s = re.sub(r"^the\s+", "", s.strip())
    return re.sub(r"[^a-z0-9]+", "", s)


def library_artists(db):
    con = sqlite3.connect(f"file:{db}?mode=ro", uri=True)
    names = set()
    q = """SELECT AlbumArtists, Artists FROM BaseItems
           WHERE Type='MediaBrowser.Controller.Entities.Audio.Audio'"""
    for album_artists, artists in con.execute(q):
        for field in (album_artists, artists):
            for n in (field or "").split("|"):
                n = n.strip()
                if n and n.lower() not in ("various artists", "unknown artist", "va"):
                    names.add(n)
    con.close()
    return sorted(names)


def lookup(name):
    """Fans on Deezer for the artist with this exact name (the biggest one if several share it), else 0."""
    url = "https://api.deezer.com/search/artist?" + urllib.parse.urlencode({"q": name, "limit": 10})
    req = urllib.request.Request(url, headers={"User-Agent": "jellywave-popularity/1"})
    with urllib.request.urlopen(req, timeout=15) as r:
        d = json.load(r)
    if "error" in d:
        raise RuntimeError(d["error"])
    want = norm(name)
    fans = [a.get("nb_fan", 0) for a in d.get("data", []) if norm(a.get("name", "")) == want]
    return max(fans) if fans else 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--db", required=True)
    ap.add_argument("--cache", required=True)
    ap.add_argument("--into", required=True)
    a = ap.parse_args()

    cache = {}
    if os.path.exists(a.cache):
        for line in open(a.cache, encoding="utf-8"):
            parts = line.rstrip("\n").split("\t")
            if len(parts) == 3:
                cache[parts[0]] = (int(parts[1]), int(parts[2]))

    names = library_artists(a.db)
    now = int(time.time())
    todo = [n for n in names if n not in cache or now - cache[n][1] > REFRESH_S]
    looked, failed = 0, 0
    for n in todo[:MAX_LOOKUPS]:
        try:
            cache[n] = (lookup(n), now)
            looked += 1
        except Exception as e:
            failed += 1
            if failed >= 5:
                print(f"popularity: giving up for now ({e})", file=sys.stderr)
                break
        time.sleep(GAP_S)

    tmp = a.cache + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        for n, (fans, at) in sorted(cache.items()):
            f.write(f"{n}\t{fans}\t{at}\n")
    os.replace(tmp, a.cache)

    with open(a.into, encoding="utf-8") as f:
        d = json.load(f)
    d.pop("artists", None)
    d["artists"] = {n: cache[n][0] for n in names if n in cache}
    tmp = a.into + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, separators=(",", ":"))
    os.replace(tmp, a.into)
    print(f"popularity: {len(d['artists'])} artists ({looked} looked up, {failed} failed)")


if __name__ == "__main__":
    main()
