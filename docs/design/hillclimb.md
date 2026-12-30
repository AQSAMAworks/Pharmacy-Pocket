# UI hillclimb profile

Read by the `ui-hillclimb` skill: how to capture, check and preview this app.

Pharmacy Pocket is a single-activity native Android app in `native-android/`: Kotlin, Jetpack Compose, Material 3, one Gradle module, `minSdk` 29. Storage is SQLite behind `PharmacyRepository`; the UI is in `ui/`, themed by `PharmacyPocketTheme`.

- **Where to build:** GitHub Actions or a cloud session with the Android SDK, never the owner's laptop.
- **Capture harness:** the Robolectric layout tests in `app/src/test/java/com/aqsama/pharmacypocket/ui/` write PNGs when `PHARMACY_SCREENSHOTS_DIR` names a folder, and skip it otherwise. From `native-android/`: `PHARMACY_SCREENSHOTS_DIR="$PWD/build/hillclimb/round-N" ./gradlew :app:testDebugUnitTest --tests '*LayoutTest' --tests '*AppScreensCaptureTest' --tests '*SellingPriceDialogTest' --rerun`. `AppScreensCaptureTest` runs the whole app on an invented shelf (home, search, detail, editor, actions, sidebar, purchases, paste, apply, dark, and 320dp right-to-left at 1.5 text); `saveTopWindow` also captures sheets and dialogs. The others cover the sidebar, custom fields, sorting, details, transfers, import mapping and export, not every screen or state, and mostly in light. Still missing: camera, Trash, 840dp, and font scale 2.0. CI does not set the folder, so it keeps no captures.
- **Required variants:** widths 320dp, 360×800dp and 840dp; light and dark; left-to-right and right-to-left; font scale 1.0 and 1.3, and 2.0 for cards, details and the editor.
- **Language:** the interface is English only, with its words written in the Kotlin files. Medicine names, categories and notes are often Arabic, so captures need Arabic and mixed names. The right-to-left tests mirror the English layout; they don't show a translation.
- **Data:** invented medicines only, at the volume of a real list (hundreds, long names, missing prices, several currencies, photos).
- **Fast per-round checks:** `scripts/ci.sh`, or push and let CI run it.
- **Release check:** the label `apk` on the pull request, which builds the shrunk preview and links it.
- **Navigation & Back:** Back closes an open sheet or dialog first, then goes back through the app's own stack (`PharmacyApp.kt`). It is held while a backup or a save is running. On the home screen Back first clears the search and filters, then leaves. A screen that opened another list returns to the list it came from.
- **Input:** the price fields open the numeric keyboard focused (`EmptySellingPriceDeviceTest` checks it on an emulator); Save and Edit stay pinned and above the keyboard; touch targets ≥ 48dp; prices, codes and dates keep their order inside Arabic text.
- **Dialogs:** use `PocketDialog`, not `AlertDialog`. A dialog with the platform's default width is measured at two widths on every pass, and a text field inside it then redraws without end.
- **Data boundaries:** backup and database formats stay readable, as `native-android/README.md` describes. An empty price stays empty and never becomes zero. Trash, merges and Replace keep their warnings.
- **Reference:** June, by the rules in `reference/june/`. Take its structure and motion, not its look.
- **Preview & delivery:** the preview APK's link and a short list of what to try on a phone.
