# Building and releasing

`scripts/ship.py` does it, with Python 3.11 and a signed-in `gh`. The Actions tab starts the same workflows.

```sh
scripts/ship.py status                 # what is running and what was released
scripts/ship.py build --pr 12          # an installable preview of a pull request, downloaded to dist/
scripts/ship.py build                  # the same of main
scripts/ship.py release 3.0.0          # sign and publish a version of main
scripts/ship.py release minor --bundle # a later one, with an Android App Bundle
```

## The three apps

| App | Package | Made by |
|---|---|---|
| Pharmacy Pocket | `com.aqsama.pharmacypocket` | a release |
| Pharmacy Pocket Preview | `com.aqsama.pharmacypocket.native` | every merge, and any build that is no release |
| Pharmacy Pocket Dev | `com.aqsama.pharmacypocket.debug` | CI, and debug builds of your own |

Preview and Dev are signed with `native-android/signing/preview.jks`, which is public on purpose: any preview installs
over any other, also over the `native-preview-…` ones from before this repository moved.

The version code is the date and the minute of the build, so a later build always updates an earlier one, preview or
release. A preview also gets a page of its own on the releases page; the ten newest `preview-…` ones are kept, and older
releases of any other name are never touched.

## Before the first release

Nothing native was released yet. `v1.2.0` and `v2.5` were the Expo app, so ask for the first one by its number, `3.0.0`.
After it, `patch`, `minor`, `major` and `beta` count on by themselves.

**The key.** Android updates an installed app only when the new APK is signed with the same key. If the key that signed
the Expo production app still exists, reuse it. Compare the certificates first:

```sh
apksigner verify --print-certs legacy.apk
keytool -list -v -keystore legacy-release.jks -alias YOUR_ALIAS
```

If it is lost, a new key cannot update an installed Expo app: its users export a JSON backup, uninstall it, install the
new app and import the backup. Make a new key only then, and let `keytool` ask for the passwords:

```sh
keytool -genkeypair -v -keystore pharmacy-pocket-release.jks -alias pharmacy-pocket \
  -keyalg RSA -keysize 4096 -validity 10000
```

Keep it outside the repository, with a copy off this computer.

1. Add the repository secrets `ANDROID_KEYSTORE_BASE64` (`base64 -w0 pharmacy-pocket-release.jks`),
   `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.
2. Put the certificate's SHA-256, in small letters without colons, into `ship.toml` as `certificate`. It is public.

A release is refused without the certificate, before anything is built, and when the APK is signed with any other key.

## What a release does

1. **Build** runs in a job that never sees the key, and makes an unsigned APK.
2. **Sign** runs apart from it, signs, and refuses an APK that is debuggable or not the app, version and code it should be.
3. **Publish** uploads the files with their `SHA256SUMS` as a draft, and makes it public once everything is up.

Only commits on `main` are released, and a version is never replaced.
