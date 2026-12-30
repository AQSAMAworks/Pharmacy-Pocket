package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal

internal val decisionsSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, String>, String>(
    save = { map -> map.flatMap { listOf(it.key, it.value) } }, restore = { parts -> mutableStateMapOf<String, String>().apply { parts.chunked(2).forEach { put(it[0], it[1]) } } })

/** Where a purchase goes when it should become a medicine list of its own. */
internal const val NEW_LIST_KEY = "new"

/** The last look before a purchase becomes stock. What the app is unsure about waits for an answer and is left out until then. */
@Composable
internal fun ApplyPurchaseScreen(list: PurchaseList, purchases: List<PurchaseList>, lists: List<MedicationList>, initialKey: String, busy: Boolean, loadSnapshot: suspend (String) -> AppSnapshot,
    onBack: () -> Unit, onApply: (key: String, plan: ApplyPlan, newName: String) -> Unit) {
    val view = LocalView.current
    val manual = lists.filter { !it.imported }
    var key by rememberSaveable { mutableStateOf(initialKey.takeIf { wanted -> manual.any { it.key == wanted } } ?: NEW_LIST_KEY) }
    var newName by rememberSaveable { mutableStateOf(list.name) }
    val making = key == NEW_LIST_KEY
    var addQuantity by rememberSaveable { mutableStateOf(true) }
    var spreadBonus by rememberSaveable { mutableStateOf(false) }
    var showNew by rememberSaveable(key) { mutableStateOf(key == NEW_LIST_KEY) }
    // A decision is a medicine ID, or one of the two words below.
    val decisions = rememberSaveable(key, saver = decisionsSaver) { mutableStateMapOf() }
    val prices = rememberSaveable(key, saver = decisionsSaver) { mutableStateMapOf() }
    var pricing by rememberSaveable { mutableStateOf<String?>(null) }
    var deciding by rememberSaveable { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val state by produceState<Pair<AppSnapshot, Map<String, LineChoice>>?>(null, key, list) {
        value = null
        try {
            val snapshot = loadSnapshot(key)
            value = snapshot to withContext(Dispatchers.Default) { matchLines(list.waiting, snapshot.items, rememberedMatches(purchases, key)) }
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { problem = failure.message ?: "This list could not be opened." }
    }
    val snapshot = state?.first
    val matched = state?.second.orEmpty()
    val choices = matched.mapValues { (id, found) -> when (val decided = decisions[id]) { null -> found; "new" -> LineChoice.Create; "skip" -> LineChoice.Skip; else -> LineChoice.Update(decided) } }
    val byId = remember(snapshot) { snapshot?.items.orEmpty().associateBy { it.id } }
    val included = choices.values.count { it is LineChoice.Create || it is LineChoice.Update }
    val ask = list.waiting.filter { matched[it.id] is LineChoice.Ask }
    val open = ask.count { choices[it.id] is LineChoice.Ask }
    val updates = list.waiting.filter { matched[it.id] is LineChoice.Update }
    val fresh = list.waiting.filter { matched[it.id] is LineChoice.Create || matched[it.id] is LineChoice.Skip }
    // Two names for one currency are common, so the person decides; two currencies must never mix unnoticed.
    var sameMoney by rememberSaveable(key) { mutableStateOf(false) }
    val otherMoney = snapshot != null && !snapshot.currency.trim().equals(list.currency.trim(), ignoreCase = true)
    val options = ApplyOptions(addQuantity, spreadBonus)
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { ScreenTopBar("Add to medicines", onBack) }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (open > 0) Text("$open unanswered ${if (open == 1) "row stays" else "rows stay"} on the purchase list for later.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                Button(enabled = !busy && included > 0 && snapshot != null && (!otherMoney || sameMoney) && (!making || newName.isNotBlank()), onClick = { Haptics.action(view); onApply(key, planPurchase(list, choices, snapshot?.items.orEmpty(), options, prices.mapNotNull { (id, price) -> price.toLongOrNull()?.let { id to it } }.toMap()), newName.trim()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(if (busy) "Saving…" else if (making) "Make a list of $included ${if (included == 1) "item" else "items"}" else "Add $included ${if (included == 1) "item" else "items"}")
                }
            }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftChip("New list", making) { Haptics.selection(view); key = NEW_LIST_KEY }
                    manual.forEach { target -> SoftChip(target.name, key == target.key) { Haptics.selection(view); key = target.key } }
                }
            }
            if (making) item { FormField("List name", newName, { newName = it.take(100) }) }
            if (otherMoney) item {
                Surface(shape = RoundedCornerShape(18.dp), color = cautionContainer) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        OptionRow("This invoice is in ${list.currency}", "Your medicines are priced in ${snapshot?.currency.orEmpty()}. Turn on only if both mean the same money.", sameMoney) { sameMoney = it }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        OptionRow("Add to stock", if (making) "Quantity and bonus become what each medicine has" else "Quantity and bonus are added to what each medicine has", addQuantity) { addQuantity = it }
                        if (list.waiting.any { (it.bonus ?: 0) > 0 }) OptionRow("Spread the bonus over the cost", "12 for the price of 10 makes each one cheaper", spreadBonus) { spreadBonus = it }
                    }
                }
            }
            item { Text(if (making) "The items become a medicine list of their own, linked to this invoice and its photos. Set selling prices here or later, then move them to any other list." else "Purchase price, manufacturer, dates and strips are filled in. Your names and notes stay, and so do selling prices unless you change one here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (snapshot == null) { item { problem?.let { Text(it, color = MaterialTheme.colorScheme.error) } ?: LinearProgressIndicator(Modifier.fillMaxWidth()) }; return@LazyColumn }
            section("Is it the same medicine?", ask) { line -> MatchRow(line, choices[line.id], byId, options, question = true, prices[line.id]?.toLongOrNull(), { pricing = line.id }) { deciding = line.id } }
            section("Updates", updates) { line -> MatchRow(line, choices[line.id], byId, options, question = false, prices[line.id]?.toLongOrNull(), { pricing = line.id }) { deciding = line.id } }
            if (fresh.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().toggleable(showNew, role = Role.Button) { showNew = it }.padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("New · ${fresh.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        AppIcon(if (showNew || fresh.size <= 6) AppSymbol.COLLAPSE else AppSymbol.EXPAND, if (showNew) "Hide new items" else "Show new items", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (showNew || fresh.size <= 6) items(fresh, key = { it.id }) { line -> MatchRow(line, choices[line.id], byId, options, question = false, prices[line.id]?.toLongOrNull(), { pricing = line.id }) { deciding = line.id } }
            }
        }
    }
    pricing?.let { id ->
        val line = list.waiting.firstOrNull { it.id == id } ?: run { pricing = null; return@let }
        val medicine = (choices[id] as? LineChoice.Update)?.let { byId[it.medicineId] }
        val cost = unitCost(line, options); val now = medicine?.official ?: line.sellingPrice; val currency = snapshot?.currency ?: list.currency
        SellingPriceDialog(currency, { prices[id] = it.toString() }, onDismiss = { pricing = null }, initial = prices[id]?.toLongOrNull() ?: now, name = medicine?.name ?: line.name, cost = cost,
            suggestion = priceKeepingMargin(now, medicine?.purchasePrice, cost, currency))
    }
    deciding?.let { id ->
        val line = list.waiting.firstOrNull { it.id == id } ?: run { deciding = null; return@let }
        MatchSheet(line, snapshot?.items.orEmpty(), (matched[id] as? LineChoice.Ask)?.suggestions.orEmpty(), onDismiss = { deciding = null }) { decision -> Haptics.selection(view); if (decisions[id] != decision) prices.remove(id); decisions[id] = decision; deciding = null }
    }
}

private fun LazyListScope.section(title: String, lines: List<PurchaseLine>, row: @Composable (PurchaseLine) -> Unit) {
    if (lines.isEmpty()) return
    item(key = title) { Text("$title · ${lines.size}", Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground) }
    items(lines, key = { it.id }) { row(it) }
}

@Composable
internal fun OptionRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge); Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(checked, null)
    }
}

@Composable
private fun MatchRow(line: PurchaseLine, choice: LineChoice?, medicines: Map<String, Medicine>, options: ApplyOptions, question: Boolean, newPrice: Long?, onPrice: () -> Unit, onClick: () -> Unit) {
    val medicine = (choice as? LineChoice.Update)?.let { medicines[it.medicineId] }
    val cost = unitCost(line, options)
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = if (question && choice is LineChoice.Ask) cautionContainer else MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(line.name, style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                Text(when {
                    choice is LineChoice.Ask -> "Like “${choice.suggestions.firstNotNullOfOrNull { medicines[it] }?.name.orEmpty()}”. Same or new?"
                    choice is LineChoice.Skip -> "Left out"
                    medicine != null && productKey(medicine.name) != productKey(line.name) -> "Goes to “${medicine.name}”"
                    choice is LineChoice.Create -> "New medicine · ${line.units} × ${cost?.let { formatAmount(it) } ?: "?"}"
                    else -> "Stock ${medicine?.quantity ?: 0} → ${(medicine?.quantity ?: 0) + if (options.addQuantity) line.units else 0}"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (medicine != null && cost != null) {
                    val before = medicine.purchasePrice
                    val change = before?.let { cost.compareTo(it) } ?: 0
                    Text(if (before == null || change == 0) "Purchase price ${formatAmount(cost)}" else "Purchase price ${formatAmount(before)} → ${formatAmount(cost)} ${if (change > 0) "▲" else "▼"}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                        color = if (change > 0) cautionColor else MaterialTheme.colorScheme.onSurface)
                }
                // An expiry date never changes without being said.
                val arriving = looseMonth(line.expiry)
                if (choice is LineChoice.Update || choice is LineChoice.Create) {
                    val old = medicine?.expiry
                    val kept = medicine?.let { applyLine(line, it, options).expiry }
                    val text = when {
                        arriving == null -> null
                        old == null -> "Expires ${formatMonth(arriving)}"
                        kept == old && old != arriving -> "Keeps ${formatMonth(old)}, older packs first"
                        old == arriving -> null
                        else -> "Expires ${formatMonth(old)} → ${formatMonth(arriving)}"
                    }
                    val alert = expiresSoon(arriving) || old != null && arriving != null && arriving < old
                    text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (expiresNow(arriving)) MaterialTheme.colorScheme.error else if (alert) cautionColor else MaterialTheme.colorScheme.onSurfaceVariant) }
                    val price = newPrice ?: medicine?.official ?: line.sellingPrice
                    val loses = price != null && cost != null && cost >= BigDecimal(price)
                    TextButton(onClick = onPrice, contentPadding = PaddingValues(0.dp), colors = if (loses) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) {
                        Text(when {
                            price == null -> "Set your selling price"
                            loses -> "Sells ${formatPrice(price)}, no profit"
                            cost != null -> "Sells ${formatPrice(price)} · profit ${formatAmount(BigDecimal(price).subtract(cost))}"
                            else -> "Sells ${formatPrice(price)}"
                        })
                        Spacer(Modifier.width(6.dp)); AppIcon(AppSymbol.EDIT, "Change the selling price", Modifier.size(16.dp))
                    }
                }
            }
            AppIcon(AppSymbol.NEXT, "Choose the medicine", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MatchSheet(line: PurchaseLine, medicines: List<Medicine>, suggestions: List<String>, leaveOut: String = "It stays on the purchase list", showCosts: Boolean = true, onDismiss: () -> Unit, onDecide: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(query, suggestions, medicines) {
        val words = normalizeSearch(query.trim()).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) suggestions.mapNotNull { id -> medicines.firstOrNull { it.id == id } }
        else medicines.asSequence().filter { item -> val name = normalizeSearch(item.name); words.all { it in name } }.take(30).toList()
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text(line.name, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth())
                Text(listOf(line.company, line.price?.let { "cost ${formatAmount(it)}" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { SheetRow(AppSymbol.ADD, "Add as a new medicine") { onDecide("new") } }
            item { SheetRow(AppSymbol.CLOSE, "Leave it out", leaveOut) { onDecide("skip") } }
            if (shown.isNotEmpty()) item { Text(if (query.isBlank()) "Or it is one of these" else "Choose the medicine", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(shown, key = { it.id }) { item -> SheetRow(AppSymbol.PILL, item.name, listOfNotNull(item.purchasePrice?.takeIf { showCosts }?.let { "cost ${formatAmount(it)}" }, item.official?.let { "sells ${formatPrice(it)}" }, item.quantity?.let { "$it in stock" }).joinToString(" · ").ifEmpty { null }) { onDecide(item.id) } }
            item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, placeholder = { Text("Find another medicine") }, leadingIcon = { AppIcon(AppSymbol.SEARCH) }, shape = RoundedCornerShape(16.dp)) }
        }
    }
}
