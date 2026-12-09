#!/usr/bin/env bash
# Makes demo videos for tests and screenshots (SPEC §17: demo content only). Each is a slow brand-colored
# gradient with a made-up title, a big running clock (so screenshots of several screens show they're in
# step) and a short beep on every whole second (so you can hear it). 720p H.264/AAC MP4, plus one MKV that
# fails the compatibility check.
#   tools/make-demo-videos.sh [output dir] (default: build/demo-media)
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=${1:-build/demo-media}
mkdir -p "$OUT"
FONT=$(fc-match -f '%{file}' 'sans:bold' 2>/dev/null || true)

make() { # make <file> <title> <seconds> <c0> <c1> [extra ffmpeg output args...]
  local file=$1 title=$2 secs=$3 c0=$4 c1=$5; shift 5
  [ -s "$OUT/$file" ] && return
  ffmpeg -loglevel error -y \
    -f lavfi -i "gradients=s=1280x720:c0=$c0:c1=$c1:speed=0.01:d=$secs:r=30" \
    -f lavfi -i "sine=f=880:d=$secs:samples_per_frame=1470,volume='if(lt(mod(t,1),0.06),0.6,0)':eval=frame" \
    -vf "drawtext=fontfile='$FONT':text='$title':fontcolor=white:fontsize=64:x=(w-tw)/2:y=h*0.28:shadowcolor=black@0.4:shadowx=3:shadowy=3,\
drawtext=fontfile='$FONT':text='%{pts\\:hms}':fontcolor=white:fontsize=120:x=(w-tw)/2:y=h*0.5:shadowcolor=black@0.4:shadowx=4:shadowy=4,\
drawtext=fontfile='$FONT':text='frame %{frame_num}':fontcolor=white@0.85:fontsize=40:x=(w-tw)/2:y=h*0.74" \
    -t "$secs" -shortest "$@" "$OUT/$file"
  echo "made $OUT/$file"
}

make "Demo Day.mp4"            "Demo Day"            90 0x36c5f0 0x2eb67d -c:v libx264 -preset veryfast -pix_fmt yuv420p -b:v 2500k -g 30 -c:a aac -b:a 128k -movflags +faststart
make "Quarterly Vibes.mp4"     "Quarterly Vibes"     60 0xe01e5a 0xecb22e -c:v libx264 -preset veryfast -pix_fmt yuv420p -b:v 2500k -g 30 -c:a aac -b:a 128k -movflags +faststart
make "Synergy Llama Live.mp4"  "Synergy Llama Live"  45 0x2eb67d 0xecb22e -c:v libx264 -preset veryfast -pix_fmt yuv420p -b:v 2500k -g 30 -c:a aac -b:a 128k -movflags +faststart
make "Offsite Bloopers.mkv"    "Offsite Bloopers"    30 0x36c5f0 0xe01e5a -c:v libvpx-vp9 -pix_fmt yuv420p -b:v 1500k -deadline realtime -cpu-used 8 -c:a libopus
