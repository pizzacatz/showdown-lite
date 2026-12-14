#!/bin/bash
# Build the release APK and attach it to the rolling "latest" GitHub Release
# (tag moved to the current commit, asset replaced).
set -euo pipefail
cd "$(dirname "$0")/.."
# Publish only what is committed, with version numbers that agree, and only if the tests and lint pass.
if ! git diff --quiet HEAD; then echo "uncommitted changes: commit first" >&2; exit 1; fi
VER=$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" app/build.gradle)
CODE=$(sed -n "s/.*versionCode \([0-9]*\).*/\1/p" app/build.gradle)
IFS=. read -r MA MI PA <<<"$VER"
if [ "$CODE" != "$((10#$MA * 10000 + 10#$MI * 100 + 10#$PA))" ]; then echo "versionCode $CODE doesn't match versionName $VER" >&2; exit 1; fi
if ! grep -q "^## $VER\$" CHANGELOG.md; then echo "CHANGELOG.md has no section for $VER" >&2; exit 1; fi
./gradlew -q testDebugUnitTest lintDebug assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
OUT=app/build/showdown-lite.apk
cp "$APK" "$OUT"
SHA=$(git rev-parse --short HEAD)
NOTES="Showdown Lite $VER, build of $SHA ($(date -u +%Y-%m-%dT%H:%MZ)). Download showdown-lite.apk and open it on your phone to install/update."
git tag -f latest HEAD >/dev/null
git push -q -f origin latest
# Tag the version once (vX.Y.Z); the rolling "latest" tag always moves.
if ! git rev-parse -q --verify "refs/tags/v$VER" >/dev/null; then
  git tag "v$VER" HEAD && git push -q origin "v$VER"
fi
# Recreate the release (rather than editing it) so GitHub's "published" date is this build's.
gh release delete latest -y >/dev/null 2>&1 || true
# The app's updater reads this release, so between the delete and the create there is none: keep trying.
for try in 1 2 3 4; do
  if gh release create latest "$OUT" --title "Showdown Lite $VER ($SHA)" --notes "$NOTES" --latest >/dev/null; then break; fi
  if [ "$try" = 4 ]; then echo "COULD NOT CREATE THE RELEASE: the app has no update source until this script succeeds" >&2; exit 1; fi
  sleep $((try * 5))
done
echo "published $SHA"
