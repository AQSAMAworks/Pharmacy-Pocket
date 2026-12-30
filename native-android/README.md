# Pharmacy Pocket Android

This is the canonical Pharmacy Pocket application: Kotlin + Jetpack Compose, offline-first SQLite storage, and native Android camera/barcode support.

## Android UI and Compose reference

For UI, Compose architecture, navigation, motion, theming, screen composition, or state-ownership work, read the pinned June reference before making significant changes:

- `../reference/june/README.md`
- `../reference/june/PATTERNS.md`
- `../reference/june/AGENTS.md`

June is a design and implementation reference only; production Pharmacy Pocket code remains under `native-android/`.

## Identity

- Production: `Pharmacy Pocket` — `com.aqsama.pharmacypocket`
- Preview: `Pharmacy Pocket Preview` — `com.aqsama.pharmacypocket.native`
- Debug/CI: `Pharmacy Pocket Dev` — `com.aqsama.pharmacypocket.debug`

The preview is an optimized release-style build signed with the repository's intentionally public preview-only key. It is a separate installable identity from production and can update earlier native previews in place. Debug builds remain the short-lived CI/development identity.

## Build

Requirements: JDK 17, Android SDK 37 and Build Tools 36.0.0. The wrapper brings Gradle.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew lintPreview assemblePreview
```

The plain `assemblePreview` command is suitable for a fresh install. To install a locally built preview **over an already published preview**, give it a `versionCode` greater than the one currently installed:

```sh
./gradlew lintPreview assemblePreview -PversionCode=<higher-version-code>
```

CI's version codes are the date and minute of the build, such as `261230412`.

`assembleRelease` makes an unsigned APK: the release key is only ever in the signing job of `release.yml`.

## Preview channel

What is merged and passes CI is published as Pharmacy Pocket Preview on the releases page. Production is published only when someone asks for a version.

## Data migration and backup compatibility

The production package preserves the original application ID and database path. On an accepted in-place Android upgrade, the native app upgrades the existing `SQLite/pharmacy-pocket.db` and migrates supported Expo preferences. Pharmacy Pocket JSON backup schemas from the previous applications remain importable.

The source code for the obsolete Expo application is no longer required for this compatibility and has been removed.

## Main capabilities

- Native Kotlin + Jetpack Compose UI
- Offline SQLite storage
- Arabic/English normalized search
- Categories, subcategories, favorites, sorting, and custom category colors
- Medicine notes, descriptions, barcode/QR data, and package photos
- Optional pack price, strip price, price if asked, purchase price, quantity, strips per pack, manufacturer, expiry and production dates, batch
- The day each list and medicine was added, and a dated history of price changes
- Purchase lists with the photos of the original invoice, and a text format an agent can write from those photos
- CameraX + ML Kit scanning
- Trash/restore flow
- JSON backup/import compatibility
- Light/dark/system themes and large-text mode

See `../docs/RELEASING.md` for preview and production release instructions.

## Spreadsheet lists

Open **☰ > Import a spreadsheet** to create a separate offline list from XLSX,
UTF-8 CSV (comma, semicolon or tab separated), or a Google Sheets document link.
Private Google Sheets can be exported to XLSX and imported using the file picker;
link imports require “Anyone with the link” viewing access and respect the link's
`gid` worksheet. These are local copies, not live synchronization.

Use the Rows, Columns and Preview tabs. Choose the worksheet, any header row by its
spreadsheet number, and the first/last data rows. Review suggested mappings, assign display
labels, and select up to six extra fields for cards. Map categories in order from
level 1 through level 4. Use **Custom field** to retain any other column, or **Skip
column** to omit it. Decimal prices and original text are preserved. Price mappings
accept nonnegative numbers with the selected **1,234.56** or **1.234,56** number
format, including Arabic numerals/separators; currency symbols should be kept in their own column. Review
errors before creating the list. Empty Name rows are counted and skipped; duplicate
names are retained as distinct entries.

Reopen **☰ > Import settings** for the selected list to change its name, row range,
column roles, labels and card fields. Imports retain a compressed local source table;
skipped columns remain recoverable. Earlier imports can be configured from their saved
fields, although previously skipped source columns cannot be recovered. Applying changes
preserves local field edits, favorites, codes and photos by source row ID. Excluded active
rows move to Trash; expanding the selection does not silently restore Trash or recreate
moved/permanently deleted rows. Settings and source tables are local to the installation;
JSON backups preserve medication fields but do not embed the spreadsheet source table.

Switch between **My medications** and imported lists from the side menu. Imported
items use the existing cards, favorites, sorting, normalized search, photo/code
capture, editor, details and Trash. The bottom bar filters categories and traditional subcategories. The sliders button opens sorting and text size.
The editor’s **Card fields** sheet contains fields omitted from the card.
The prepared search index stays in memory while visiting details, so returning to a
large unchanged list does not prepare it again. Switching lists releases that index.

From an imported medicine’s details, choose **Transfer**, select **Move**, then **My medications**. Set a common
name, your pharmacy price and a main-list category. Its main card shows the common name,
original name underneath (scientific name if the names match), and your chosen price.
All source fields/prices/currency, notes, photo, codes and favorite status remain in the
medicine's details and JSON backups. Source details stay separate from your editable
main-list price. Package-code conflicts block the move without changing either list;
a successful move places the original row in the source list's Trash.
Settings identify the selected list: categories, currency, JSON backups/imports and
Trash belong to that list; theme and text size are shared. Custom fields survive
editing, Trash/restore and JSON backup round trips. Restore an imported-list JSON
backup while that imported list is selected.

Limits: 32 MB source files, 128 MB expanded XLSX data, 64 worksheets, 100,000 rows
across the workbook, 128 columns and 2 million cells. A cell can contain up to 4,096
characters. XLSX formulas use stored values and are never executed. XML document
declarations (DTD) and custom entities are rejected. Interrupted creation is
reconciled on startup: committed lists are recovered and incomplete seeds discarded. Excel styling,
merged-cell expansion and date-format conversion are not imported.

To run the supplied workbook integration test without committing the source file:

```sh
PHARMACY_SPREADSHEET_FIXTURE=/path/to/products-price.xlsx ./gradlew testDebugUnitTest
```

## Custom card fields and imported actions

In any medicine editor, open **Card fields**. Add a label and value,
choose a color (or leave it empty for the theme color), and turn **Show on card** on
or off. Hold a field to drag it between **Above name**, **Below price**, and
**Card bottom**, or reorder it among the other fields. The editor lifts the dragged
field, highlights its target, and scrolls near the list edges. The field’s options menu and position chips provide alternatives to dragging. Save the medicine to persist the
layout. A live **Preview** shows the current arrangement while editing. Use the eye button to show or hide a field, tap its name/value to edit, and use the options menu for placement and accessible reordering. Source fields can also be edited and styled here; source price fields stay
separate from your own main-list price. Colors apply to cards; details use the theme
colors for long-form reading. Field order, color, and placement survive JSON backups,
Trash/restore, and import-settings updates for retained fields.

Categories use the traditional flat category/subcategory controls. Nested folders,
parent selection, and the five alternative browsers have been removed. Category
IDs, medicine assignments, and spreadsheet category fields remain intact; backups
from the earlier trial are read with the category definitions treated as flat.

The medicine editor starts with the name and price; add the optional discounted
price when needed. Save stays pinned, as does Edit on the detail screen. Photo/codes
and notes retain their existing expandable sections. Settings omit promotional and
implementation text while preserving backup/import confirmations.

In an imported medication’s details, open **Transfer**:

- **Copy** to My medications or another imported list. The source stays available.
- **Move** to either destination. The source goes to its list’s Trash and is not
  silently recreated when import settings change.
- **Merge** into an explicitly selected existing medication in My medications.
  Review the common name and both prices that will be retained. Original/scientific
  names, source prices, notes, description, extra fields, photo and package codes are
  brought in. The destination’s ID, category, favorite and date added stay unchanged.
  Existing personal custom fields are retained. Stock, strip price, dates and the other built-in facts
  the destination already has stay; stock counts are added together when the source moves to Trash. An imported photo replaces the
  destination photo when available; otherwise the existing photo stays. Source notes
  and description replace those destination fields, including empty values. The source
  stays in place by default; optionally move it to Trash after merging.

Code conflicts or more than 20 combined codes block the operation without modifying
records. Transfers use the existing attached-database transaction for medication,
photo and source-Trash writes. Original source price text and currency remain in
fields rather than becoming your editable main-list price.

## Purchase lists

**Purchases**, opened from the receipt icon above the medicines or from the side menu, holds supplier invoices apart from the medicine lists: a name, date, supplier, number, printed totals, a note, the original
photos and one row per item. The usual trip is: photograph the invoice, send the photos to an agent together with the instructions the app
writes, paste the reply under **Paste a list**, compare what the app flags with the paper, then **Add to a list**.

- **Checks.** Each row's quantity × price is compared with its total, and the rows with the printed total and units. A row marked not received
  is left out of stock and out of the sum.
- **Adding to a list.** Rows are matched to medicines by an earlier answer, by name, or left as a question. Cost, manufacturer, dates and strips are filled in;
  quantity is added to stock if wanted. Names and notes stay as they are, and a selling price changes only on a row where a new one is written.
  A purchase in another currency waits for a confirmation. **Undo** takes the whole step back.
- **A list of its own.** "New list", the first choice when adding, turns the invoice into a medicine list with its name, in the order of the paper. The list
  shows a link to the invoice and its photos, with **Set prices** and **Move all** beside it.
- **Set prices** goes through every medicine without a selling price, one after another with the keyboard open. It shows cost, profit and what the same
  medicine sells for in your other lists. An empty field skips; every price is saved as soon as it is confirmed.
- **A list that was deleted** leaves its rows marked on the purchase, which offers to add them again.
- **Storage.** `SQLite/purchases.db` and a photo folder of its own. Medicine JSON backups don't contain purchases; **Backup & restore > Purchase lists** writes a ZIP
  with every list and photo.

### Pocket text

Plain text with a `#pocket purchase` or `#pocket medicines` line, `key: value` lines, then a table separated by `|`. The app writes the
instructions for an agent itself (`PocketText.agentPrompt` and `medicinesPrompt`). Reading is forgiving: tabs, Markdown tables, chat around the
block, Arabic column titles and Arabic digits are accepted, unknown columns are kept, and anything that could not be read is reported.

```
#pocket medicines
name: Shelf A
currency: IQD
item | price | cost | qty | strips | strip price | company | expiry
Examplol 500 mg tab 2*10 | 1500 | 980.5 | 12 | 2 | 750 | Example Pharma | 2028-05
```

### Moving several medicines

**Select more** in a card's ⋮ menu, or **Select medicines** in Sort and display, then **Move or copy** or **Trash**. A medicine the other list already has is found
by package code or name and updated: new selling price (optional), purchase price, stock added, and the earlier expiry while older packs remain. Its name, category,
favourite and notes stay. Near names are asked about. All of them move or none do, the purchases they came from follow, and **Undo** takes it back.
**Move or copy all** in a list's ⋮ menu takes the whole list. Works from any single list to a manual list, not from *All my lists*.

## Prices and dates

- An empty strip price means the pack's share, rounded up; a written one wins. Nothing here is required, and an empty price never becomes zero.
- `medicines.price_log` keeps the last 60 changes of the pack, strip, asked and purchase prices. `MedicineDatabase` records them on every write, so no
  screen has to. Undo restores the log it had. History starts with the version that introduced it and travels in JSON backups under the optional key `priceLog`.
- `lists.created_at` is empty for lists made before it existed; the sidebar then shows the day their first medicine was added.

## Reading and themes

- A medicine card is a grid whose places never move: pack price, if asked, strip price; then purchase price, stock, expiry. An empty optional fact leaves its
  place empty. Long numbers, large text and a photo take two columns, then one.
- **Settings > Appearance** has six colour themes, the phone's wallpaper colours (Android 12 and later), light or dark, and a black background for dark.
  The choice is one for all lists. `ThemeContrastTest` holds every theme to 4.5:1 for anything that is read. Category, warning and danger colours don't change.
- Search also shows what the other lists have, under **In other lists**.

## Manual lists and selective backups

The side menu separates **My lists** (made by hand) from **Imported lists**. Use the
plus button beside My lists to create an empty named collection, and the
list’s options button to rename it. Existing medicines stay in My medications;
its database and production upgrade path are preserved. **All my lists**
combines their medicines for searching, favorites and sorting. Cards identify
the originating list and use its currency. Opening, editing or capturing media
from this view enters the owning list. Add asks which manual list should receive
the medicine. Categories and Trash remain scoped to each list.

**Transfer** is available in every medication’s details. Choose Copy, Move or
Merge, then a different destination list. Merge into a manual list requires a specific destination
medicine and preserves its name, selling prices, category, favorite, ID and date.
Moves retire the source to its Trash; code conflicts reject the transfer before
either medicine changes. Manual-to-manual copies retain subcategories, discounts
and custom fields. Purchase price is an optional decimal field in the manual
editor and has its own label on cards; it is independent of the selling discount.

Open **Backup & restore** from the sidebar or Settings. Select any combination
of lists, then use each row’s field icon to choose individual medicines. Search,
All matches and Clear affect the visible search results. **Everything** includes
all active collections, medicines, photos and category definitions. Android’s
document picker chooses the export filename and local or cloud storage location.

For import, open a JSON file, choose its lists and medicines, then choose where to
restore them: matching separate lists, a compatible existing list, or a new named
list. Merge updates matching IDs and leaves other medicines available. Replace
moves active medicines absent from the selection to Trash. A review dialog shows
the count, destination and replacement warning before applying changes. Omitted
photos/category definitions preserve existing data. List kinds remain distinct.
Multi-list imports validate existing destinations before writing; each list has
its own transaction. An unexpected storage failure reports how many lists finished.

The new JSON library envelope preserves list IDs, names, types, currency, fields,
photos, codes, categories and favorites. Earlier single-list JSON backups remain
importable. Trash, appearance preferences and original spreadsheet workbooks are
not part of the JSON backup. Restored imported lists remain separate and editable
as medicines; reimport the spreadsheet if its original mapping source is needed.
The overall file limit remains 128 MB; export fewer lists or omit photos if needed.
