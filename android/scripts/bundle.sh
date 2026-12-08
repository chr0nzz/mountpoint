#!/bin/sh
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
gradle=app/build.gradle.kts

[ -f keystore.properties ] || { echo "keystore.properties missing"; exit 1; }
current=$(awk '/^        versionCode = / { print $3; exit }' "$gradle")
version=$(awk -F'"' '/^        versionName = / { print $2; exit }' "$gradle")
[ -n "$current" ] && [ -n "$version" ] || { echo "versionCode or versionName missing in $gradle"; exit 1; }

if [ "${BUMP:-1}" = 1 ]; then
    build=$((current + 1))
    awk -v b="$build" '/^        versionCode = / && !done { print "        versionCode = " b; done = 1; next } { print }' "$gradle" > "$gradle.tmp"
    mv "$gradle.tmp" "$gradle"
    if git rev-parse --git-dir >/dev/null 2>&1; then
        git add "$gradle"
        git commit -q -m "chore: Android build $build"
    fi
else
    build=$current
fi

./gradlew --no-daemon -q bundleRelease
echo "Built Mountpoint $version ($build): $root/app/build/outputs/bundle/release/app-release.aab"
