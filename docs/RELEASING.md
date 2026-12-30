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

## The first release

`v1.2.0` and `v2.5` were the Expo app, so the first native release is asked for by its number, `3.0.0`. After it,
`patch`, `minor`, `major` and `beta` count on by themselves.

## The release key

Android updates an installed app only when the new APK is signed with a key it trusts, so **losing this key ends updates
for everyone**. It is kept in three places, and never in the repository:

- the repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
  `ANDROID_KEY_PASSWORD`, which only the signing job of a release is handed;
- the same four names in Doppler, `pharmacy-pocket/dev`, from where they can be read back;
- `~/pharmacy-pocket-key` on the owner's computer.

`certificate` in `ship.toml` is its public SHA-256. A release is refused when the APK is signed with any other key.

**The key before it.** The Expo app was signed with the debug key of React Native's template, which is public.
`native-android/signing/lineage` is that key's statement that the release key follows it, and holds no secret. It is
signed into every release, so that one updates an installed `v1.2.0` or `v2.5` in place and finds its data. The old key
keeps two rights, its installed data and its permissions: both apps declare the same permission of androidx, and Android
refuses the update without the second. Nothing signed with it can update a phone that has a native release. Until then such a phone
trusts anyone's APK, which is a reason to update it. Keep the lineage for as long as an Expo app may still be installed.

```sh
apksigner lineage --in native-android/signing/lineage --print-certs -v
```

Preview is another app, so its data moves to the release by export and import.

## What a release does

1. **Build** runs in a job that never sees the key, and makes an unsigned APK.
2. **Sign** runs apart from it, signs, and refuses an APK that is debuggable or not the app, version and code it should be.
3. **Publish** uploads the files with their `SHA256SUMS` as a draft, and makes it public once everything is up.

Only commits on `main` are released, and a version is never replaced.
