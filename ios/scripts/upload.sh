#!/bin/sh
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"

current=$(awk '/^    CURRENT_PROJECT_VERSION:/ { print $2; exit }' project.yml)
version=$(awk '/^    MARKETING_VERSION:/ { print $2; exit }' project.yml)
[ -n "$current" ] && [ -n "$version" ] || { echo "Version or build number missing in project.yml"; exit 1; }

if [ "${BUMP:-1}" = 1 ]; then
    build=$((current + 1))
    awk -v b="$build" '/^    CURRENT_PROJECT_VERSION:/ && !done { print "    CURRENT_PROJECT_VERSION: " b; done = 1; next } { print }' project.yml > project.yml.tmp
    mv project.yml.tmp project.yml
    if git rev-parse --git-dir >/dev/null 2>&1; then
        git add project.yml
        git commit -q -m "chore: iOS build $build"
    fi
else
    build=$current
fi

sh scripts/vendor.sh
xcodegen -q

stamp=$(date +%Y-%m-%d)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
archive="$work/Mountpoint.xcarchive"

xcodebuild archive -project Mountpoint.xcodeproj -scheme Mountpoint -configuration Release \
    -destination "generic/platform=iOS" -archivePath "$archive" -derivedDataPath "$work/dd" \
    -allowProvisioningUpdates -quiet

xcodebuild -exportArchive -archivePath "$archive" -exportOptionsPlist ExportOptions.plist \
    -exportPath "$work/export" -allowProvisioningUpdates

organizer="$HOME/Library/Developer/Xcode/Archives/$stamp"
mkdir -p "$organizer"
mv "$archive" "$organizer/Mountpoint $version ($build).xcarchive"
echo "Uploaded Mountpoint $version ($build)"
