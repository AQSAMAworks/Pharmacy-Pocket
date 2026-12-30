package com.aqsama.pharmacypocket.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqsama.pharmacypocket.data.*
import org.json.JSONArray
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L

@Composable
internal fun MedicineEditorScreen(
    snapshot: AppSnapshot,
    medicineId: String?,
    initialCategory: String?,
    busy: Boolean,
    onBack: () -> Unit,
    onManageCategories: () -> Unit,
    onSave: (Medicine) -> Unit,
    onMoveToTrash: (Medicine) -> Unit,
    loadPhoto: suspend (String) -> ByteArray?,
    initialCapture: String? = null,
    media: MedicineMedia,
    importedTemplate: List<ImportedField>? = null,
    initialName: String? = null,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existing = remember(snapshot.items, medicineId) { snapshot.items.firstOrNull { it.id == medicineId } }
    val imported = existing?.imported == true || importedTemplate != null
    var fieldsJson by rememberSaveable(medicineId) { mutableStateOf(fieldsToJson(existing?.importedFields ?: importedTemplate.orEmpty()).toString()) }
    val importedFields = remember(fieldsJson) { fieldsFromJson(JSONArray(fieldsJson)) }
    val fallbackCategory = initialCategory
        ?.takeIf { candidate -> candidate != "all" && snapshot.categories.any { it.id == candidate } }
        ?: snapshot.categories.firstOrNull { it.id != "all" }?.id
        ?: "syrups"

    /** What the name says it is. Half a word may say something else, so the guess is made anew with every letter. */
    fun categoryOf(name: String) = categoryFromName(name).takeIf { guess -> guess != "boxes" && snapshot.categories.any { it.id == guess } } ?: fallbackCategory

    val editorMedicineId = rememberSaveable(medicineId) { medicineId ?: "med-${UUID.randomUUID()}" }
    val editorCreatedAt = rememberSaveable(medicineId) { existing?.createdAt ?: System.currentTimeMillis() }
    var name by rememberSaveable(medicineId) { mutableStateOf(existing?.name ?: initialName.orEmpty()) }
    var category by rememberSaveable(medicineId) { mutableStateOf(existing?.category ?: if (initialCategory == null || initialCategory == "all") categoryOf(initialName.orEmpty()) else fallbackCategory) }
    // Until a category is chosen, a new medicine takes the one its name speaks of.
    var categoryChosen by rememberSaveable(medicineId) { mutableStateOf(medicineId != null || initialCategory != null && initialCategory != "all") }
    fun rename(next: String) {
        name = next
        if (!categoryChosen) category = categoryOf(next)
    }
    val nameFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { if (medicineId == null && initialCapture == null && name.isEmpty()) runCatching { nameFocus.requestFocus() } }
    var subcategory by rememberSaveable(medicineId) { mutableStateOf(subcategoryLabel(existing?.subcategory)) }
    var official by rememberSaveable(medicineId) { mutableStateOf(existing?.official?.toString() ?: "") }
    var discounted by rememberSaveable(medicineId) { mutableStateOf(existing?.discounted?.toString() ?: "") }
    var discountExpanded by rememberSaveable(medicineId) { mutableStateOf(existing?.discounted != null) }
    var note by rememberSaveable(medicineId) { mutableStateOf(existing?.note ?: "") }
    var description by rememberSaveable(medicineId) { mutableStateOf(existing?.description ?: "") }
    val codes = media.codes
    var codeDraft by rememberSaveable(medicineId) { mutableStateOf("") }
    var codeKind by rememberSaveable(medicineId) { mutableStateOf(CodeKind.BARCODE) }
    var savedPhoto by remember(medicineId) { mutableStateOf<ByteArray?>(null) }
    val draftPhoto = media.preview
    val draftPhotoPath = media.photoPath
    val draftLoading = draftPhotoPath != null && draftPhoto == null && media.error == null
    val photoProcessing = media.locked
    val removePhoto = media.removePhoto
    val gallerySource = media.cropSource?.let(::File)
    var initialCaptureStarted by rememberSaveable { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var galleryCropError by remember(media.cropSource) { mutableStateOf<String?>(null) }
    var galleryCropBusy by remember(media.cropSource) { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    var mediaExpanded by rememberSaveable(medicineId) { mutableStateOf(media.photoPath != null || existing?.hasPhoto == true || (medicineId == null && media.codes.isNotEmpty())) }
    var detailsExpanded by rememberSaveable(medicineId) { mutableStateOf(false) }
    var manualCodeExpanded by rememberSaveable(medicineId) { mutableStateOf(false) }
    var revealPhotoAfterLoad by remember { mutableStateOf(false) }
    val photoBringIntoViewRequester = remember { BringIntoViewRequester() }

    LaunchedEffect(existing?.id, existing?.hasPhoto) {
        savedPhoto = if (existing?.hasPhoto == true) loadPhoto(existing.id) else null
    }
    LaunchedEffect(media, draftPhotoPath) { media.restorePreview() }
    LaunchedEffect(draftPhoto, mediaExpanded, revealPhotoAfterLoad) {
        if (draftPhoto != null && mediaExpanded && revealPhotoAfterLoad) {
            photoBringIntoViewRequester.bringIntoView()
            revealPhotoAfterLoad = false
        }
    }

    fun acceptPhoto(uri: Uri) {
        scope.launch {
            try {
                // Copy the picker result while its URI grant is available. The shared
                // crop component then submits the same final JPEG as the camera.
                media.pickPhoto(context, uri)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                validationError = error.message ?: "Could not open this photo."
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) acceptPhoto(uri)
    }
    fun launchGallery() {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun openCamera() { media.openCamera() }
    LaunchedEffect(initialCapture) {
        if (!initialCaptureStarted) {
            initialCaptureStarted = true
            when (initialCapture) {
                "barcode", "sticker", "photo" -> openCamera()
                "gallery" -> launchGallery()
            }
        }
    }

    fun proposeCode(value: String, kind: CodeKind, label: String = ""): MediaSaveResult {
        if (busy || media.locked) return MediaSaveResult(false, "Finish the current media operation first")
        val proposed = runCatching { validateCodes(listOf(MedicineCode(kind, value, label))).single() }
            .getOrElse { validationError = it.message; return MediaSaveResult(false, it.message ?: "Invalid code") }
        val owner = snapshot.items.firstOrNull { it.id != existing?.id && it.codes.any { code -> code.value == proposed.value } }
        return when {
            codes.any { it.value == proposed.value } -> MediaSaveResult(true, "Code already added")
            codes.size >= 20 -> MediaSaveResult(false, "A medicine can have up to 20 codes")
            owner != null -> MediaSaveResult(false, "This code belongs to ${owner.name}")
            else -> {
                media.updateCodes(media.codes + proposed)
                codeDraft = ""
                MediaSaveResult(true, "Added ${if (kind == CodeKind.BARCODE) "barcode" else "QR"} to medicine draft")
            }
        }
    }

    val existingSubcategories = remember(snapshot.items, category) {
        listSubcategories(buildSearchIndex(snapshot.items), category)
    }

    fun submit() {
        val officialNumber = if (imported) existing?.official else loosePrice(official)
        val discountedNumber = if (imported) null else loosePrice(discounted)
        val discountWasInvalid = !imported && discounted.trim().isNotEmpty() && discountedNumber == null
        if (
            name.trim().isEmpty() ||
            (!imported && official.isNotBlank() && officialNumber == null) ||
            (officialNumber != null && officialNumber !in 0..MAX_SAFE_INTEGER) ||
            discountWasInvalid ||
            (discountedNumber != null && discountedNumber !in 0..MAX_SAFE_INTEGER)
        ) {
            Haptics.reject(view)
            validationError = if (name.isBlank()) "Give this medicine a name." else "Selling prices are whole numbers in ${snapshot.currency}."
            return
        }
        if (!imported) factProblem(importedFields)?.let { Haptics.reject(view); validationError = it; return }
        Haptics.action(view)
        val draft = Medicine(
                id = editorMedicineId,
                name = name.trim(),
                category = category,
                subcategory = subcategoryLabel(subcategory),
                official = officialNumber,
                discounted = discountedNumber,
                note = note.trim(),
                description = description.trim(),
                revision = existing?.revision ?: 0,
                favorite = existing?.favorite ?: false,
                createdAt = editorCreatedAt,
                codes = codes,
                imported = imported,
                importedFields = if (imported) importedFields else tidyFacts(importedFields),
            )
        try { onSave(syncImportedFields(draft)) } catch (error: IllegalArgumentException) {
            validationError = error.message ?: "Check the mapped prices."
        }
    }

    val dirty = name != existing?.name.orEmpty() || note != existing?.note.orEmpty() || description != existing?.description.orEmpty() ||
        official != existing?.official?.toString().orEmpty() || discounted != existing?.discounted?.toString().orEmpty() ||
        (existing != null && (category != existing.category || subcategory != subcategoryLabel(existing.subcategory))) ||
        importedFields != (existing?.importedFields ?: importedTemplate.orEmpty()) || codes != existing?.codes.orEmpty() || draftPhotoPath != null || removePhoto
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    fun leave() { if (dirty && !busy) confirmDiscard = true else onBack() }
    androidx.activity.compose.BackHandler(dirty && !busy) { confirmDiscard = true }
    if (confirmDiscard) PocketDialog(onDismissRequest = { confirmDiscard = false }, title = { Text("Leave without saving?") }, text = { Text(if (existing == null) "This medicine is not saved yet." else "Your changes to “${existing.name}” are not saved.") },
        dismissButton = { TextButton(onClick = { confirmDiscard = false; onBack() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        confirmButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } })

    Scaffold(
        topBar = { ScreenTopBar(if (existing == null) "Add medicine" else "Edit medicine", ::leave) {
            if (existing != null) Box {
                IconButton(onClick = { actionsOpen = true }, enabled = !busy) { AppIcon(AppSymbol.MORE, "Medicine actions") }
                DropdownMenu(actionsOpen, { actionsOpen = false }) { DropdownMenuItem({ Text("Move to Trash") }, leadingIcon = { AppIcon(AppSymbol.TRASH) }, onClick = { actionsOpen = false; confirmTrash = true }) }
            }
        } },
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
                Button(
                    enabled = !busy && !photoProcessing && !draftLoading && (draftPhotoPath == null || draftPhoto != null),
                    onClick = ::submit,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp).heightIn(min = 54.dp),
                    shape = RoundedCornerShape(15.dp),
                ) { Text(if (busy) "Saving…" else "Save medicine", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold) }
            }
        },
    ) { padding ->
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(
                    Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Field("Medicine / brand", name, ::rename, modifier = Modifier.focusRequester(nameFocus))

                    if (!imported) {
                        val stripField = importedFields.factField(ImportField.STRIP_PRICE)?.value.orEmpty()
                        val packs = loosePrice(importedFields.factField(ImportField.STRIPS)?.value.orEmpty())?.takeIf { it > 1 }
                        // Left empty, a strip costs its share of the pack; the grey number says how much that is.
                        val share = loosePrice(official)?.let { price -> packs?.let { formatPrice((price + it - 1) / it) } }
                        EditorGroup("Selling price · ${snapshot.currency}") {
                            Pair2({ FormField("Pack price", official, { official = it }, error = wholeError(official), keyboard = KeyboardType.Number, placeholder = "Optional") },
                                { FormField("Strip price", stripField, { fieldsJson = fieldsToJson(importedFields.withFact(ImportField.STRIP_PRICE, it.take(40), typed = true)).toString() }, error = wholeError(stripField), keyboard = KeyboardType.Number, placeholder = share ?: "Optional") })
                            if (stripField.isBlank() && share != null) Text("A strip is $share, its share of the pack. Write another price to change it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (discountExpanded) FormField("If asked", discounted, { discounted = it }, suffix = snapshot.currency, error = wholeError(discounted), keyboard = KeyboardType.Number, placeholder = "Optional",
                            hint = if ((loosePrice(discounted) ?: 0) > (loosePrice(official) ?: Long.MAX_VALUE)) "Higher than the pack price" else null)
                        else TextButton(onClick = { discountExpanded = true }) { AppIcon(AppSymbol.ADD); Spacer(Modifier.size(8.dp)); Text("Add a price if asked") }
                    }

                    if (!imported) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Category", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { Haptics.action(view); onManageCategories() }) { AppIcon(AppSymbol.EDIT, "Manage categories") }
                            }
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                snapshot.categories.filter { it.id != "all" }.forEach { item ->
                                    SoftChip(
                                        label = item.arabic,
                                        selected = category == item.id,
                                        accent = categoryColor(item.color),
                                        onClick = {
                                            Haptics.selection(view)
                                            category = item.id; categoryChosen = true
                                        },
                                    )
                                }
                            }
                        }

                        Field("Subcategory", subcategory, { subcategory = it })
                        if (existingSubcategories.any { it.label != subcategory }) {
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    existingSubcategories.forEach { option ->
                                        SoftChip(
                                            label = option.label,
                                            selected = subcategoryKey(subcategory) == option.key,
                                            onClick = {
                                                Haptics.selection(view)
                                                subcategory = option.label
                                            },
                                        )
                                    }
                                }
                            }
                        }


                    }

                    if (!imported) {
                        fun value(field: ImportField) = importedFields.factField(field)?.value.orEmpty()
                        fun change(field: ImportField, text: String) { fieldsJson = fieldsToJson(importedFields.withFact(field, text.take(500), typed = true)).toString() }
                        val strips = loosePrice(value(ImportField.STRIPS))
                        val guess = if (strips == null) stripsFromName(name) else null
                        EditorGroup("Stock and cost") {
                            Pair2({ FormField("Purchase price", value(ImportField.WHOLESALE_PRICE), { change(ImportField.WHOLESALE_PRICE, it) }, error = costError(importedFields), keyboard = KeyboardType.Decimal) },
                                { FormField("Quantity", value(ImportField.QUANTITY), { change(ImportField.QUANTITY, it) }, error = wholeError(value(ImportField.QUANTITY)), keyboard = KeyboardType.Number) })
                            Pair2({ FormField("Strips per pack", value(ImportField.STRIPS), { change(ImportField.STRIPS, it) }, error = wholeError(value(ImportField.STRIPS)), keyboard = KeyboardType.Number, placeholder = guess?.toString()) },
                                { FormField("Expiry date", value(ImportField.EXPIRY), { change(ImportField.EXPIRY, it) }, error = monthError(value(ImportField.EXPIRY)), keyboard = KeyboardType.Phone, placeholder = "2028-05") })
                            when {
                                guess != null -> TextButton(onClick = { change(ImportField.STRIPS, guess.toString()) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("The name says $guess strips. Use it") }
                            }
                        }
                        EditorGroup("Product") {
                            FormField("Manufacturer", value(ImportField.MANUFACTURER), { change(ImportField.MANUFACTURER, it) })
                            Pair2({ FormField("Production date", value(ImportField.PRODUCED), { change(ImportField.PRODUCED, it) }, error = monthError(value(ImportField.PRODUCED)), keyboard = KeyboardType.Phone, placeholder = "2026-05") },
                                { FormField("Batch number", value(ImportField.BATCH), { change(ImportField.BATCH, it) }) })
                        }
                    }

                    CustomFieldsDesigner(importedFields, previewName = name, previewPrice = if (imported) null else loosePrice(official)?.let { "${formatPrice(it)} ${snapshot.currency}" }) { fields -> fieldsJson = fieldsToJson(fields).toString() }

                    EditorSectionButton(
                        icon = AppSymbol.CAMERA,
                        title = "Photo & codes",
                        summary = buildString {
                            append("${codes.size} code")
                            if (codes.size != 1) append("s")
                            append(" · ")
                            append(if (draftPhoto != null || (!removePhoto && existing?.hasPhoto == true)) "Photo added" else "No photo")
                        },
                        expanded = mediaExpanded,
                        onClick = { mediaExpanded = !mediaExpanded },
                    )

                    if (mediaExpanded) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        enabled = !busy && !photoProcessing,
                                        onClick = ::openCamera,
                                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                        shape = RoundedCornerShape(16.dp),
                                    ) { AppIcon(AppSymbol.CAMERA); Spacer(Modifier.size(8.dp)); Text("Camera", fontWeight = FontWeight.Bold) }

                                    OutlinedButton(
                                        enabled = !busy && !photoProcessing,
                                        onClick = { launchGallery() },
                                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                        shape = RoundedCornerShape(16.dp),
                                    ) { Text("Gallery", fontWeight = FontWeight.Bold) }
                                }

                                Text(
                                    "QR sticker data is kept exactly as scanned; price stays manual.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                )

                                if (codes.isEmpty()) {
                                    Text(
                                        "No saved codes yet.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 13.sp,
                                    )
                                } else {
                                    codes.forEach { code ->
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        when (code.kind) {
                                                            CodeKind.PRICE_STICKER_QR -> "Sticker QR"
                                                            CodeKind.QR -> "QR"
                                                            CodeKind.BARCODE -> "Barcode"
                                                        },
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                    Text(
                                                        code.value,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        fontSize = 13.sp,
                                                    )
                                                    if (code.label.isNotBlank()) {
                                                        Text(
                                                            code.label,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            fontSize = 12.sp,
                                                        )
                                                    }
                                                }
                                                TextButton(enabled = !busy && !media.locked, onClick = { media.updateCodes(media.codes.filterNot { it == code }) }) {
                                                    Text("Remove")
                                                }
                                            }
                                        }
                                    }
                                }

                                TextButton(
                                    onClick = { manualCodeExpanded = !manualCodeExpanded },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (manualCodeExpanded) "Hide manual entry" else "Enter a code manually")
                                }

                                if (manualCodeExpanded) {
                                    Field("Code", codeDraft, { codeDraft = it })
                                    Row(
                                        Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        SoftChip(
                                            label = "Barcode",
                                            selected = codeKind == CodeKind.BARCODE,
                                            onClick = { codeKind = CodeKind.BARCODE },
                                        )
                                        SoftChip(
                                            label = "Sticker QR",
                                            selected = codeKind == CodeKind.PRICE_STICKER_QR,
                                            onClick = { codeKind = CodeKind.PRICE_STICKER_QR },
                                        )
                                        SoftChip(
                                            label = "QR",
                                            selected = codeKind == CodeKind.QR,
                                            onClick = { codeKind = CodeKind.QR },
                                        )
                                    }
                                    Button(
                                        onClick = { proposeCode(codeDraft, codeKind) },
                                        enabled = codeDraft.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                        shape = RoundedCornerShape(15.dp),
                                    ) { Text("Add code", fontWeight = FontWeight.Bold) }
                                }

                                (draftPhoto ?: if (removePhoto) null else savedPhoto)?.let { bytes ->
                                    val bitmap = remember(bytes) {
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    }
                                    bitmap?.let {
                                        Image(
                                            it,
                                            contentDescription = "Medicine photo",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 220.dp)
                                                .bringIntoViewRequester(photoBringIntoViewRequester),
                                            contentScale = ContentScale.Fit,
                                        )
                                    }
                                    TextButton(
                                        enabled = !busy,
                                        onClick = {
                                            media.remove()
                                        },
                                    ) { Text("Remove photo") }
                                }

                                if (draftPhotoPath != null && draftPhoto == null && !draftLoading) {
                                    Text(
                                        "Photo preview could not be loaded. Choose the photo again.",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    TextButton(
                                        enabled = !busy,
                                        onClick = {
                                            media.discardUnavailableDraft()
                                        },
                                    ) { Text("Discard unavailable draft") }
                                }

                            }
                        }
                    }

                    EditorSectionButton(
                        icon = AppSymbol.NOTES,
                        title = "Notes & description",
                        summary = if (note.isNotBlank() || description.isNotBlank()) "Notes added" else "Optional",
                        expanded = detailsExpanded,
                        onClick = { detailsExpanded = !detailsExpanded },
                    )

                    if (detailsExpanded) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Field("Supplied note", note, { note = it }, minLines = 3)
                                Field(
                                    "Description",
                                    description,
                                    { description = it },
                                    minLines = 5,
                                    placeholder = "Details shown on the medicine page",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    validationError?.let { error ->
        PocketDialog(
            onDismissRequest = { validationError = null },
            title = { Text("Check the details") },
            text = { Text(error) },
            confirmButton = { TextButton(onClick = { validationError = null }) { Text("OK") } },
        )
    }

    media.captureState?.let { captureState -> MedicineCameraScreen(
        state = captureState,
        title = existing?.name ?: "New medicine",
        existingCodes = codes.mapTo(mutableSetOf()) { it.value },
        onCode = { code, acknowledge -> acknowledge(proposeCode(code.value, code.kind, code.label)) },
        onPhoto = { bytes, acknowledge ->
            scope.launch {
                try {
                    media.acceptPhoto(context, bytes)
                    revealPhotoAfterLoad = true
                    mediaExpanded = true
                    acknowledge(MediaSaveResult(true, "Added photo to medicine draft"))
                    media.closeCamera()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    acknowledge(MediaSaveResult(false, error.message ?: "Could not save photo"))
                }
            }
        },
        onDismiss = media::closeCamera,
    ) }

    gallerySource?.let { source ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { if (!media.processing && !galleryCropBusy) media.cancelCrop() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                MedicinePhotoCrop(
                    file = source,
                    saving = media.processing,
                    statusMessage = galleryCropError,
                    onCancel = { if (!media.processing && !galleryCropBusy) media.cancelCrop() },
                    onProcessingChanged = { galleryCropBusy = it },
                    onAccept = { bytes ->
                        scope.launch {
                            try {
                                media.acceptPhoto(context, bytes)
                                mediaExpanded = true
                                revealPhotoAfterLoad = true
                                galleryCropError = null
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                galleryCropError = error.message ?: "Could not save photo"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (confirmTrash && existing != null) {
        PocketDialog(
            onDismissRequest = { if (!busy) confirmTrash = false },
            title = { Text("Move “${existing.name}” to Trash?") },
            text = { Text("You can restore it later from Settings > Trash.") },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { confirmTrash = false },
                ) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        confirmTrash = false
                        onMoveToTrash(existing)
                    },
                ) {
                    Text(
                        "Move to Trash",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
    }
}

private fun costError(fields: List<ImportedField>): String? = fields.factField(ImportField.WHOLESALE_PRICE)?.takeIf { it.value.isNotBlank() }?.let { field ->
    if (runCatching { spreadsheetPrice(field.value, field.priceFormat) }.isSuccess) null else amountError(field.value)
}

/** The first fact that can't be understood, named so it can be found. */
private fun factProblem(fields: List<ImportedField>): String? {
    if (costError(fields) != null) return "The purchase price is not a number."
    fun value(field: ImportField) = fields.factField(field)?.value.orEmpty()
    listOf(ImportField.QUANTITY, ImportField.STRIPS, ImportField.STRIP_PRICE).firstOrNull { wholeError(value(it)) != null }?.let { return "${factLabel(it)}: use a whole number." }
    return listOf(ImportField.EXPIRY, ImportField.PRODUCED).firstOrNull { monthError(value(it)) != null }?.let { "${it.label}: write the month and year, such as 2028-05." }
}

/** One way to store each value, however it was typed. */
private fun tidyFacts(fields: List<ImportedField>): List<ImportedField> {
    var next = fields
    fields.factField(ImportField.WHOLESALE_PRICE)?.takeIf { it.value.isNotBlank() && runCatching { spreadsheetPrice(it.value, it.priceFormat) }.isFailure }?.let { next = next.withFact(ImportField.WHOLESALE_PRICE, plainAmount(requireNotNull(looseAmount(it.value)))) }
    listOf(ImportField.QUANTITY, ImportField.STRIPS, ImportField.STRIP_PRICE).forEach { field -> loosePrice(fields.factField(field)?.value.orEmpty())?.let { next = next.withFact(field, it.toString()) } }
    listOf(ImportField.EXPIRY, ImportField.PRODUCED).forEach { field -> looseMonth(fields.factField(field)?.value.orEmpty())?.let { next = next.withFact(field, it.toString()) } }
    return next.map { if (it.field in factFields) it.copy(value = it.value.trim()) else it }
}

@Composable
private fun EditorGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold); content() }
}

@Composable
private fun EditorSectionButton(
    icon: AppSymbol,
    title: String,
    summary: String,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(icon)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    summary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AppIcon(if (expanded) AppSymbol.COLLAPSE else AppSymbol.EXPAND, tint = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    minLines: Int = 1,
    placeholder: String? = null,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { text -> { Text(text) } },
        minLines = minLines,
        maxLines = if (minLines > 1) minLines + 3 else 1,
        singleLine = minLines == 1,
    )
}

@Composable
internal fun MedicineDetailScreen(
    snapshot: AppSnapshot,
    medicineId: String,
    busy: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: (Medicine) -> Unit,
    onMoveToTrash: (Medicine) -> Unit,
    loadPhoto: suspend (String) -> ByteArray?,
    photoVersion: Int,
    onMoveToMain: ((Medicine) -> Unit)? = null,
    onSavePrice: (suspend (Long) -> Unit)? = null,
    onSetStock: ((Long) -> Unit)? = null,
    history: List<PurchaseRecord> = emptyList(),
    onOpenPurchase: (String) -> Unit = {},
) {
    val view = LocalView.current
    val item = snapshot.items.firstOrNull { it.id == medicineId }
    var confirmTrash by remember { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    var repricing by rememberSaveable(medicineId) { mutableStateOf(false) }
    // Costs put away on the list stay away here too, until this one is asked for.
    var showCost by rememberSaveable(medicineId) { mutableStateOf(false) }
    var photo by remember(medicineId) { mutableStateOf<ByteArray?>(null) }
    var photoViewerOpen by rememberSaveable(medicineId) { mutableStateOf(false) }
    LaunchedEffect(medicineId, item?.hasPhoto, photoVersion) {
        photo = if (item?.hasPhoto == true) loadPhoto(medicineId) else null
        if (photo == null) photoViewerOpen = false
    }
    val photoBitmap = remember(photo) { photo?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() } }

    Scaffold(
        topBar = { ScreenTopBar("Medicine", onBack) {
            if (item != null) {
                IconButton(onClick = { Haptics.selection(view); onToggleFavorite(item) }) {
                    AppIcon(if (item.favorite) AppSymbol.STAR_FILLED else AppSymbol.STAR, if (item.favorite) "Remove from favorites" else "Add to favorites", tint = if (item.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton(onClick = { actionsOpen = true }, enabled = !busy) { AppIcon(AppSymbol.MORE, "Medicine actions") }
                    DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                        if (onMoveToMain != null) DropdownMenuItem(text = { Text("Copy, move or merge") }, leadingIcon = { AppIcon(AppSymbol.MOVE) }, onClick = { actionsOpen = false; onMoveToMain(item) }, enabled = !busy)
                        DropdownMenuItem(text = { Text("Move to Trash") }, leadingIcon = { AppIcon(AppSymbol.TRASH) }, onClick = { actionsOpen = false; confirmTrash = true }, enabled = !busy)
                    }
                }
            }
        } },
        bottomBar = {
            if (item != null) Surface(color = MaterialTheme.colorScheme.background) {
                Button(onClick = { Haptics.action(view); onEdit() }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 52.dp)) {
                    AppIcon(AppSymbol.EDIT); Spacer(Modifier.size(8.dp)); Text("Edit medicine")
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (item == null) {
            Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("Medicine not found", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Button(onClick = onBack, modifier = Modifier.padding(top = 12.dp)) { Text("Go back") }
            }
        } else {
            val category = categoryById(item.category, snapshot.categories)
            val costHidden = !snapshot.showCosts && !showCost
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        photoBitmap?.let { bitmap -> MedicinePhotoHero(name = item.name, bitmap = bitmap, onOpen = { photoViewerOpen = true }) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.name, Modifier.fillMaxWidth(), textAlign = nameSide(item.name), color = MaterialTheme.colorScheme.onBackground, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, style = TextStyle(textDirection = TextDirection.Content))
                            if (item.note.isNotBlank()) Text(item.note, Modifier.fillMaxWidth(), textAlign = nameSide(item.name), fontSize = if (snapshot.largeText) 18.sp else 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, style = TextStyle(textDirection = TextDirection.Content))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Surface(Modifier.size(9.dp), shape = RoundedCornerShape(50), color = categoryColor(category.color)) {}
                                Text(listOfNotNull(category.arabic.ifBlank { category.label }, subcategoryLabel(item.subcategory).takeUnless { it == PharmacyDefaults.generalSubcategory }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (!item.imported) PriceCard(item, snapshot.currency, item.purchasePrice.takeUnless { costHidden }, onSavePrice, onReprice = { repricing = true })
                        if (!item.imported) StockCard(item, snapshot.currency, snapshot.largeText, costHidden, onReveal = { showCost = true }, onSetStock = onSetStock, onEdit = onEdit)
                        ProductCard(item, snapshot.largeText, costHidden)
                        if (history.isNotEmpty()) InfoCard("Bought") {
                            history.take(6).forEach { (purchase, line) ->
                                Surface(onClick = { onOpenPurchase(purchase.id) }, color = Color.Transparent, shape = RoundedCornerShape(10.dp)) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(formatDay(purchase.date), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                                            Text(purchase.supplier.ifBlank { purchase.name }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text("${line.quantity ?: 0}${line.bonus?.let { "+$it" }.orEmpty()}${if (costHidden) "" else line.price?.let { " × ${formatAmount(it)}" }.orEmpty()}", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                        AppIcon(AppSymbol.NEXT, "Open purchase", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        if (item.description.isNotBlank()) InfoCard("Description") {
                            Text(item.description, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, lineHeight = 25.sp, style = TextStyle(textDirection = TextDirection.Content))
                        }
                        if (item.codes.isNotEmpty()) InfoCard("Package codes") {
                            item.codes.forEach { code ->
                                InfoValue(when (code.kind) { CodeKind.PRICE_STICKER_QR -> "Price sticker QR"; CodeKind.QR -> "QR"; CodeKind.BARCODE -> "Barcode" },
                                    "${code.label.takeIf { it.isNotEmpty() }?.let { "$it · " } ?: ""}${code.value}", snapshot.largeText)
                            }
                        }
                        DatesCard(item, costHidden, snapshot.largeText)
                        Spacer(Modifier.size(4.dp))
                    }
                }
            }
        }
    }

    if (repricing && item != null && onSavePrice != null) SellingPriceDialog(snapshot.currency, onSavePrice, onDismiss = { repricing = false }, initial = item.official,
        name = item.name, cost = item.purchasePrice.takeIf { snapshot.showCosts || showCost })

    if (photoViewerOpen && item != null && photoBitmap != null) {
        FullScreenMedicinePhoto(
            name = item.name,
            bitmap = photoBitmap,
            onDismiss = { photoViewerOpen = false },
        )
    }

    if (confirmTrash && item != null) {
        PocketDialog(
            onDismissRequest = { if (!busy) confirmTrash = false },
            title = { Text("Move “${item.name}” to Trash?") },
            text = { Text("You can restore it later from Settings > Trash.") },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { confirmTrash = false },
                ) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        confirmTrash = false
                        onMoveToTrash(item)
                    },
                ) {
                    Text(
                        "Move to Trash",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
    }
}

@Composable
private fun MedicinePhotoHero(
    name: String,
    bitmap: ImageBitmap,
    onOpen: () -> Unit,
) {
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
    ) {
        Box {
            Image(
                bitmap = bitmap,
                contentDescription = "Photo of $name",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
                contentScale = ContentScale.Crop,
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Text(
                    "View full photo",
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun FullScreenMedicinePhoto(
    name: String,
    bitmap: ImageBitmap,
    onDismiss: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Full image of $name",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    contentScale = ContentScale.Fit,
                )
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.72f),
                    contentColor = Color.White,
                ) {
                    Text(
                        "Close",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/** The number a customer is waiting for. Tapping it changes it. */
@Composable
private fun PriceCard(item: Medicine, currency: String, cost: java.math.BigDecimal?, onSavePrice: (suspend (Long) -> Unit)?, onReprice: () -> Unit) {
    val onDeep = MaterialTheme.colorScheme.onTertiary
    Surface(onClick = onReprice, enabled = onSavePrice != null && item.official != null, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${if (item.importedFields.any { it.key == "source-name" }) "Your price" else "Pack price"} · $currency", Modifier.weight(1f), color = onDeep.copy(alpha = 0.8f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (onSavePrice != null && item.official != null) AppIcon(AppSymbol.EDIT, "Change the price", Modifier.size(20.dp), onDeep.copy(alpha = 0.8f))
            }
            if (item.official == null && onSavePrice != null) EmptySellingPrice(currency, onSavePrice, name = item.name, cost = cost, light = true)
            else Text(formatPrice(item.official), Modifier.fillMaxWidth(), color = priceInk, fontSize = 44.sp, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 44.sp, stepSize = 1.sp),
                style = TextStyle(textDirection = TextDirection.Ltr), fontWeight = FontWeight.Black, maxLines = 1)
            val verify = item.discounted?.let { asked -> item.official?.let { asked > it } } == true
            val strip = item.stripPrice
            if (item.discounted != null || strip != null) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item.discounted?.let { DeepFact(if (verify) "Higher than the pack price, check" else "If asked", formatPrice(it), onDeep, Modifier.weight(1f)) }
                strip?.let { DeepFact("Strip price", formatPrice(it), onDeep, Modifier.weight(1f), item.stripsPerPack?.let { count -> "$count in a pack" }) }
            }
        }
    }
}

@Composable
private fun DeepFact(label: String, value: String, color: Color, modifier: Modifier, note: String? = null) = Column(modifier) {
    Text(label, color = color.copy(alpha = 0.8f), fontSize = 13.sp)
    Text(value, color = color, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, style = TextStyle(textDirection = TextDirection.Ltr))
    if (note != null) Text(note, color = color.copy(alpha = 0.8f), fontSize = 13.sp)
}

@Composable
private fun StockCard(item: Medicine, currency: String, large: Boolean, costHidden: Boolean, onReveal: () -> Unit, onSetStock: ((Long) -> Unit)?, onEdit: () -> Unit) {
    val cost = item.purchasePrice
    val expiry = item.expiry
    val stock = item.quantity
    InfoCard("Stock and cost") {
        if (onSetStock != null) StockControls(item, large, onSetStock) else InfoValue("In stock", stock?.let(::formatPrice) ?: item.fact(ImportField.QUANTITY).ifBlank { "Not counted" }, large)
        if (cost != null) Pair2({
            if (costHidden) TextButton(onClick = onReveal, contentPadding = PaddingValues(0.dp)) { AppIcon(AppSymbol.EYE, modifier = Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Show purchase price") }
            else InfoValue("Purchase price", "${formatAmount(cost)} $currency", large)
        }, {
            val price = item.official
            if (!costHidden && price != null) {
                val profit = java.math.BigDecimal(price).subtract(cost)
                val share = if (cost.signum() > 0) " · ${profit.multiply(java.math.BigDecimal(100)).divide(cost, 0, java.math.RoundingMode.HALF_UP)}%" else ""
                InfoValue(if (profit.signum() < 0) "Loss per pack" else "Profit per pack", "${formatAmount(profit.abs())}$share", large, if (profit.signum() <= 0) MaterialTheme.colorScheme.error else null)
            }
        })
        if (expiry != null || item.fact(ImportField.EXPIRY).isNotBlank()) InfoValue("Expires", expiry?.let { "${formatMonth(it)} · ${expiryNote(it)}" } ?: item.fact(ImportField.EXPIRY), large,
            when { expiry == null -> null; expiresNow(expiry) -> MaterialTheme.colorScheme.error; expiresSoon(expiry) -> cautionColor; else -> null })
        if (cost == null && expiry == null) Text("Add its purchase price, strips and expiry in Edit.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** When it came in, and what its prices have been since. */
@Composable
private fun DatesCard(item: Medicine, costHidden: Boolean, large: Boolean) {
    val log = item.priceLog.filter { !costHidden || it.kind != PriceKind.COST }.sortedByDescending { it.at }
    var all by rememberSaveable(item.id) { mutableStateOf(false) }
    InfoCard("Dates and price history") {
        Pair2({ InfoValue("Added", item.createdAt?.takeIf { it > 0 }?.let(::formatDate) ?: "Unknown", large) }, { InfoValue("Prices changed", log.firstOrNull()?.let { formatDate(it.at) } ?: "Not yet", large) })
        log.take(if (all) log.size else 4).forEach { change ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(change.kind.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(formatMoment(change.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${change.from?.let { formatAmount(it) } ?: "—"} → ${change.to?.let { formatAmount(it) } ?: "—"}", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, style = TextStyle(textDirection = TextDirection.Ltr))
            }
        }
        if (log.size > 4) TextButton(onClick = { all = !all }, contentPadding = PaddingValues(0.dp)) { Text(if (all) "Show less" else "Show all ${log.size}") }
    }
}

/** Who made it, and everything the pharmacist or a spreadsheet wrote about it. */
@Composable
private fun ProductCard(item: Medicine, large: Boolean, costHidden: Boolean) {
    val known = listOf(ImportField.MANUFACTURER, ImportField.PRODUCED, ImportField.BATCH).mapNotNull { field -> item.fact(field).takeIf { it.isNotBlank() }?.let { field to it } }
    val shownElsewhere = if (item.imported) emptySet() else factFields.mapNotNull { item.factField(it)?.key }.toSet()
    val others = item.importedFields.filter { it.key !in shownElsewhere && it.value.isNotBlank() && !(costHidden && it.field == ImportField.WHOLESALE_PRICE) }
    if (item.imported) { if (others.isNotEmpty()) InfoCard("Imported details") { ImportedFields(others, compact = false, large = large) }; return }
    if (known.isNotEmpty()) InfoCard("Product") {
        known.chunked(2).forEach { pair -> Pair2({ ProductFact(pair[0], large) }, { pair.getOrNull(1)?.let { ProductFact(it, large) } }) }
    }
    if (others.isNotEmpty()) InfoCard("More information") { ImportedFields(others, compact = false, large = large) }
}

@Composable
private fun ProductFact(fact: Pair<ImportField, String>, large: Boolean) =
    InfoValue(factLabel(fact.first), if (fact.first == ImportField.PRODUCED) looseMonth(fact.second)?.let(::formatMonth) ?: fact.second else fact.second, large)

@Composable
private fun InfoCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun InfoValue(label: String, value: String, large: Boolean, color: Color? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Text(value, color = color ?: MaterialTheme.colorScheme.onSurface, fontSize = if (large) 21.sp else 16.sp, lineHeight = if (large) 28.sp else 22.sp, fontWeight = FontWeight.SemiBold)
    }
}
