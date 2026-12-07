#!/bin/sh
set -eu

out=${1:?usage: make.sh <output dir>}
font=${FONT:-/usr/share/fonts/noto/NotoSans-Bold.ttf}
quiet="-hide_banner -loglevel error -y"

rm -rf "$out"
mkdir -p "$out/media/Music" "$out/media/Movies" "$out/media/Books" "$out/media/Paperwork" "$out/photos"

cover() {
    ffmpeg $quiet -f lavfi -i "gradients=s=1200x1200:c0=$2:c1=$3:c2=$4:x0=0:y0=0:x1=1200:y1=1200:seed=$5,format=yuv420p" \
        -vf "drawtext=fontfile=$font:text='$6':fontcolor=white@0.92:fontsize=86:x=80:y=h-260,drawtext=fontfile=$font:text='$7':fontcolor=white@0.7:fontsize=48:x=84:y=h-150" \
        -frames:v 1 -q:v 3 "$1"
}

album() {
    dir="$out/media/Music/$1 - $2"
    mkdir -p "$dir"
    cover "$dir/cover.jpg" "$3" "$4" "$5" "$6" "$2" "$1"
    n=1
    shift 6
    for song in "$@"; do
        title=${song%%:*}
        secs=${song##*:}
        file=$(printf '%s/%02d %s.mp3' "$dir" "$n" "$title")
        ffmpeg $quiet -f lavfi -i "anullsrc=r=44100:cl=stereo" -i "$dir/cover.jpg" -t "$secs" \
            -map 0:a -map 1 -c:a libmp3lame -b:a 320k -c:v copy -id3v2_version 3 \
            -metadata title="$title" -metadata artist="$artist" -metadata album="$name" -metadata track="$n" \
            -metadata:s:v comment="Cover (front)" "$file"
        n=$((n + 1))
    done
}

artist="The Night Office"; name="Small Hours"
album "$artist" "$name" "#3b2a8f" "#c0428a" "#f2a65a" 11 "Paper Moons:214" "Porch Light:262" "Slow Signal:232" "Last Train:188" "Quiet Rooms:245"
artist="Harbour Lights"; name="Northern Line"
album "$artist" "$name" "#0f4c5c" "#2fa39a" "#d9f0e3" 23 "Northern Line:241" "Tidewater:198" "Glass Coast:276" "Lantern Hour:219"
artist="June Atlas"; name="Late Bloom"
album "$artist" "$name" "#5b1f2a" "#d1495b" "#f6c177" 37 "Late Bloom:203" "Orchard:229" "Saltwater Years:254" "Paper Planes:191"

cat > "$out/media/Music/The Night Office - Small Hours/01 Paper Moons.lrc" <<'LRC'
[00:04.00]The porch light hums a song
[00:09.50]We walked home under paper moons
[00:15.00]And nobody knew the words
[00:20.50]But we sang them anyway
[00:27.00]Streetlights counting down the hours
[00:33.00]Every window gold and blue
[00:39.00]If the night forgets our names
[00:45.00]I'll still remember you
LRC

here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$out/photos/Banff 2026" "$out/photos/Lisbon" "$out/photos/Family" "$out/photos/Screenshots"
i=1
for spec in "#2a4d8f:#f2b48c:#4c5e7a:#1f2e33" "#14315c:#7fb3d5:#5a7d9a:#22333b" "#3b1f4a:#f08a5d:#6b4f6e:#2b1d2e" "#0f3b57:#9ad1d4:#3e6b80:#16323f" \
    "#1c2541:#e0aaff:#5a4e7c:#1b1b2f" "#2d3a3a:#f6d6a8:#5f7470:#263330" "#0b2545:#8da9c4:#4f6d7a:#13293d" "#401f3e:#fca17d:#7d5a6a:#2e1a2b" \
    "#103b2e:#cde7b0:#4f7a5a:#1a2e22" "#1e3d59:#ffc13b:#5e6f80:#1b2a38" "#22313f:#b5d8f0:#6c8aa0:#1d2a33" "#3a2e39:#f4c095:#7a6a73:#2a2128"; do
    python3 "$here/land.py" "$(printf '%s/photos/Banff 2026/IMG_%04d.jpg' "$out" $((4020 + i)))" "$i" $(echo "$spec" | tr ':' ' ')
    i=$((i + 1))
done
i=1
for spec in "#5a3e2b:#f7d9a8:#a0785a:#3d2a1e" "#1d3557:#f1faee:#457b9d:#1b2a3a" "#6d2e46:#f9c6a8:#a26769:#3a1f2b" "#0a6e75:#c6f1e7:#3d8c8f:#174b4f"; do
    python3 "$here/land.py" "$(printf '%s/photos/Lisbon/IMG_%04d.jpg' "$out" $((3100 + i)))" $((i + 40)) $(echo "$spec" | tr ':' ' ')
    i=$((i + 1))
done

ffmpeg $quiet -f lavfi -i "gradients=s=1920x1080:c0=#0b3954:c1=#087e8b:c2=#ffd166:speed=0.02:seed=5,format=yuv420p" -f lavfi -i "anullsrc=r=48000:cl=stereo" \
    -t 20 -c:v libx264 -preset veryfast -crf 26 -c:a aac -shortest "$out/media/Movies/Northern Lights.mp4"
ffmpeg $quiet -f lavfi -i "gradients=s=1920x1080:c0=#3d405b:c1=#e07a5f:c2=#f2cc8f:speed=0.02:seed=9,format=yuv420p" -f lavfi -i "anullsrc=r=48000:cl=stereo" \
    -t 20 -c:v libx264 -preset veryfast -crf 26 -c:a aac -shortest "$out/media/Movies/Coastline.mkv"
cat > "$out/media/Movies/Coastline.en.srt" <<'SRT'
1
00:00:01,000 --> 00:00:05,000
The tide comes in twice a day.

2
00:00:06,000 --> 00:00:10,000
Nobody here has ever counted why.
SRT

book="$out/media/Books/The Lantern Keeper"
mkdir -p "$book"
cover "$book/cover.jpg" "#1b263b" "#415a77" "#e0b15a" 51 "The Lantern Keeper" "Mara Ellis"
meta="$book/.meta"
printf ';FFMETADATA1\ntitle=The Lantern Keeper\nartist=Mara Ellis\nalbum=The Lantern Keeper\ngenre=Audiobook\n' > "$meta"
start=0
n=1
for chapter in "Opening Credits:40" "The Harbour:540" "A Light in the Fog:610" "The Keeper's Log:580" "Storm Season:650" "What the Tide Left:520" "Morning:470" "End Credits:60"; do
    t=${chapter%%:*}; len=${chapter##*:}
    printf '[CHAPTER]\nTIMEBASE=1/1000\nSTART=%d\nEND=%d\ntitle=%s\n' $((start * 1000)) $(((start + len) * 1000)) "$t" >> "$meta"
    start=$((start + len)); n=$((n + 1))
done
ffmpeg $quiet -f lavfi -i "anullsrc=r=22050:cl=mono" -t "$start" -c:a aac -b:a 24k "$book/audio.m4a"
ffmpeg $quiet -i "$book/audio.m4a" -i "$meta" -i "$book/cover.jpg" -map 0:a -map 2 -map_metadata 1 -map_chapters 1 -c copy \
    -disposition:v attached_pic -f ipod "$book/The Lantern Keeper.m4b"
rm "$book/audio.m4a" "$meta"

for doc in "Lease 2026.pdf" "Car insurance.pdf" "Taxes 2025.pdf" "Warranty - Dishwasher.pdf"; do
    printf '%%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj 2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj 3 0 obj<</Type/Page/MediaBox[0 0 612 792]/Parent 2 0 R>>endobj\ntrailer<</Root 1 0 R>>\n%%%%EOF\n' > "$out/media/Paperwork/$doc"
done
printf 'Pasta, lemon, parmesan, black pepper.\n' > "$out/media/Paperwork/Recipes.md"
printf 'Wi-Fi: Harbour-5G\n' > "$out/media/Paperwork/House notes.txt"

printf '#EXTM3U\n#EXTINF:214,The Night Office - Paper Moons\n../The Night Office - Small Hours/01 Paper Moons.mp3\n#EXTINF:241,Harbour Lights - Northern Line\n../Harbour Lights - Northern Line/01 Northern Line.mp3\n#EXTINF:203,June Atlas - Late Bloom\n../June Atlas - Late Bloom/01 Late Bloom.mp3\n' > "$out/media/Music/Road Trip.m3u8"

echo "Demo library ready in $out"
