package com.aqsama.pharmacypocket.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds pasted text that may be far larger than Android lets a screen save. */
internal class PasteModel : ViewModel() {
    var text by mutableStateOf("")
    var document by mutableStateOf<PocketDocument?>(null)
    var problem by mutableStateOf<String?>(null)
    var started = false
}

/** Reads what an agent wrote, shows what it means, and only then saves. */
@Composable
internal fun PasteScreen(paste: PasteModel, purchases: PurchasesModel, opened: PurchaseList?, lists: List<MedicationList>, selectedKey: String, initialText: String?, busy: Boolean, currencyOf: suspend (String) -> String,
    onBack: () -> Unit, onSavePurchases: (List<PurchaseDraft>, PurchaseList?) -> Unit, onSaveMedicines: (MedicineTable, String?, String) -> Unit) {
    val context = LocalContext.current; val view = LocalView.current; val scope = rememberCoroutineScope()
    var destination by rememberSaveable { mutableStateOf<String?>(null) }
    // Photos that wait for exactly this reply. With one such purchase it is almost certainly the one.
    val waiting = if (opened != null) emptyList() else purchases.active.filter { it.lines.isEmpty() && it.photos.isNotEmpty() }
    var attach by rememberSaveable { mutableStateOf<String?>(null) }
    val into = opened ?: waiting.firstOrNull { it.id == (attach ?: waiting.singleOrNull()?.id) }
    var newName by rememberSaveable { mutableStateOf("") }
    fun read(raw: String) {
        paste.text = raw
        scope.launch {
            try { paste.document = withContext(Dispatchers.Default) { PocketText.parse(raw) }; paste.problem = null; Haptics.confirm(view) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { paste.document = null; paste.problem = failure.message ?: "This text could not be read." }
        }
    }
    LaunchedEffect(Unit) { if (!paste.started) { paste.started = true; initialText?.let(::read) } }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try { read(withContext(Dispatchers.IO) { PocketShare.readable(requireNotNull(context.contentResolver.openInputStream(uri)) { "This file could not be opened." }) }) }
            catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { paste.problem = failure.message }
        }
    }
    val document = paste.document
    BackHandler(document != null && !busy) { paste.document = null }
    val table = document?.medicines?.firstOrNull()
    val listCurrency by produceState<String?>(null, destination) { value = null; value = destination?.let { runCatching { currencyOf(it).trim() }.getOrNull() } }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { ScreenTopBar(if (document == null) "Paste a list" else "Check and save", { if (document != null) paste.document = null else onBack() }) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (document == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (paste.text.isNotBlank()) Button(onClick = { read(paste.text) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Read the list") }
                        else Button(onClick = {
                            PocketShare.clipboardText(context)?.let(::read) ?: Toast.makeText(context, "Nothing copied yet", Toast.LENGTH_SHORT).show()
                        }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { AppIcon(AppSymbol.PASTE); Spacer(Modifier.width(8.dp)); Text("Paste") }
                    } else if (document.purchases.isNotEmpty()) Button(enabled = !busy, onClick = { Haptics.action(view); onSavePurchases(document.purchases, into) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(if (document.purchases.size == 1) "Save ${document.purchases.single().list.lines.size} items" else "Save ${document.purchases.size} purchase lists")
                    } else if (table != null) Button(enabled = !busy && (destination != null || newName.ifBlank { table.name }.isNotBlank()), onClick = { Haptics.action(view); onSaveMedicines(table, destination, newName.ifBlank { table.name }.trim()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(if (destination == null) "Create list with ${table.rows.size} medicines" else "Add ${table.rows.size} to ${lists.firstOrNull { it.key == destination }?.name.orEmpty()}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (document == null) {
                item {
                    OutlinedTextField(paste.text, { paste.text = it.take(PocketText.maxCharacters); paste.problem = null }, Modifier.fillMaxWidth(), minLines = 8, maxLines = 14, isError = paste.problem != null,
                        placeholder = { Text("The agent's reply goes here. Extra words around the table are fine.") }, supportingText = paste.problem?.let { { Text(it) } }, shape = RoundedCornerShape(16.dp))
                }
                item { ActionRow(AppSymbol.COPY, "Copy the instructions for your agent", "Send them with the invoice photos") { PocketShare.copy(context, "Pharmacy Pocket instructions", PocketText.agentPrompt); Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show() } }
                item { ActionRow(AppSymbol.PILL, "Copy instructions for a medicine list", "For a price list or a table you already have") { PocketShare.copy(context, "Pharmacy Pocket instructions", PocketText.medicinesPrompt); Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show() } }
                item { ActionRow(AppSymbol.NOTES, "Open a text or CSV file", "A list someone shared as a file") { file.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) } }
            } else {
                if (document.skipped.isNotEmpty()) item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = cautionContainer) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Could not read ${document.skipped.size} ${if (document.skipped.size == 1) "value" else "values"}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            document.skipped.take(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface) }
                            if (document.skipped.size > 8) Text("and ${document.skipped.size - 8} more", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (document.purchases.isNotEmpty() && waiting.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Which photos is this from?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            waiting.take(6).forEach { list -> SoftChip("${list.name} · ${list.photos.size} ${if (list.photos.size == 1) "photo" else "photos"}", into?.id == list.id) { attach = list.id } }
                            SoftChip("None of them", into == null) { attach = "none" }
                        }
                    }
                }
                itemsIndexed(document.purchases) { index, draft ->
                    val target = remember(draft, purchases.all) { sameInvoice(draft.list, purchases.active.filter { it.id != into?.id }) }
                    DraftCard(draft, target, into, index == 0, onChange = { changed -> paste.document = document.copy(purchases = document.purchases.mapIndexed { at, old -> if (at == index) changed else old }) })
                }
                if (document.purchases.isEmpty() && table != null) {
                    item {
                        Text("${table.rows.size} medicines", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Text("Same name updates that medicine, only in the columns this table has. The rest is new.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftChip("New list", destination == null) { destination = null }
                            lists.filter { !it.imported }.forEach { list -> SoftChip(list.name, destination == list.key) { destination = list.key } }
                        }
                    }
                    val theirs = table.currency?.trim()
                    if (theirs != null && listCurrency != null && !theirs.equals(listCurrency, ignoreCase = true)) item {
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = cautionContainer) {
                            Text("This table is in $theirs, and that list is in $listCurrency. The numbers are saved as they are; a new list keeps its own currency.", Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (destination == null) item { FormField("List name", newName.ifEmpty { table.name }, { newName = it.take(100) }) }
                    itemsIndexed(table.rows.take(200)) { _, row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(row.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content), color = MaterialTheme.colorScheme.onBackground)
                            Text(row.price?.let(::formatPrice) ?: "—", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                    if (table.rows.size > 200) item { Text("and ${table.rows.size - 200} more", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (document.purchases.isNotEmpty() && document.medicines.isNotEmpty() || document.medicines.size > 1) item {
                    Text("This text also holds ${document.medicines.sumOf { it.rows.size } - if (document.purchases.isEmpty()) table?.rows?.size ?: 0 else 0} medicines in another table. Paste that one on its own.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DraftCard(draft: PurchaseDraft, duplicate: PurchaseList?, into: PurchaseList?, first: Boolean, onChange: (PurchaseDraft) -> Unit) {
    val list = draft.list
    val warnings = remember(list) { checkPurchase(list) }
    var all by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FormField("Name", list.name, { onChange(draft.copy(list = list.copy(name = it.take(100)))) })
            DateField("Date", list.date) { onChange(draft.copy(list = list.copy(date = it))) }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(formatAmount(list.printedTotal ?: (list.receivedTotal + list.missingTotal)), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                Text("${list.currency} · ${list.lines.size} items", Modifier.padding(bottom = 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val where = when {
                duplicate != null -> "Already saved as “${duplicate.name}”. Its items will be replaced; photos stay."
                into != null && first && into.lines.isNotEmpty() -> "Replaces the ${into.lines.size} items in “${into.name}”."
                into != null && draft.photoNumbers.isNotEmpty() && into.photos.isNotEmpty() -> "Goes with photo ${draft.photoNumbers.filter { it <= into.photos.size }.joinToString(", ")}"
                else -> null
            }
            where?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (warnings.isEmpty()) {
                if (list.printedTotal != null) StatusPill(AppSymbol.CHECK, "Rows and total match", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(AppSymbol.WARNING, if (warnings.size == 1) "1 thing to compare" else "${warnings.size} things to compare", cautionContainer, cautionColor)
                warnings.take(3).forEach { Text(it.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface) }
                warnings.firstNotNullOfOrNull { it.fix }?.let { fix ->
                    TextButton(contentPadding = PaddingValues(horizontal = 0.dp), onClick = { onChange(draft.copy(list = list.copy(lines = list.lines.map { if (it.id == fix.id) fix else it }))) }) { Text("Use ${formatAmount(fix.total!!)}") }
                }
                if (warnings.size > 3) Text("The rest is on the list itself, row by row.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            list.lines.take(if (all) 300 else 4).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(line.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.merge(TextStyle(textDirection = TextDirection.Content)), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${line.quantity ?: "?"}${line.bonus?.let { "+$it" }.orEmpty()} × ${line.price?.let { formatAmount(it) } ?: "?"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (list.lines.size > 4) TextButton(onClick = { all = !all }) { Text(if (all) "Show less" else "Show all ${list.lines.size}") }
        }
    }
}
