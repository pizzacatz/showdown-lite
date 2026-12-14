#!/bin/bash
# Build the release APK and publish it twice: as its own release (vX.Y.Z, kept for good) and on the rolling
# "latest" release the app's updater reads. See RELEASING.md.
set -euo pipefail
cd "$(dirname "$0")/.."
# Publish only what is committed, with version numbers that agree, and only if the tests and lint pass.
if ! git diff --quiet HEAD; then echo "uncommitted changes: commit first" >&2; exit 1; fi
VER=$(sed -n "s/.*versionName = '\(.*\)'.*/\1/p" app/build.gradle)
CODE=$(sed -n "s/.*versionCode = \([0-9]*\).*/\1/p" app/build.gradle)
IFS=. read -r MA MI PA <<<"$VER"
if [ "$CODE" != "$((10#$MA * 10000 + 10#$MI * 100 + 10#$PA))" ]; then echo "versionCode $CODE doesn't match versionName $VER" >&2; exit 1; fi
if ! grep -q "^## $VER\$" CHANGELOG.md; then echo "CHANGELOG.md has no section for $VER" >&2; exit 1; fi
./gradlew -q testDebugUnitTest lintDebug assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
OUT=app/build/showdown-lite.apk
cp "$APK" "$OUT"

# The APK must be the version just checked and signed with the key every earlier build used: a phone
# refuses an update signed with any other key.
BT=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/* | sort -V | tail -1)
BADGING=$("$BT/aapt2" dump badging "$OUT" | sed -n 1p)
case "$BADGING" in *"versionCode='$CODE'"*"versionName='$VER'"*) ;; *) echo "the APK is not $VER ($CODE): $BADGING" >&2; exit 1;; esac
WANT=$(tr -d ' \n' < tools/signing-cert.sha256)
GOT=$("$BT/apksigner" verify --print-certs "$OUT" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
if [ "$GOT" != "$WANT" ]; then
  echo "WRONG SIGNING KEY: the APK is signed with $GOT, published builds use $WANT. Not publishing (see RELEASING.md)." >&2; exit 1
fi

SHA=$(git rev-parse --short HEAD)
SUM=$(sha256sum "$OUT" | cut -d' ' -f1)
echo "$SUM  showdown-lite.apk" > "$OUT.sha256"
# The release notes are this version's section of the changelog.
NOTES=app/build/release-notes.md
{
  awk -v v="## $VER" '$0==v{on=1; next} on && /^## /{exit} on' CHANGELOG.md
  printf '\n---\nBuild of %s (%s). Download `showdown-lite.apk` and open it on your phone to install or update.\n\nSHA-256: `%s`\n' "$SHA" "$(date -u +%Y-%m-%dT%H:%MZ)" "$SUM"
} > "$NOTES"

# 1. This version's own release: made once and never replaced, so older builds stay downloadable.
if ! git rev-parse -q --verify "refs/tags/v$VER" >/dev/null; then git tag "v$VER" HEAD; fi
git push -q origin "v$VER"
if gh release view "v$VER" >/dev/null 2>&1; then
  echo "v$VER is already released: leaving it as it is"
else
  gh release create "v$VER" "$OUT" "$OUT.sha256" --title "Showdown Lite $VER" --notes-file "$NOTES" --latest=false >/dev/null
fi

# 2. The rolling release the updater reads. It is edited in place, so the app always has an update source:
#    the new file goes up first, and the title (which carries the version the app compares) changes last.
git tag -f latest HEAD >/dev/null
git push -q -f origin latest
if gh release view latest >/dev/null 2>&1; then
  for try in 1 2 3 4; do
    if gh release upload latest "$OUT" "$OUT.sha256" --clobber >/dev/null \
       && gh release edit latest --title "Showdown Lite $VER ($SHA)" --notes-file "$NOTES" --latest >/dev/null; then break; fi
    if [ "$try" = 4 ]; then echo "COULD NOT UPDATE THE latest RELEASE: run this script again" >&2; exit 1; fi
    sleep $((try * 5))
  done
else
  gh release create latest "$OUT" "$OUT.sha256" --title "Showdown Lite $VER ($SHA)" --notes-file "$NOTES" --latest >/dev/null
fi
echo "published $SHA"
