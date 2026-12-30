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
import androidx.compose.ui.unit.sp
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    var deciding by rememberSaveable { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val state by produceState<Pair<AppSnapshot, Map<String, LineChoice>>?>(null, key, items) {
        value = null; problem = null
        val chosen = key ?: return@produceState
        try {
            val there = loadSnapshot(chosen)
            value = there to withContext(Dispatchers.Default) { matchMedicines(items, there.items, onEach = { ensureActive() }) }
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
    // A supplier's list knows no selling price of ours, and its second price is a cost.
    fun joined(item: Medicine, targetId: String?): Medicine? = targetId?.let(byId::get)?.let { target -> runCatching { joinMedicine(target, item, sourceCurrency, remove, takePrices) }.getOrNull() } ?: item.takeIf { targetId == null }
    val row: @Composable (Medicine) -> Unit = { item ->
        val choice = choices[item.id]
        val after = remember(item, choice, byId, remove, takePrices) { if (choice is LineChoice.Update || choice == LineChoice.Create) joined(item, (choice as? LineChoice.Update)?.medicineId) else null }
        MoveRow(item, choice, byId, after, showCosts, { Haptics.selection(view); decisions[item.id] = it }) { deciding = item.id }
    }
    // Whole lists move too, so everything that is counted is counted away from the screen.
    val check by produceState(0 to 0, moves, byId, remove, takePrices) {
        value = withContext(Dispatchers.Default) {
            val bySource = items.associateBy { it.id }
            var unpriced = 0; var losing = 0
            moves.forEach { move -> ensureActive(); bySource[move.sourceId]?.let { joined(it, move.targetId) }?.let { if (it.official == null) unpriced++; if (losesMoney(it)) losing++ } }
            unpriced to losing
        }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { ScreenTopBar(if (items.size == 1) "Move 1 medicine" else "Move ${items.size} medicines", onBack) }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (open > 0) Text("$open unanswered ${if (open == 1) "medicine stays" else "medicines stay"} in $sourceName.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                if (snapshot != null) PriceCheck(check.first, if (showCosts) check.second else 0)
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
                OptionsCard("${if (remove) "Removes them from $sourceName" else "Copies, and $sourceName keeps them"} · ${if (takePrices) "takes the new prices" else "keeps the prices there"}", optionsOpen, { optionsOpen = !optionsOpen }) {
                    OptionRow("Remove from $sourceName", if (remove) "Packs in stock move with them" else "Copies; stock already there stays as it is", remove) { remove = it }
                    OptionRow("Take the new selling prices", "Off keeps the prices that list already has", takePrices) { takePrices = it }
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
private fun MoveRow(item: Medicine, choice: LineChoice?, there: Map<String, Medicine>, after: Medicine?, showCosts: Boolean, onDecide: (String) -> Unit, onClick: () -> Unit) {
    val target = (choice as? LineChoice.Update)?.let { there[it.medicineId] }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    ReviewRow(item.name, choice is LineChoice.Ask, onClick) {
        when {
            choice is LineChoice.Ask -> SameOrNew(choice, there, onDecide)
            choice is LineChoice.Skip -> Text("Left out", fontSize = 14.sp, color = quiet)
            after != null -> {
                if (target != null && productKey(target.name) != productKey(item.name)) Text("Joins “${target.name}”", fontSize = 14.sp, lineHeight = 20.sp, color = quiet)
                val loss = showCosts && losesMoney(after)
                if (after.official == null) ChangeLine("Price", null, "None yet", cautionColor)
                else ChangeLine("Price", target?.official?.let(::formatPrice), formatPrice(after.official), if (loss) MaterialTheme.colorScheme.error else null, note = if (loss) profitNote(after.official, after.purchasePrice) else null, noteColor = MaterialTheme.colorScheme.error)
                // For one that is already there, only what changes. The rest would be read for nothing.
                fun changed(before: String?, now: String?) = now != null && (target == null || before != now)
                if (showCosts) { val before = target?.purchasePrice?.let { formatAmount(it) }; val now = after.purchasePrice?.let { formatAmount(it) }; if (now != null && changed(before, now)) ChangeLine("Purchase", before, now) }
                val stock = after.quantity?.toString(); if (stock != null && changed(target?.quantity?.toString(), stock)) ChangeLine("In stock", target?.let { (it.quantity ?: 0).toString() }, stock)
                val expires = after.expiry?.let(::formatMonth); if (expires != null && changed(target?.expiry?.let(::formatMonth), expires)) ChangeLine("Expires", target?.expiry?.let(::formatMonth), expires, if (expiresSoon(after.expiry)) cautionColor else null)
                if (target != null && target.official != after.official && target.ownStripPrice != null && target.ownStripPrice == after.ownStripPrice) Text("Strip price stays ${formatPrice(target.ownStripPrice)}", fontSize = 14.sp, color = cautionColor)
            }
        }
    }
}

private fun losesMoney(item: Medicine): Boolean = item.official?.let { price -> item.purchasePrice?.let { it > java.math.BigDecimal(price) } } == true
