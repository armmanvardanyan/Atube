#!/usr/bin/env bash
# Bundles the latest yt-dlp release into the app (res/raw/ytdlp overrides the library's older copy).
# Run before a release, so a fresh install can download before its first daily yt-dlp self-update.
set -euo pipefail
cd "$(dirname "$0")/.."
DST=app/src/main/res/raw/ytdlp
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
BASE=https://github.com/yt-dlp/yt-dlp/releases/latest/download
curl -fsSL "$BASE/yt-dlp" -o "$TMP/yt-dlp"
curl -fsSL "$BASE/SHA2-256SUMS" -o "$TMP/sums"
want=$(awk '$2 == "yt-dlp" {print $1}' "$TMP/sums")
got=$(shasum -a 256 "$TMP/yt-dlp" | awk '{print $1}')
[ -n "$want" ] && [ "$want" = "$got" ] || { echo "checksum mismatch: want $want got $got"; exit 1; }
mkdir -p "$(dirname "$DST")" && mv "$TMP/yt-dlp" "$DST"
echo "bundled yt-dlp $(unzip -p "$DST" yt_dlp/version.py 2>/dev/null | grep -m1 -oE "__version__ = '[^']+'" | cut -d"'" -f2)"
