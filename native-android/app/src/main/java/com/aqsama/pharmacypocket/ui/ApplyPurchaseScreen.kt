package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    /** Prices typed here by row. They outlive a change of list and a step back. */
    prices: MutableMap<String, String>, onBack: () -> Unit, onApply: (key: String, plan: ApplyPlan, newName: String) -> Unit) {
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
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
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
    fun medicineOf(line: PurchaseLine) = (choices[line.id] as? LineChoice.Update)?.let { byId[it.medicineId] }
    fun priceOf(line: PurchaseLine): Long? = prices[line.id]?.toLongOrNull() ?: medicineOf(line)?.official ?: line.sellingPrice
    val arriving = list.waiting.filter { choices[it.id] is LineChoice.Create || choices[it.id] is LineChoice.Update }
    val unpriced = arriving.count { priceOf(it) == null }
    val losing = arriving.count { line -> priceOf(line)?.let { price -> unitCost(line, options)?.let { it > BigDecimal(price) } } == true }
    val decide: (String, String) -> Unit = { id, decision -> Haptics.selection(view); if (decisions[id] != decision) prices.remove(id); decisions[id] = decision }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { ScreenTopBar("Add to medicines", onBack) }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (open > 0) Text("$open unanswered ${if (open == 1) "row stays" else "rows stay"} on the purchase list for later.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                PriceCheck(unpriced, losing)
                Button(enabled = !busy && included > 0 && snapshot != null && (!otherMoney || sameMoney) && (!making || newName.isNotBlank()), onClick = { Haptics.action(view); onApply(key, planPurchase(list, choices, snapshot?.items.orEmpty(), options, prices.filterKeys { id -> list.lines.any { it.id == id } }.mapNotNull { (id, price) -> price.toLongOrNull()?.let { id to it } }.toMap()), newName.trim()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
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
                val hasBonus = list.waiting.any { (it.bonus ?: 0) > 0 }
                OptionsCard(listOfNotNull(if (addQuantity) "Adds to stock" else "Stock stays as it is", if (hasBonus) if (spreadBonus) "bonus spread over the cost" else "bonus not spread" else null).joinToString(" · "), optionsOpen, { optionsOpen = !optionsOpen }) {
                    OptionRow("Add to stock", if (making) "Quantity and bonus become what each medicine has" else "Quantity and bonus are added to what each medicine has", addQuantity) { addQuantity = it }
                    if (hasBonus) OptionRow("Spread the bonus over the cost", "12 for the price of 10 makes each one cheaper", spreadBonus) { spreadBonus = it }
                    Text(if (making) "The list stays linked to this invoice and its photos. Set prices here or later, then move everything to another list." else "Purchase price, manufacturer, dates and strips are filled in. Your names, notes and selling prices stay unless you change them here.", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (snapshot == null) { item { problem?.let { Text(it, color = MaterialTheme.colorScheme.error) } ?: LinearProgressIndicator(Modifier.fillMaxWidth()) }; return@LazyColumn }
            section("Is it the same medicine?", ask) { line -> MatchRow(line, choices[line.id], byId, options, priceOf(line), { pricing = line.id }, { decide(line.id, it) }) { deciding = line.id } }
            section("Updates", updates) { line -> MatchRow(line, choices[line.id], byId, options, priceOf(line), { pricing = line.id }, { decide(line.id, it) }) { deciding = line.id } }
            if (fresh.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().toggleable(showNew, role = Role.Button) { showNew = it }.padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("New · ${fresh.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        AppIcon(if (showNew || fresh.size <= 6) AppSymbol.COLLAPSE else AppSymbol.EXPAND, if (showNew) "Hide new items" else "Show new items", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (showNew || fresh.size <= 6) items(fresh, key = { it.id }) { line -> MatchRow(line, choices[line.id], byId, options, priceOf(line), { pricing = line.id }, { decide(line.id, it) }) { deciding = line.id } }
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
        MatchSheet(line, snapshot?.items.orEmpty(), (matched[id] as? LineChoice.Ask)?.suggestions.orEmpty(), onDismiss = { deciding = null }) { decision -> decide(id, decision); deciding = null }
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

/** What will happen, in one line. The switches behind it are changed rarely. */
@Composable
internal fun OptionsCard(summary: String, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(if (open) "Close" else "Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (open) Column(Modifier.padding(horizontal = 14.dp)) { content() }
        }
    }
}

/** Said above the button, because each of these is a sale that goes wrong later. */
@Composable
internal fun PriceCheck(unpriced: Int, losing: Int) {
    if (unpriced == 0 && losing == 0) return
    Text(listOfNotNull(if (unpriced > 0) "$unpriced without a price" else null, if (losing > 0) "$losing ${if (losing == 1) "sells" else "sell"} at a loss" else null).joinToString(" · "), Modifier.padding(bottom = 6.dp),
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (losing > 0) MaterialTheme.colorScheme.error else cautionColor)
}

/** One fact: its label in a column that never moves, then what it was, then what it becomes. */
@Composable
internal fun ChangeLine(label: String, before: String?, now: String, color: Color? = null, inset: androidx.compose.ui.unit.Dp = 0.dp, note: String? = null, noteColor: Color? = null) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.padding(start = inset).width(96.dp - inset).alignByBaseline(), fontSize = 14.sp, lineHeight = 20.sp, color = quiet)
        Text(androidx.compose.ui.text.buildAnnotatedString {
            if (before != null && before != now) { append(before); append(" → ") }
            pushStyle(androidx.compose.ui.text.SpanStyle(color = color ?: MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)); append(now); pop()
            if (note != null) { pushStyle(androidx.compose.ui.text.SpanStyle(color = noteColor ?: quiet)); append("  $note"); pop() }
        }, Modifier.weight(1f).alignByBaseline(), fontSize = 15.sp, lineHeight = 21.sp, color = quiet, style = TextStyle(textDirection = TextDirection.Ltr))
    }
}

/** Two buttons settle most questions without opening anything. */
@Composable
internal fun SameOrNew(choice: LineChoice.Ask, medicines: Map<String, Medicine>, onDecide: (String) -> Unit) {
    val near = choice.suggestions.firstNotNullOfOrNull { medicines[it] } ?: return
    Text("Looks like “${near.name}”", fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurface)
    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { onDecide(near.id) }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Same") }
        OutlinedButton(onClick = { onDecide("new") }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("New") }
    }
}

@Composable
internal fun ReviewRow(name: String, asking: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = if (asking) cautionContainer else MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, textAlign = nameSide(name), style = TextStyle(textDirection = TextDirection.Content), color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                content()
            }
            AppIcon(AppSymbol.NEXT, "Choose the medicine", Modifier.size(18.dp).align(Alignment.CenterVertically), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MatchRow(line: PurchaseLine, choice: LineChoice?, medicines: Map<String, Medicine>, options: ApplyOptions, price: Long?, onPrice: () -> Unit, onDecide: (String) -> Unit, onClick: () -> Unit) {
    val medicine = (choice as? LineChoice.Update)?.let { medicines[it.medicineId] }
    val cost = unitCost(line, options)
    ReviewRow(line.name, choice is LineChoice.Ask, onClick) {
        when (choice) {
            is LineChoice.Ask -> SameOrNew(choice, medicines, onDecide)
            is LineChoice.Skip -> Text("Left out", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                if (medicine != null && productKey(medicine.name) != productKey(line.name)) Text("Goes to “${medicine.name}”", fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // The price first: it is the one thing here that is the pharmacist's to say.
                val profit = price?.let { cost?.let { spent -> BigDecimal(price).subtract(spent) } }
                Surface(onClick = onPrice, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Row(Modifier.heightIn(min = 48.dp).padding(end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Price", Modifier.padding(start = 10.dp).width(86.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                        Column(Modifier.weight(1f)) {
                            Text(if (price == null) "Set the price" else if (medicine?.official != null && medicine.official != price) "${formatPrice(medicine.official)} → ${formatPrice(price)}" else formatPrice(price), fontSize = if (price == null) 15.sp else 19.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, style = TextStyle(textDirection = TextDirection.Ltr))
                            profitNote(price, cost)?.let { Text(it, fontSize = 13.sp, color = if ((profit?.signum() ?: 1) <= 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        AppIcon(AppSymbol.EDIT, "Change the selling price", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val edge = 10.dp
                if (cost != null) {
                    val before = medicine?.purchasePrice
                    val change = before?.let { cost.compareTo(it) } ?: 0
                    ChangeLine("Purchase", before?.takeIf { change != 0 }?.let { formatAmount(it) }, formatAmount(cost), if (change > 0) cautionColor else null, edge, if (change > 0) "▲" else if (change < 0) "▼" else null, if (change > 0) cautionColor else null)
                }
                val stock = medicine?.quantity
                if (options.addQuantity) ChangeLine("In stock", (stock ?: 0).takeIf { medicine != null }?.toString(), "${(stock ?: 0) + line.units}", inset = edge) else stock?.let { ChangeLine("In stock", null, "$it", inset = edge) }
                // An expiry date never changes without being said.
                val arriving = looseMonth(line.expiry); val old = medicine?.expiry
                val kept = if (medicine != null && arriving != null) applyLine(line, medicine, options).expiry else arriving
                if (kept != null && arriving != null) ChangeLine("Expires", old?.let(::formatMonth), formatMonth(kept), if (expiresNow(kept)) MaterialTheme.colorScheme.error else if (expiresSoon(kept) || old != null && kept < old) cautionColor else null, edge,
                    if (kept != arriving) "older packs first" else null)
            }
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
