#!/bin/bash
# Build the release APK and attach it to the rolling "latest" GitHub Release
# (tag moved to the current commit, asset replaced).
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
OUT=app/build/showdown-lite.apk
cp "$APK" "$OUT"
SHA=$(git rev-parse --short HEAD)
NOTES="Build of $SHA ($(date -u +%Y-%m-%dT%H:%MZ)). Download showdown-lite.apk and open it on your phone to install/update."
git tag -f latest HEAD >/dev/null
git push -q -f origin latest
# Recreate the release (rather than editing it) so GitHub's "published" date is this build's.
gh release delete latest -y >/dev/null 2>&1 || true
gh release create latest "$OUT" --title "Latest build ($SHA)" --notes "$NOTES" --latest >/dev/null
echo "published $SHA"
