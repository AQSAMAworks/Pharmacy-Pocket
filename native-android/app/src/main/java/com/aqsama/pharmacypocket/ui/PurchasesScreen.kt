package com.aqsama.pharmacypocket.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqsama.pharmacypocket.data.*
import java.math.BigDecimal
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal fun purchaseMatches(list: PurchaseList, query: String): Boolean {
    val words = normalizeSearch(query.trim()).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val heading = normalizeSearch("${list.name} ${list.supplier} ${list.number} ${list.date} ${formatDay(list.date)} ${list.note}")
    return words.all { it in heading } || list.lines.any { line -> val text = normalizeSearch("${line.name} ${line.company} ${line.batch} ${line.note}"); words.all { it in text } }
}

private fun totals(lists: List<PurchaseList>): String = lists.groupBy { it.currency }
    .map { (currency, group) -> "${formatAmount(group.fold(BigDecimal.ZERO) { sum, list -> sum + (list.printedTotal ?: list.receivedTotal + list.missingTotal) }, 0)} $currency" }.joinToString(" · ")

@Composable
internal fun PurchasesScreen(model: PurchasesModel, dock: DockModel, query: String, onQuery: (String) -> Unit, searching: Boolean, onSearching: (Boolean) -> Unit,
    onMenu: () -> Unit, onOpen: (String) -> Unit, onPaste: () -> Unit, photos: PhotoSource, onBack: () -> Unit) {
    var waitingOnly by rememberSaveable { mutableStateOf(false) }
    var bin by rememberSaveable { mutableStateOf(false) }
    val lists = model.active
    val waiting = lists.count { it.stage != PurchaseStage.DONE }
    if (waiting == 0 && waitingOnly) waitingOnly = false
    val shown = remember(lists, query, waitingOnly) { lists.filter { (!waitingOnly || it.stage != PurchaseStage.DONE) && purchaseMatches(it, query) } }
    val scroll = rememberLazyListState()
    BackHandler { when { searching || query.isNotEmpty() -> { onQuery(""); onSearching(false) }; waitingOnly -> waitingOnly = false; else -> onBack() } }
    DockScaffold(dock, query, onQuery, searching, onSearching, topBar = {
        MainTopBar("Purchases", when {
            model.all == null -> "Opening…"
            lists.isEmpty() -> "Invoices, item by item"
            shown.size != lists.size -> "${shown.size} of ${lists.size} lists"
            else -> "${lists.size} ${if (lists.size == 1) "list" else "lists"} · ${totals(lists)}"
        }, onMenu) {
            if (waiting > 0) TopToggle(AppSymbol.WARNING, if (waitingOnly) "Unfinished lists only, on" else "Show unfinished lists only", waitingOnly) { waitingOnly = !waitingOnly }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                model.all == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp)) }
                lists.isEmpty() -> item { PurchasesWelcome(photos, onPaste) }
                shown.isEmpty() -> item { EmptyNote(AppSymbol.SEARCH, "Nothing found", "Search looks at names, suppliers, numbers, dates and every item.") }
                else -> shown.groupBy { YearMonth.from(it.date) }.forEach { (month, group) ->
                    item(key = "month:$month") {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(formatMonth(month), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                            Text(totals(group), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(group, key = { it.id }) { list -> PurchaseCard(model, list, query, Modifier.animateItem()) { onOpen(list.id) } }
                }
            }
            if (model.deleted.isNotEmpty() && !searching) item(key = "bin") {
                TextButton(onClick = { bin = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { AppIcon(AppSymbol.TRASH, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Recently deleted · ${model.deleted.size}") }
            }
        }
    }
    if (bin) DeletedPurchases(model) { bin = false }
}

@Composable
internal fun EmptyNote(symbol: AppSymbol, title: String, text: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(symbol, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        content()
    }
}

@Composable
private fun PurchasesWelcome(photos: PhotoSource, onPaste: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("From paper to your medicine list", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf(Triple(AppSymbol.PHOTO, "Photograph the invoice", "Every page, several invoices together if you like."),
                    Triple(AppSymbol.SEND, "Send it to your agent", "The photos go with instructions for writing the table."),
                    Triple(AppSymbol.PASTE, "Paste the reply", "Sums are checked against the paper, then items join your list with cost, stock and expiry.")).forEach { (symbol, title, text) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        AppIcon(symbol, tint = MaterialTheme.colorScheme.primary)
                        Column { Text(title, style = MaterialTheme.typography.titleSmall); Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
        Button(onClick = photos.camera, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { AppIcon(AppSymbol.CAMERA); Spacer(Modifier.width(8.dp)); Text("Photograph an invoice") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = photos.gallery, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("From gallery") }
            OutlinedButton(onClick = onPaste, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Paste a list") }
        }
    }
}

@Composable
private fun PurchaseCard(model: PurchasesModel, list: PurchaseList, query: String, modifier: Modifier, onOpen: () -> Unit) {
    val problems = remember(list) { checkPurchase(list).size }
    val hit = remember(list, query) { if (query.isBlank()) null else { val words = normalizeSearch(query.trim()).split(' ').filter { it.isNotEmpty() }
        list.lines.firstOrNull { line -> val text = normalizeSearch("${line.name} ${line.company}"); words.all { it in text } } } }
    Surface(onClick = onOpen, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                val photo = list.photos.firstOrNull()
                if (photo != null) InvoicePicture(model, photo, 400, null, Modifier.size(56.dp, 72.dp))
                else Surface(Modifier.size(56.dp, 72.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Box(contentAlignment = Alignment.Center) { AppIcon(AppSymbol.RECEIPT, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                }
                if (list.photos.size > 1) Surface(Modifier.align(Alignment.BottomEnd).padding(4.dp), shape = RoundedCornerShape(7.dp), color = Color.Black.copy(alpha = 0.62f), contentColor = Color.White) {
                    Text("${list.photos.size}", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(list.name, textAlign = nameSide(list.name), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth())
                Text(listOfNotNull(formatDay(list.date), if (list.lines.isEmpty()) null else "${list.lines.size} items").joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (list.lines.isNotEmpty()) Text("${formatAmount(list.printedTotal ?: (list.receivedTotal + list.missingTotal))} ${list.currency}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                hit?.let { Text("${it.name}${it.price?.let { price -> " · ${formatAmount(price)}" }.orEmpty()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (list.stage) {
                        PurchaseStage.NEEDS_ITEMS -> StatusPill(AppSymbol.PASTE, "Needs its items", cautionContainer, cautionColor)
                        PurchaseStage.TO_ADD -> StatusPill(AppSymbol.PILL, "${list.waiting.size} to add", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                        PurchaseStage.DONE -> StatusPill(AppSymbol.CHECK, "Added", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (problems > 0) StatusPill(AppSymbol.WARNING, "$problems to check", cautionContainer, cautionColor)
                }
            }
        }
    }
}

@Composable
internal fun StatusPill(symbol: AppSymbol, text: String, background: Color, color: Color) {
    Surface(shape = RoundedCornerShape(9.dp), color = background, contentColor = color) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            AppIcon(symbol, modifier = Modifier.size(14.dp)); Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeletedPurchases(model: PurchasesModel, onDismiss: () -> Unit) {
    var erasing by remember { mutableStateOf<PurchaseList?>(null) }
    if (model.deleted.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { Text("Recently deleted", style = MaterialTheme.typography.titleLarge); Text("Kept for $KEEP_DELETED_DAYS days, photos included.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp)) }
            items(model.deleted, key = { it.id }) { list ->
                val left = KEEP_DELETED_DAYS - ChronoUnit.DAYS.between(java.time.Instant.ofEpochMilli(list.deletedAt ?: 0), java.time.Instant.now())
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(list.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${list.lines.size} items · ${left.coerceAtLeast(0)} days left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { erasing = list }) { AppIcon(AppSymbol.TRASH, "Delete ${list.name} forever", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    FilledTonalButton(onClick = { model.run { model.store.setDeleted(list.id, false) } }) { Text("Restore") }
                }
            }
        }
    }
    erasing?.let { list ->
        PocketDialog(onDismissRequest = { erasing = null }, title = { Text("Delete “${list.name}” forever?") }, text = { Text("Its items and ${list.photos.size} photos can't be brought back.") },
            dismissButton = { TextButton(onClick = { erasing = null }) { Text("Cancel") } },
            confirmButton = { TextButton(onClick = { erasing = null; model.run { model.store.deleteForever(list.id) } }) { Text("Delete forever", color = MaterialTheme.colorScheme.error) } })
    }
}
