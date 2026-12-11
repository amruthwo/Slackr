#!/usr/bin/env bash
# Makes demo videos for tests and screenshots (demo content only). Each is a slow brand-colored
# gradient with a made-up title, a big running clock (so screenshots of several screens show they're in
# step) and a short beep on every whole second (so you can hear it). 720p H.264/AAC MP4, plus one MKV that
# fails the compatibility check. And for music and podcasts: a made-up song (M4A with tags and cover art) and a
# made-up podcast episode (MP3 with tags, no art), both with the same beep on every second.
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

# make_audio <file> <title> <artist> <album> <seconds> <c0 or ""> <c1> [extra ffmpeg output args...]
# A little four-chord tune over the beep; cover art (a gradient with the title) when c0 is given.
make_audio() {
  local file=$1 title=$2 artist=$3 album=$4 secs=$5 c0=$6 c1=$7; shift 7
  [ -s "$OUT/$file" ] && return
  local tune="0.12*sin(2*PI*t*220*pow(2,floor(mod(t/2,4))*5/12))+0.08*sin(2*PI*t*330*pow(2,floor(mod(t/2,4))*5/12))+if(lt(mod(t,1),0.06),0.3*sin(2*PI*880*t),0)"
  if [ -n "$c0" ]; then
    local cover; cover=$(mktemp --suffix=.jpg)
    ffmpeg -loglevel error -y -f lavfi -i "gradients=s=600x600:c0=$c0:c1=$c1:d=1" \
      -vf "drawtext=fontfile='$FONT':text='$title':fontcolor=white:fontsize=56:x=(w-tw)/2:y=(h-th)/2:shadowcolor=black@0.4:shadowx=3:shadowy=3" \
      -frames:v 1 -update 1 "$cover"
    ffmpeg -loglevel error -y -f lavfi -i "aevalsrc='$tune':s=44100:d=$secs" -i "$cover" -map 0:a -map 1:v -c:v copy -disposition:v attached_pic \
      -metadata title="$title" -metadata artist="$artist" -metadata album="$album" "$@" "$OUT/$file"
    rm -f "$cover"
  else
    ffmpeg -loglevel error -y -f lavfi -i "aevalsrc='$tune':s=44100:d=$secs" \
      -metadata title="$title" -metadata artist="$artist" -metadata album="$album" "$@" "$OUT/$file"
  fi
  echo "made $OUT/$file"
}

make_audio "synergy-shuffle.m4a" "Synergy Shuffle" "The Stand-Ups" "Out of Office" 150 0xe01e5a 0x36c5f0 -c:a aac -b:a 128k -movflags +faststart
make_audio "circle-back-ep12.mp3" "Ep. 12: Reply All Considered Harmful" "Circle Back" "Circle Back" 1200 "" "" -ac 1 -c:a libmp3lame -b:a 48k
