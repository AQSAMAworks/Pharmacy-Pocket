package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

@Composable
internal fun PurchaseDetailScreen(model: PurchasesModel, id: String, onBack: () -> Unit, onPaste: () -> Unit, onApply: () -> Unit,
    onOpenMedicine: (String) -> Unit, onDelete: (PurchaseList) -> Unit, listExists: (String) -> Boolean = { true }) {
    val list = model.find(id)?.takeIf { it.deletedAt == null }
    val context = LocalContext.current; val view = LocalView.current
    val scope = rememberCoroutineScope(); val scroll = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var addingPhotos by remember { mutableStateOf(false) }
    var viewer by rememberSaveable { mutableStateOf<Int?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var heading by rememberSaveable { mutableStateOf(false) }
    var checksOpen by rememberSaveable { mutableStateOf(false) }
    val photos = rememberPhotoSource { uris -> model.run { model.store.addPhotos(id, uris) } }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        ScreenTopBar("Purchase", onBack) {
            if (list != null) {
                Box {
                    IconButton(onClick = { share = true }) { AppIcon(AppSymbol.SHARE, "Share list") }
                    DropdownMenu(share, { share = false }) {
                        val hasItems = list.lines.isNotEmpty()
                        DropdownMenuItem({ Text("As text, to paste in the app") }, enabled = hasItems, leadingIcon = { AppIcon(AppSymbol.NOTES) }, onClick = { share = false; scope.launch { PocketShare.text(context, list.name, PocketText.encode(list)) } })
                        DropdownMenuItem({ Text("As a spreadsheet (CSV)") }, enabled = hasItems, leadingIcon = { AppIcon(AppSymbol.FIELDS) }, onClick = { share = false; scope.launch { PocketShare.file(context, list.name, "csv", "text/csv", PocketText.csv(list)) } })
                        DropdownMenuItem({ Text("Photos and instructions, to an agent") }, enabled = list.photos.isNotEmpty(), leadingIcon = { AppIcon(AppSymbol.SEND) }, onClick = { share = false; PocketShare.toAgent(context, list.photos.map { model.store.photoFile(it.id) }) })
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }) { AppIcon(AppSymbol.MORE, "List actions") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Edit name, date and totals") }, leadingIcon = { AppIcon(AppSymbol.EDIT) }, onClick = { menu = false; heading = true })
                        if (list.lines.isNotEmpty()) DropdownMenuItem({ Text("Paste a corrected list") }, leadingIcon = { AppIcon(AppSymbol.PASTE) }, onClick = { menu = false; onPaste() })
                        DropdownMenuItem({ Text("Delete") }, leadingIcon = { AppIcon(AppSymbol.TRASH) }, onClick = { menu = false; onDelete(list) })
                    }
                }
            }
        }
    }, bottomBar = {
        val waiting = list?.waiting?.size ?: 0
        if (waiting > 0) Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Button(onClick = { Haptics.action(view); onApply() }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 52.dp)) {
                Text("Add $waiting ${if (waiting == 1) "item" else "items"} to a list", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }) { padding ->
        if (list == null) { Box(Modifier.padding(padding)) { if (model.all != null) EmptyNote(AppSymbol.RECEIPT, "This list is gone", "It may be in Recently deleted, at the end of Purchases.") else LinearProgressIndicator(Modifier.fillMaxWidth()) }; return@Scaffold }
        val warnings = remember(list) { checkPurchase(list) }
        val flagged = remember(warnings) { warnings.mapNotNull { it.lineId }.toSet() }
        LazyColumn(Modifier.fillMaxSize().padding(padding), scroll, contentPadding = PaddingValues(bottom = 20.dp)) {
            item(key = "heading") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(list.name, textAlign = nameSide(list.name), fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, style = TextStyle(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth())
                    Text(listOf(formatDay(list.date), list.supplier.takeUnless { it in list.name }.orEmpty(), list.number.takeUnless { it in list.name }?.let { "No. $it" }.orEmpty()).filter { it.isNotBlank() && it != "No. " }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (list.lines.isNotEmpty()) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(formatAmount(list.printedTotal ?: (list.receivedTotal + list.missingTotal)), fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                        Text("${list.currency} · ${list.lines.size} items · ${list.lines.sumOf { it.units }} units", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (list.createdAt > 0) Text("Added to the app ${formatDate(list.createdAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (list.note.isNotBlank()) Text(list.note, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.onBackground)
                }
            }
            item(key = "photos") { Box(Modifier.padding(vertical = 8.dp)) { PhotoStrip(model, list.photos, onOpen = { viewer = it }, onAdd = { addingPhotos = true }) } }
            if (list.lines.isEmpty()) item(key = "next") { NextStep(list, onSend = { PocketShare.toAgent(context, list.photos.map { model.store.photoFile(it.id) }) }, onPaste, onType = { editing = "new" }, photos) }
            if (warnings.isNotEmpty()) item(key = "checks") {
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(18.dp), color = cautionContainer) {
                    Column {
                        Row(Modifier.fillMaxWidth().toggleable(checksOpen, role = Role.Button) { checksOpen = it }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AppIcon(AppSymbol.WARNING, tint = cautionColor)
                            Column(Modifier.weight(1f)) {
                                Text(if (warnings.size == 1) "1 thing to compare with the paper" else "${warnings.size} things to compare with the paper", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                if (!checksOpen) Text(warnings.first().text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            if (warnings.size > 1) AppIcon(if (checksOpen) AppSymbol.COLLAPSE else AppSymbol.EXPAND, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        warnings.firstNotNullOfOrNull { it.fix }?.let { fix ->
                            Row(Modifier.padding(start = 38.dp, end = 8.dp, bottom = 4.dp)) {
                                FilledTonalButton(onClick = { Haptics.confirm(view); model.save(list.copy(lines = list.lines.map { if (it.id == fix.id) fix else it })) }) { Text("Use ${formatAmount(fix.total!!)}") }
                                if (list.photos.isNotEmpty()) TextButton(onClick = { viewer = 0 }) { Text("Look at the photo") }
                            }
                        }
                        if (checksOpen) warnings.take(40).forEach { warning ->
                            Row(Modifier.fillMaxWidth().then(if (warning.lineId != null) Modifier.toggleable(false, role = Role.Button) { editing = warning.lineId } else Modifier)
                                .heightIn(min = 44.dp).padding(start = 50.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(warning.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                if (warning.lineId != null) AppIcon(AppSymbol.NEXT, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            } else if (list.lines.isNotEmpty() && list.printedTotal != null) item(key = "checked") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(AppSymbol.CHECK, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp)); Text("Every row and the total match the invoice", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Its medicines went away with a list. Undone here, the rows wait again and can go to another one.
            val stranded = list.lines.filter { line -> line.medicineRef?.let { !listExists(ListMedicineRef.decode(it).listKey) } == true }
            if (stranded.isNotEmpty()) item(key = "stranded") {
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(18.dp), color = cautionContainer) {
                    Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                        Text("${stranded.size} ${if (stranded.size == 1) "item was" else "items were"} added to a list that is deleted now", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        TextButton(onClick = { Haptics.confirm(view); model.save(list.copy(lines = list.lines.map { if (it in stranded) it.copy(medicineRef = null, appliedAt = null) else it })) }) { Text("Add ${if (stranded.size == 1) "it" else "them"} to another list") }
                    }
                }
            }
            if (list.lines.isNotEmpty()) {
                item(key = "items-title") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Items", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        TextButton(onClick = { editing = "new" }) { AppIcon(AppSymbol.ADD, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add item") }
                    }
                }
                itemsIndexed(list.lines, key = { _, line -> line.id }) { index, line ->
                    PurchaseRow(index + 1, line, line.id in flagged, list.date, left = line.received && line.appliedAt == null && list.lines.any { it.appliedAt != null }, first = index == 0, last = index == list.lines.lastIndex) { editing = line.id }
                }
            }
        }
    }
    if (list == null) return
    viewer?.let { index -> PhotoViewer(model, list.photos, index, list.name, onRotate = { photo -> model.run { model.store.rotatePhoto(photo.id) } }, onRemove = { photo -> model.run { model.store.removePhoto(photo.id) } }) { viewer = null } }
    if (addingPhotos) ChoiceSheet("Add photos", listOf(PeekChoice(AppSymbol.CAMERA, "Take a photo", onChoose = photos.camera), PeekChoice(AppSymbol.PHOTO, "Choose from gallery", onChoose = photos.gallery))) { addingPhotos = false }
    if (heading) PurchaseHeadingSheet(list, onDismiss = { heading = false }) { model.save(it); heading = false }
    editing?.let { target ->
        val line = list.lines.firstOrNull { it.id == target }
        if (line != null || target == "new") PurchaseLineSheet(line, list, onDismiss = { editing = null }, onOpenMedicine = line?.medicineRef?.let { ref -> { editing = null; onOpenMedicine(ref) } },
            onDelete = line?.let { { model.save(list.copy(lines = list.lines - it)); editing = null } }) { changed ->
            model.save(list.copy(lines = if (line == null) list.lines + changed else list.lines.map { if (it.id == changed.id) changed else it })); editing = null
        } else LaunchedEffect(target) { editing = null }
    }
}

@Composable
private fun NextStep(list: PurchaseList, onSend: () -> Unit, onPaste: () -> Unit, onType: () -> Unit, photos: PhotoSource) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.photos.isEmpty()) {
                Text("Add the invoice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(onClick = photos.camera, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { AppIcon(AppSymbol.CAMERA); Spacer(Modifier.width(8.dp)); Text("Photograph it") }
            } else {
                Text("Turn the photos into items", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("1. Send the photos to your agent. The instructions go along, and are copied in case the other app drops them.\n2. Copy its reply and paste it here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onSend, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { AppIcon(AppSymbol.SEND); Spacer(Modifier.width(8.dp)); Text(if (list.photos.size == 1) "Send the photo" else "Send ${list.photos.size} photos") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPaste, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { AppIcon(AppSymbol.PASTE, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Paste reply") }
                OutlinedButton(onClick = onType, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Type items") }
            }
        }
    }
}

/** Goods with little time left are easiest to refuse on the day they arrive. */
internal fun shortDate(expiry: java.time.YearMonth, bought: LocalDate): String = when (val months = monthsLeft(expiry, bought)) {
    0L -> "Expires the month it was bought"; 1L -> "Only 1 month left when bought"; else -> "Only $months months left when bought"
}

@Composable
private fun PurchaseRow(number: Int, line: PurchaseLine, flagged: Boolean, bought: LocalDate, left: Boolean, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(topStart = if (first) 18.dp else 4.dp, topEnd = if (first) 18.dp else 4.dp, bottomStart = if (last) 18.dp else 4.dp, bottomEnd = if (last) 18.dp else 4.dp)
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 2.dp), shape = shape, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.widthIn(min = 20.dp).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("$number", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (flagged) AppIcon(AppSymbol.WARNING, "Needs a look", Modifier.size(16.dp), cautionColor)
                else if (line.appliedAt != null) AppIcon(AppSymbol.CHECK, "In your medicines", Modifier.size(16.dp), MaterialTheme.colorScheme.secondary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
                    style = TextStyle(textDirection = TextDirection.Content, textDecoration = if (line.received) null else TextDecoration.LineThrough), color = if (line.received) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(listOfNotNull(line.company.takeIf { it.isNotBlank() }, line.expiry.takeIf { it.isNotBlank() }?.let { raw -> "Expires ${looseMonth(raw)?.let(::formatMonth) ?: raw}" }).joinToString(" · ").ifEmpty { if (line.strips != null) "${line.strips} strips" else "—" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val month = looseMonth(line.expiry)
                if (month != null && line.received && expiresSoon(month, bought) && monthsLeft(month, bought) >= 0) Text(shortDate(month, bought), style = MaterialTheme.typography.labelMedium, color = cautionColor)
                if (left) Text("Not in your medicines yet", style = MaterialTheme.typography.labelMedium, color = cautionColor)
                if (!line.received) Text("Not received", style = MaterialTheme.typography.labelMedium, color = cautionColor)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line.amount?.let { formatAmount(it) } ?: "—", fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("${line.quantity ?: "?"}${line.bonus?.let { "+$it" }.orEmpty()} × ${line.price?.let { formatAmount(it) } ?: "?"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoiceSheet(title: String, choices: List<PeekChoice>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
            choices.forEach { choice -> SheetRow(choice.symbol, choice.label, choice.detail) { onDismiss(); choice.onChoose() } }
        }
    }
}

@Composable
internal fun SheetRow(symbol: AppSymbol, label: String, detail: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AppIcon(symbol, tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** A field that says what is wrong with what was typed, next to it. */
@Composable
internal fun FormField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, suffix: String? = null, error: String? = null, hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text, lines: Int = 1, placeholder: String? = null) {
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, suffix = suffix?.let { { Text(it) } }, isError = error != null, placeholder = placeholder?.let { { Text(it, maxLines = 1) } },
        supportingText = (error ?: hint)?.let { { Text(it) } }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else lines + 3, keyboardOptions = KeyboardOptions(keyboardType = keyboard), visualTransformation = if (keyboard == KeyboardType.Number) GroupedDigits else androidx.compose.ui.text.input.VisualTransformation.None,
        textStyle = LocalTextStyle.current.copy(textDirection = if (keyboard == KeyboardType.Text) TextDirection.Content else TextDirection.Ltr))
}

internal fun amountError(raw: String): String? = if (raw.isBlank()) null else runCatching { looseAmount(raw)?.also { require(it.signum() >= 0) } }.exceptionOrNull()?.let { "Not a number" }
internal fun wholeError(raw: String): String? = if (raw.isBlank() || loosePrice(raw) != null) null else "Whole number"
internal fun monthError(raw: String): String? = if (raw.isBlank() || looseMonth(raw) != null) null else "Month and year"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurchaseLineSheet(initial: PurchaseLine?, list: PurchaseList, onDismiss: () -> Unit, onOpenMedicine: (() -> Unit)?, onDelete: (() -> Unit)?, onSave: (PurchaseLine) -> Unit) {
    val key = initial?.id ?: "new"
    var name by rememberSaveable(key) { mutableStateOf(initial?.name.orEmpty()) }
    var company by rememberSaveable(key) { mutableStateOf(initial?.company.orEmpty()) }
    var quantity by rememberSaveable(key) { mutableStateOf(initial?.quantity?.toString().orEmpty()) }
    var bonus by rememberSaveable(key) { mutableStateOf(initial?.bonus?.toString().orEmpty()) }
    var price by rememberSaveable(key) { mutableStateOf(initial?.price?.let(::plainAmount).orEmpty()) }
    var total by rememberSaveable(key) { mutableStateOf(initial?.total?.let(::plainAmount).orEmpty()) }
    var selling by rememberSaveable(key) { mutableStateOf(initial?.sellingPrice?.toString().orEmpty()) }
    var expiry by rememberSaveable(key) { mutableStateOf(initial?.expiry.orEmpty()) }
    var produced by rememberSaveable(key) { mutableStateOf(initial?.produced.orEmpty()) }
    var batch by rememberSaveable(key) { mutableStateOf(initial?.batch.orEmpty()) }
    var strips by rememberSaveable(key) { mutableStateOf(initial?.strips?.toString().orEmpty()) }
    var note by rememberSaveable(key) { mutableStateOf(initial?.note.orEmpty()) }
    var received by rememberSaveable(key) { mutableStateOf(initial?.received ?: true) }
    val valid = name.isNotBlank() && listOf(price, total).all { amountError(it) == null } && listOf(quantity, bonus, selling, strips).all { wholeError(it) == null }
    fun amount(raw: String): BigDecimal? = if (raw.isBlank()) null else looseAmount(raw)
    fun build() = (initial ?: PurchaseLine(id = UUID.randomUUID().toString(), name = name)).copy(name = name.trim().take(300), company = company.trim().take(300), quantity = loosePrice(quantity), bonus = loosePrice(bonus)?.takeIf { it > 0 },
        price = amount(price), total = amount(total), sellingPrice = loosePrice(selling), expiry = looseMonth(expiry)?.toString() ?: expiry.trim().take(40), produced = looseMonth(produced)?.toString() ?: produced.trim().take(40),
        batch = batch.trim().take(80), strips = loosePrice(strips)?.toInt()?.takeIf { it in 1..1000 }, note = note.trim().take(1000), received = received)
    val problems = if (valid) checkLine(build(), list.date) else emptyList()
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (initial == null) "New item" else "Item", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    onDelete?.let { IconButton(onClick = it) { AppIcon(AppSymbol.TRASH, "Remove this item", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
                }
                problems.forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { AppIcon(AppSymbol.WARNING, tint = cautionColor, modifier = Modifier.size(18.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) } }
                FormField("Item name", name, { name = it }, lines = 1)
                Pair2({ FormField("Quantity", quantity, { quantity = it }, error = wholeError(quantity), keyboard = KeyboardType.Number) }, { FormField("Bonus", bonus, { bonus = it }, error = wholeError(bonus), keyboard = KeyboardType.Number) })
                Pair2({ FormField("Purchase price", price, { price = it }, error = amountError(price), keyboard = KeyboardType.Decimal) }, { FormField("Row total", total, { total = it }, error = amountError(total), keyboard = KeyboardType.Decimal,
                    placeholder = runCatching { amount(price)?.multiply(BigDecimal(loosePrice(quantity) ?: 0)) }.getOrNull()?.takeIf { it.signum() > 0 }?.let { formatAmount(it) }) })
                Row(Modifier.fillMaxWidth().toggleable(received, role = Role.Switch) { received = it }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Received", style = MaterialTheme.typography.bodyLarge); Text("Off for a row crossed out or missing from the box", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Switch(received, null)
                }
                FormField("Manufacturer", company, { company = it })
                Pair2({ FormField("Expiry", expiry, { expiry = it }, error = monthError(expiry), placeholder = "2028-05", keyboard = KeyboardType.Phone) }, { FormField("Production date", produced, { produced = it }, error = monthError(produced), placeholder = "2026-05", keyboard = KeyboardType.Phone) })
                Pair2({ FormField("Batch", batch, { batch = it }) }, { FormField("Strips per pack", strips, { strips = it }, error = wholeError(strips), keyboard = KeyboardType.Number) })
                val strip = loosePrice(strips)?.takeIf { it > 1 }?.let { count -> factNumber(price)?.divide(java.math.BigDecimal(count), 1, java.math.RoundingMode.HALF_UP) }
                if (strip != null) Text("One strip costs ${formatAmount(strip)} ${list.currency}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FormField("Your selling price", selling, { selling = it }, suffix = list.currency, error = wholeError(selling), keyboard = KeyboardType.Number)
                FormField("Note", note, { note = it }, lines = 2)
                initial?.extras?.forEach { (label, value) -> Text("$label: $value", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                onOpenMedicine?.let { ActionRow(AppSymbol.PILL, "Open the medicine", "This row was added to it") { it() } }
                Spacer(Modifier.height(4.dp))
            }
            Button(onClick = { onSave(build()) }, enabled = valid, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).heightIn(min = 50.dp)) { Text("Save item") }
        }
    }
}

@Composable
internal fun Pair2(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    // At a large font two short columns would break numbers, so they stack.
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.5f) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { left(); right() }
    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Box(Modifier.weight(1f)) { left() }; Box(Modifier.weight(1f)) { right() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurchaseHeadingSheet(list: PurchaseList, onDismiss: () -> Unit, onSave: (PurchaseList) -> Unit) {
    var name by rememberSaveable { mutableStateOf(list.name) }
    var supplier by rememberSaveable { mutableStateOf(list.supplier) }
    var number by rememberSaveable { mutableStateOf(list.number) }
    var day by rememberSaveable { mutableStateOf(list.date.toString()) }
    var currency by rememberSaveable { mutableStateOf(list.currency) }
    var total by rememberSaveable { mutableStateOf(list.printedTotal?.let(::plainAmount).orEmpty()) }
    var units by rememberSaveable { mutableStateOf(list.printedUnits?.toString().orEmpty()) }
    var note by rememberSaveable { mutableStateOf(list.note) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("About this list", style = MaterialTheme.typography.titleLarge)
                FormField("Name", name, { name = it.take(100) })
                DateField("Date", LocalDate.parse(day)) { day = it.toString() }
                FormField("Supplier", supplier, { supplier = it })
                Pair2({ FormField("Invoice number", number, { number = it }) }, { FormField("Currency", currency, { currency = it.take(24) }) })
                Pair2({ FormField("Printed total", total, { total = it }, error = amountError(total), keyboard = KeyboardType.Decimal) }, { FormField("Printed units", units, { units = it }, error = wholeError(units), keyboard = KeyboardType.Number) })
                FormField("Note", note, { note = it }, lines = 2)
                Spacer(Modifier.height(4.dp))
            }
            Button(enabled = name.isNotBlank() && amountError(total) == null && wholeError(units) == null, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).heightIn(min = 50.dp), onClick = {
                onSave(list.copy(name = name.trim(), supplier = supplier.trim(), number = number.trim(), date = LocalDate.parse(day), currency = currency.trim().ifEmpty { "IQD" },
                    printedTotal = if (total.isBlank()) null else looseAmount(total), printedUnits = loosePrice(units), note = note.trim()))
            }) { Text("Save") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(label: String, day: LocalDate, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Surface(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraSmall, color = androidx.compose.ui.graphics.Color.Transparent, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(formatDay(day), style = MaterialTheme.typography.bodyLarge) }
            AppIcon(AppSymbol.CALENDAR, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day.toEpochDay() * 86_400_000L)
        DatePickerDialog({ open = false }, confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { onChange(LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L))) }; open = false }) { Text("Choose") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}
