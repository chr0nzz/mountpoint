#!/bin/sh
set -eu

VLC_VERSION="3.7.5"
VLC_URL="https://download.videolan.org/cocoapods/prod/MobileVLCKit-3.7.5-a213fd11-6de05adc.tar.xz"
VLC_SHA256="a76f7a6cfcde4209b56f943e6e18400659d8a7a93ff482f8b1d059468d11e6be"

root=$(cd "$(dirname "$0")/.." && pwd)
dest="$root/Vendor"
stamp="$dest/.vlckit-$VLC_VERSION-arm64"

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
for bin in "$dest"/MobileVLCKit.xcframework/ios-arm64_armv7*/MobileVLCKit.framework/MobileVLCKit; do
    if lipo -archs "$bin" | grep -q armv7; then
        lipo "$bin" -thin arm64 -output "$bin.arm64"
        mv "$bin.arm64" "$bin"
    fi
done
plist="$dest/MobileVLCKit.xcframework/Info.plist"
i=0
while /usr/libexec/PlistBuddy -c "Print :AvailableLibraries:$i" "$plist" >/dev/null 2>&1; do
    if [ "$(/usr/libexec/PlistBuddy -c "Print :AvailableLibraries:$i:SupportedPlatformVariant" "$plist" 2>/dev/null || true)" = "" ]; then
        /usr/libexec/PlistBuddy -c "Delete :AvailableLibraries:$i:SupportedArchitectures" -c "Add :AvailableLibraries:$i:SupportedArchitectures array" -c "Add :AvailableLibraries:$i:SupportedArchitectures:0 string arm64" "$plist"
    fi
    i=$((i + 1))
done
cp "$work/MobileVLCKit-binary/COPYING.txt" "$dest/MobileVLCKit-COPYING.txt"
rm -f "$dest"/.vlckit-*
touch "$stamp"
echo "VLCKit $VLC_VERSION ready in $dest"
