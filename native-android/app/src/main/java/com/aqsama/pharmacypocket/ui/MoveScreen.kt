package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Many medicines on their way to another list. One that is already there is updated instead of appearing twice. */
@Composable
internal fun MoveScreen(items: List<Medicine>, sourceName: String, sourceCurrency: String, showCosts: Boolean, imported: Boolean, lists: List<MedicationList>, busy: Boolean, loadSnapshot: suspend (String) -> AppSnapshot,
    onBack: () -> Unit, onMove: (key: String, moves: List<MedicineMove>, remove: Boolean, takePrices: Boolean) -> Unit) {
    val view = LocalView.current
    var key by rememberSaveable { mutableStateOf(lists.firstOrNull()?.key) }
    var remove by rememberSaveable { mutableStateOf(true) }
    // A supplier's price list doesn't know what this pharmacy sells for.
    var takePrices by rememberSaveable { mutableStateOf(!imported) }
    val decisions = rememberSaveable(key, saver = decisionsSaver) { mutableStateMapOf() }
    var sameMoney by rememberSaveable(key) { mutableStateOf(false) }
    var deciding by rememberSaveable { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val state by produceState<Pair<AppSnapshot, Map<String, LineChoice>>?>(null, key, items) {
        value = null; problem = null
        val chosen = key ?: return@produceState
        try {
            val there = loadSnapshot(chosen)
            value = there to withContext(Dispatchers.Default) { matchMedicines(items, there.items) }
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { problem = failure.message ?: "This list could not be opened." }
    }
    val snapshot = state?.first
    val matched = state?.second.orEmpty()
    val choices = matched.mapValues { (id, found) -> when (val decided = decisions[id]) { null -> found; "new" -> LineChoice.Create; "skip" -> LineChoice.Skip; else -> LineChoice.Update(decided) } }
    val byId = remember(snapshot) { snapshot?.items.orEmpty().associateBy { it.id } }
    val moves = items.mapNotNull { item -> when (val choice = choices[item.id]) { is LineChoice.Update -> MedicineMove(item.id, choice.medicineId); LineChoice.Create -> MedicineMove(item.id, null); else -> null } }
    val ask = items.filter { matched[it.id] is LineChoice.Ask }
    val open = ask.count { choices[it.id] is LineChoice.Ask }
    val there = items.filter { matched[it.id] is LineChoice.Update }
    val fresh = items.filter { matched[it.id] is LineChoice.Create }
    val otherMoney = snapshot != null && !snapshot.currency.trim().equals(sourceCurrency.trim(), ignoreCase = true)
    val row: @Composable (Medicine) -> Unit = { item -> MoveRow(item, choices[item.id], byId, sourceCurrency, showCosts, remove, takePrices) { deciding = item.id } }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { ScreenTopBar(if (items.size == 1) "Move 1 medicine" else "Move ${items.size} medicines", onBack) }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (open > 0) Text("$open unanswered ${if (open == 1) "medicine stays" else "medicines stay"} in $sourceName.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                Button(enabled = !busy && moves.isNotEmpty() && snapshot != null && (!otherMoney || sameMoney), onClick = { Haptics.action(view); key?.let { onMove(it, moves, remove, takePrices) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(if (busy) "Saving…" else "${if (remove) "Move" else "Copy"} ${moves.size} to ${lists.firstOrNull { it.key == key }?.name.orEmpty()}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (lists.isEmpty()) { item { EmptyNote(AppSymbol.MOVE, "No other list yet", "Make another manual list from the side menu, then come back.") }; return@LazyColumn }
            item {
                Text("To", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { lists.forEach { target -> SoftChip(target.name, key == target.key) { Haptics.selection(view); key = target.key } } }
            }
            if (otherMoney) item {
                Surface(shape = RoundedCornerShape(18.dp), color = cautionContainer) { Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    OptionRow("These prices are in $sourceCurrency", "That list is priced in ${snapshot?.currency.orEmpty()}. Turn on only if both mean the same money.", sameMoney) { sameMoney = it }
                } }
            }
            item {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        OptionRow("Remove from $sourceName", if (remove) "Packs in stock move with them" else "Copies; stock already there stays as it is", remove) { remove = it }
                        OptionRow("Take the new selling prices", "Off keeps the prices that list already has", takePrices) { takePrices = it }
                    }
                }
            }
            if (snapshot == null) { item { problem?.let { Text(it, color = MaterialTheme.colorScheme.error) } ?: LinearProgressIndicator(Modifier.fillMaxWidth()) }; return@LazyColumn }
            moveSection("Is it the same medicine?", ask, row)
            moveSection("Already there, updated", there, row)
            moveSection("New there", fresh, row)
        }
    }
    deciding?.let { id ->
        val item = items.firstOrNull { it.id == id } ?: run { deciding = null; return@let }
        MatchSheet(PurchaseLine(id = item.id, name = item.name, company = item.fact(ImportField.MANUFACTURER), price = item.purchasePrice.takeIf { showCosts }), snapshot?.items.orEmpty(), (matched[id] as? LineChoice.Ask)?.suggestions.orEmpty(),
            leaveOut = "It stays in $sourceName", showCosts = showCosts, onDismiss = { deciding = null }) { decision -> Haptics.selection(view); decisions[id] = decision; deciding = null }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.moveSection(title: String, items: List<Medicine>, row: @Composable (Medicine) -> Unit) {
    if (items.isEmpty()) return
    item(key = title) { Text("$title · ${items.size}", Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground) }
    items(items.size, key = { items[it].id }) { row(items[it]) }
}

@Composable
private fun MoveRow(item: Medicine, choice: LineChoice?, there: Map<String, Medicine>, currency: String, showCosts: Boolean, remove: Boolean, takePrices: Boolean, onClick: () -> Unit) {
    val target = (choice as? LineChoice.Update)?.let { there[it.medicineId] }
    val after = target?.let { runCatching { joinMedicine(it, item, currency, remove, takePrices) }.getOrNull() }
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = if (choice is LineChoice.Ask) cautionContainer else MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content), textAlign = nameSide(item.name), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                @Composable fun line(text: String, color: androidx.compose.ui.graphics.Color = quiet) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)
                when {
                    choice is LineChoice.Ask -> line("Like “${choice.suggestions.firstNotNullOfOrNull { there[it] }?.name.orEmpty()}”. Same or new?")
                    choice is LineChoice.Skip -> line("Left out")
                    target != null && after != null -> {
                        if (productKey(target.name) != productKey(item.name)) line("Joins “${target.name}”")
                        fun change(label: String, before: String?, now: String?) = when { now == null -> null; before == null || before == now -> "$label $now"; else -> "$label $before → $now" }
                        val price = change("Sells", target.official?.let(::formatPrice), after.official?.let(::formatPrice))
                        if (price == null) line("No selling price yet", cautionColor)
                        else Text(price, style = MaterialTheme.typography.bodySmall, fontWeight = if (target.official != after.official) FontWeight.Bold else null, color = if (target.official != after.official) MaterialTheme.colorScheme.onSurface else quiet)
                        if (showCosts) change("Purchase price", target.purchasePrice?.let { formatAmount(it) }, after.purchasePrice?.let { formatAmount(it) })?.let { line(it) }
                        change("Stock", target.quantity?.toString(), after.quantity?.toString())?.let { line(it) }
                        change("Expires", target.expiry?.let(::formatMonth), after.expiry?.let(::formatMonth))?.let { line(it) }
                    }
                    item.official == null -> line("No selling price yet", cautionColor)
                    else -> line(listOfNotNull("Sells ${formatPrice(item.official)}", item.quantity?.let { "$it in stock" }).joinToString(" · "))
                }
            }
            AppIcon(AppSymbol.NEXT, "Choose the medicine", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
