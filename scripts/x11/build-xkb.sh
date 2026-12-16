#!/usr/bin/env bash
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
ASSETS="$ROOT/build/xkb/assets"

rm -rf "$ASSETS" && mkdir -p "$ASSETS"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
(cd "$TMP" && apt-get download xkb-data >/dev/null && dpkg-deb -x xkb-data_*.deb root)
cp -rL "$TMP/root/usr/share/X11/xkb" "$ASSETS/xkb"
dpkg-deb -f "$TMP"/xkb-data_*.deb Version > "$ASSETS/xkb/VERSION"
du -sh "$ASSETS/xkb"
