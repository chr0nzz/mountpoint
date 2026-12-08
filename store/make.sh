#!/bin/sh
set -eu

here=$(cd "$(dirname "$0")" && pwd)
src=${1:?usage: make.sh <source dir with android/ fold/ iphone/ ipad/>}
out="$here/out"
theme=${THEME:-dark}
bold=${BOLD:-/usr/share/fonts/noto/NotoSans-Bold.ttf}
regular=${REGULAR:-/usr/share/fonts/noto/NotoSans-Regular.ttf}
top=${TOP:-#0f3d38}
bottom=${BOTTOM:-#08100f}
icon="$here/../ios/Mountpoint/Resources/Assets.xcassets/AppIcon.appiconset/icon.png"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
rm -rf "$out"
mkdir -p "$out/play/phone" "$out/play/tablet" "$out/appstore/iphone" "$out/appstore/ipad"

card() {
    shot=$1; dst=$2; w=$3; h=$4; title=$5; sub=$6
    short=$((w < h ? w : h))
    pad=$((short * 8 / 100))
    title_pt=$((short * 64 / 1000))
    sub_pt=$((short * 34 / 1000))
    magick -size "$((w * 86 / 100))x" -background none -fill white -font "$bold" -pointsize "$title_pt" -gravity center caption:"$title" "$tmp/title.png"
    magick -size "$((w * 82 / 100))x" -background none -fill "#c9d6d3" -font "$regular" -pointsize "$sub_pt" -gravity center caption:"$sub" "$tmp/sub.png"
    th=$(magick identify -format %h "$tmp/title.png")
    uh=$(magick identify -format %h "$tmp/sub.png")
    gap=$((short * 15 / 1000))
    head=$((pad + th + gap + uh + pad * 6 / 10))
    box_w=$((w * 84 / 100))
    box_h=$((h - head - pad * 6 / 10))
    magick "$shot" -resize "${box_w}x${box_h}" "$tmp/shot.png"
    sw=$(magick identify -format %w "$tmp/shot.png")
    radius=$((sw / 18))
    magick "$tmp/shot.png" \( +clone -alpha extract -fill black -colorize 100 -fill white -draw "roundrectangle 0,0 %[fx:w-1],%[fx:h-1] $radius,$radius" \) -alpha off -compose CopyOpacity -composite "$tmp/round.png"
    magick -size "${w}x${h}" "gradient:$top-$bottom" \
        "$tmp/title.png" -gravity north -geometry "+0+$pad" -composite \
        "$tmp/sub.png" -gravity north -geometry "+0+$((pad + th + gap))" -composite \
        "$tmp/round.png" -gravity north -geometry "+0+$head" -composite \
        -alpha off "$dst"
}

set_cards() {
    set_dir=$1; set_dst=$2; set_w=$3; set_h=$4
    n=1
    while IFS='|' read -r name title sub; do
        [ -z "$name" ] && continue
        card "$src/$set_dir/$theme/$name.png" "$set_dst/$n-$name.png" "$set_w" "$set_h" "$title" "$sub"
        n=$((n + 1))
    done
}

set_cards android "$out/play/phone" 1080 1920 <<'LIST'
browse|Your home server, in your pocket|Every share on your NAS, PC or Mac
player|Stream your own music|Your albums, your covers, no subscription
lyrics|Lyrics that follow along|From .lrc files, or found for you online
book|Audiobooks that remember your place|Chapters, speed and a sleep timer
photos|Every photo, straight from the share|Swipe through folders, save what you want
playlist|Playlists and favourites|Kept on your phone, or M3U on the server
actions|Save, share and copy anything|To your phone, other apps or another server
LIST

set_cards fold "$out/play/tablet" 2560 1600 <<'LIST'
fold-music|Made for big screens|Tablets and foldables get a second pane
fold-photos|Browse and preview at once|Pick a file, see it on the right
LIST

set_cards iphone "$out/appstore/iphone" 1320 2868 <<'LIST'
browse|Your home server, in your pocket|Every share on your NAS, PC or Mac
player|Stream your own music|Your albums, your covers, no subscription
lyrics|Lyrics that follow along|From .lrc files, or found for you online
music|Your whole library|Albums and artists from your own folders
photos|Every photo, straight from the share|Swipe through folders, save what you want
photo|Save, share and copy anything|To your phone, other apps or another server
LIST

set_cards ipad "$out/appstore/ipad" 2064 2752 <<'LIST'
photo|Your files, side by side|Sidebar, list and preview on iPad
nowplaying|Music while you browse|Now Playing right next to your files
lyrics|Lyrics that follow along|From .lrc files, or found for you online
music|Your whole library|Albums and artists from your own folders
LIST

magick "$icon" -resize 512x512 "$out/play/icon-512.png"
magick "$icon" -resize 200x200 \( +clone -alpha extract -fill black -colorize 100 -fill white -draw "roundrectangle 0,0 199,199 46,46" \) -alpha off -compose CopyOpacity -composite "$tmp/icon.png"
magick -size 1024x500 "gradient:$top-$bottom" \
    "$tmp/icon.png" -gravity west -geometry +80+0 -composite \
    -fill white -font "$bold" -pointsize 72 -gravity northwest -annotate +330+150 "Mountpoint" \
    \( -size 620x -background none -fill "#c9d6d3" -font "$regular" -pointsize 34 caption:"Stream your music, audiobooks and movies from your home server" \) -gravity northwest -geometry +334+260 -composite \
    -alpha off "$out/play/feature-graphic.png"

echo "Store images in $out"
