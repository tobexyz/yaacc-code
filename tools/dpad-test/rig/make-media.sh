#!/bin/sh
# Generates small test media for the D-pad test: music with tags (artists, albums, tracks), pictures, a few videos.
# Enough rows that a list needs scrolling (24 tracks in 3 artists x 2 albums, 3 picture folders of 6, 3 videos).
# usage: make-media.sh <target dir>      needs ffmpeg
set -eu
out=${1:?target dir}
mkdir -p "$out/Music" "$out/Pictures" "$out/Videos"
n=0
for artist in "Alpha Artist" "Beta Artist" "Gamma Artist"; do
  for album in "First Album" "Second Album"; do
    dir="$out/Music/$artist/$album"; mkdir -p "$dir"
    for t in 1 2 3 4; do
      n=$((n + 1))
      f=$(printf '%s/%02d Track %d.flac' "$dir" "$t" "$n")
      [ -f "$f" ] && continue
      ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=$((200 + n * 20)):duration=180" \
        -metadata title="Track $n" -metadata artist="$artist" -metadata album="$album" \
        -metadata album_artist="$artist" -metadata track="$t" -metadata genre="Test $((n % 3))" "$f"
    done
  done
done
for folder in Holiday Garden Party; do
  mkdir -p "$out/Pictures/$folder"
  for i in 1 2 3 4 5 6; do
    f="$out/Pictures/$folder/$folder $i.jpg"
    [ -f "$f" ] && continue
    ffmpeg -loglevel error -y -f lavfi -i "testsrc=size=320x240:rate=1:duration=1" -frames:v 1 "$f"
  done
done
for i in 1 2 3; do
  f="$out/Videos/Clip $i.mp4"
  [ -f "$f" ] && continue
  ffmpeg -loglevel error -y -f lavfi -i "testsrc=size=320x240:rate=10:duration=3" -pix_fmt yuv420p "$f"
done
echo "media in $out: $(find "$out" -type f | wc -l) files"
