# CI

Builds, tests and the emulator run on GitHub Actions, on Blacksmith's runners. If its free minutes run out, set the
repository or organization variable `CI_RUNNER` to `ubuntu-latest` to move every job back to GitHub's runners.

| Job | What it does |
|---|---|
| **Check** | `scripts/ci.sh`: the scripts' own tests, then one Gradle run that builds the debug and instrumentation APKs, lints and runs the JVM tests. The run's page links the debug APK. |
| **Android 15 device tests** | Installs those same APKs on an emulator and runs `src/androidTest`. Nothing is compiled again. |
| **Preview** | Only for what was merged and passed: builds the shrunk preview and puts it on the releases page. |

- Changes that only touch documentation, `reference/` or the agent skills start nothing.
- Files that already passed are not checked again, so merging an up-to-date pull request goes straight to its preview.
  `scripts/ship.py test --force` runs everything from clean.
- The label `apk` on a pull request builds its shrunk preview on every push and links it in a comment.
- Shrinking (R8) takes the longest and is left to what gets installed: a preview, or a pull request with that label. Use
  the label when a change adds a library, reflection or native code, because that is what shrinking breaks.

## What is kept between runs

**Check** and **Release** each have a Blacksmith sticky disk with Gradle, its caches, the build folders, the SDK packages
the runner lacks and Robolectric's Android version. Only builds of merged code write to the release disk. To start over
with an empty one, change `-workspace-v1` or `-release-v1` in the workflows. The emulator is kept in the Actions cache
after its slow first boot, keyed by `scripts/ci-emulator.sh`.

APKs and reports go to the organization's store on Cloudflare through `scripts/artifacts.py`, never to GitHub's
artifacts, whose 500 MB the whole organization shares.

`scripts/ship.py`, `scripts/artifacts.py`, their tests and `.github/actions/setup` are the same files in sheaf, curiosity
and FAndroidTerminal. Don't change them here alone.
