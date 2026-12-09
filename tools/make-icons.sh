#!/usr/bin/env bash
# Regenerates every icon from Slackr.svg (needs ImageMagick 7 with librsvg).
# Android adaptive + monochrome launcher layers, web icons (favicon, apple-touch-icon, manifest 192/512/maskable)
# and the store icon. Run from anywhere: tools/make-icons.sh
set -euo pipefail
cd "$(dirname "$0")/.."
SRC=Slackr.svg
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

# The art without its white background group, trimmed to its edges, on a transparent canvas.
sed '/<g id="#ffffffff">/,/<\/g>/d' "$SRC" > "$TMP/art.svg"
magick -background none -density 300 "$TMP/art.svg" -trim +repage "$TMP/art.png"

# fit <size> <art fraction> <background> <out>: the art centred, its longer side = fraction of the canvas.
fit() {
  local inner
  inner=$(awk -v s="$1" -v f="$2" 'BEGIN { printf "%d", s * f }')
  magick "$TMP/art.png" -resize "${inner}x${inner}" -background "$3" -gravity center -extent "$1x$1" \
    -strip "$4"
}

RES=app/src/main/res
# Adaptive icon: 108 dp canvas, 66 dp safe zone; the art fills about 64% so circles don't clip it.
for d in mdpi:108 hdpi:162 xhdpi:216 xxhdpi:324 xxxhdpi:432; do
  dir="$RES/mipmap-${d%%:*}"; size=${d##*:}
  mkdir -p "$dir"
  fit "$size" 0.64 none "$dir/ic_launcher_foreground.png"
  # Themed (monochrome) icon: the same silhouette in one color; Android tints it.
  magick "$dir/ic_launcher_foreground.png" -fill white -colorize 100 "$dir/ic_launcher_monochrome.png"
done

WEB=app/src/main/assets/web/icons
mkdir -p "$WEB"
fit 192 0.84 white "$WEB/icon-192.png"
fit 512 0.84 white "$WEB/icon-512.png"
fit 512 0.66 white "$WEB/icon-maskable-512.png"   # maskable safe zone is the inner 80% circle
fit 180 0.80 white "$WEB/apple-touch-icon.png"     # iOS rounds the corners itself; no transparency
fit 32 0.96 none "$WEB/favicon-32.png"
cp "$SRC" "$WEB/favicon.svg"

mkdir -p fastlane/metadata/android/en-US/images
fit 512 0.84 white fastlane/metadata/android/en-US/images/icon.png

echo "Icons written."

# Notification icon: the white silhouette, trimmed, 24 dp.
for d in mdpi:24 hdpi:36 xhdpi:48 xxhdpi:72 xxxhdpi:96; do
  mkdir -p "app/src/main/res/drawable-${d%%:*}"
  magick app/src/main/res/mipmap-xxxhdpi/ic_launcher_monochrome.png -trim +repage -resize "$(( ${d##*:} * 22 / 24 ))x$(( ${d##*:} * 22 / 24 ))" \
    -background none -gravity center -extent "${d##*:}x${d##*:}" "app/src/main/res/drawable-${d%%:*}/ic_notification.png"
done

# The logo in the app's top bars: the art alone, trimmed, transparent background.
mkdir -p app/src/main/res/drawable-nodpi
magick -background none -density 300 "$TMP/art.svg" -trim +repage -resize 192x192 -gravity center -extent 192x192 \
  app/src/main/res/drawable-nodpi/logo.png
