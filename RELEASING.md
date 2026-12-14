# Releasing Showdown Lite

## Publishing a version

1. Bump `versionCode` and `versionName` in `app/build.gradle` (code = major×10000 + minor×100 + patch).
2. Add a `## X.Y.Z` section at the top of `CHANGELOG.md`.
3. Commit, then run `tools/publish_apk.sh`.

The script refuses to publish when:

- there are uncommitted changes,
- `versionCode` and `versionName` disagree, or the changelog has no section for the version,
- a unit test or lint fails,
- the built APK is not that version,
- the APK is signed with a different key from the one in `tools/signing-cert.sha256`.

It then publishes two GitHub releases:

- `vX.Y.Z`: this version's own release, with the APK, its SHA-256 and the changelog section. It is made once
  and never replaced, so every published version stays downloadable.
- `latest`: the rolling release the app's updater reads. It is edited in place (new file first, title last),
  so the app is never without an update source.

Every push to `main` also runs the tests, lint and a build on GitHub (`.github/workflows/check.yml`). That
build is signed with a throwaway key and is never published.

## The signing key

Android only installs an update over an app when both are signed with the same key. Every published build
of Showdown Lite is signed with one key, whose certificate fingerprint is in `tools/signing-cert.sha256`.

The key itself is not in this repository. `keystore.properties` (ignored by git) at the repository root
names it:

```properties
storeFile=/path/to/the.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

Without that file a release build is signed with the machine's Android debug key, and the publish script
will refuse it unless that happens to be the release key.

**Keep a copy of the keystore file somewhere other than the build machine.** It cannot be recreated.

### If the key is lost

No new build can update existing installs. The way through:

1. On the phone, with the last working build: More → Options → Back up everything to a file.
2. Make a new key, put its fingerprint in `tools/signing-cert.sha256`, publish.
3. Uninstall the old app, install the new build, then Options → Restore everything from a backup file.

Signing in again is needed afterwards: backups leave the sign-in out.

### Checking a download

```sh
sha256sum -c showdown-lite.apk.sha256
apksigner verify --print-certs showdown-lite.apk   # compare with tools/signing-cert.sha256
```
