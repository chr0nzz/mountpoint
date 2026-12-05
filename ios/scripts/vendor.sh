#!/bin/sh
set -eu

VLC_VERSION="3.7.5"
VLC_URL="https://download.videolan.org/cocoapods/prod/MobileVLCKit-3.7.5-a213fd11-6de05adc.tar.xz"
VLC_SHA256="a76f7a6cfcde4209b56f943e6e18400659d8a7a93ff482f8b1d059468d11e6be"

root=$(cd "$(dirname "$0")/.." && pwd)
dest="$root/Vendor"
stamp="$dest/.vlckit-$VLC_VERSION"

if [ -f "$stamp" ] && [ -d "$dest/MobileVLCKit.xcframework" ]; then
    exit 0
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -fsSL "$VLC_URL" -o "$work/vlc.tar.xz"
echo "$VLC_SHA256  $work/vlc.tar.xz" | shasum -a 256 -c - >/dev/null
tar -xJf "$work/vlc.tar.xz" -C "$work"

mkdir -p "$dest"
rm -rf "$dest/MobileVLCKit.xcframework" "$dest/MobileVLCKit-COPYING.txt"
mv "$work/MobileVLCKit-binary/MobileVLCKit.xcframework" "$dest/"
cp "$work/MobileVLCKit-binary/COPYING.txt" "$dest/MobileVLCKit-COPYING.txt"
rm -f "$dest"/.vlckit-*
touch "$stamp"
echo "VLCKit $VLC_VERSION ready in $dest"
