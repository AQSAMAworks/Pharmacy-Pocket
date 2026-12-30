package com.aqsama.pharmacypocket.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aqsama.pharmacypocket.data.*

private data class MedicineSection(
    val key: String,
    val groupKey: String,
    val title: String,
    val category: String,
    val count: Int,
)

private sealed interface HomeRow {
    val key: String
    data class Header(val section: MedicineSection) : HomeRow {
        override val key = "header:${section.key}"
    }
    data class Item(val item: Medicine, val first: Boolean, val last: Boolean) : HomeRow {
        override val key = "medicine:${item.id}"
    }
}

private fun buildRows(items: List<Medicine>): List<HomeRow> = buildList {
    var offset = 0
    var run = 0
    while (offset < items.size) {
        val first = items[offset]
        val key = subcategoryKey(first.subcategory)
        var end = offset + 1
        while (end < items.size && items[end].category == first.category && subcategoryKey(items[end].subcategory) == key) end++
        val section = MedicineSection("run:${run++}:${first.category}:$key", key, subcategoryLabel(first.subcategory), first.category, end - offset)
        add(HomeRow.Header(section))
        for (index in offset until end) add(HomeRow.Item(items[index], index == offset, index == end - 1))
        offset = end
    }
}

/** What narrows the list. Kept above the screen, so the dock can set it from anywhere. */
@Stable
internal class HomeState(category: String = "all", subcategory: String? = null, sort: MedicineSort = MedicineSort.DEFAULT, query: String = "", favorites: Boolean = false, attention: Attention? = null, searching: Boolean = false, selected: Set<String>? = null) {
    var category by mutableStateOf(category)
    var subcategory by mutableStateOf(subcategory)
    var sort by mutableStateOf(sort)
    var query by mutableStateOf(query)
    var favorites by mutableStateOf(favorites)
    var attention by mutableStateOf(attention)
    var searching by mutableStateOf(searching)
    /** The medicines chosen to be moved or deleted together; null while nothing is being chosen. */
    var selected by mutableStateOf(selected)

    val narrowed: Boolean get() = category != "all" || subcategory != null || query.isNotBlank() || favorites || attention != null
    fun clear() { category = "all"; subcategory = null; query = ""; searching = false; favorites = false; attention = null }
    fun show(favorites: Boolean = false, attention: Attention? = null) { clear(); this.favorites = favorites; this.attention = attention }

    companion object {
        val Saver = listSaver<HomeState, String>(
            save = { listOf(it.category, it.subcategory ?: "\u0000", it.sort.name, it.query, it.favorites.toString(), it.attention?.name.orEmpty(), it.searching.toString()) + it.selected?.let { ids -> listOf("selecting") + ids }.orEmpty() },
            restore = { v -> HomeState(v[0], v[1].takeUnless { it == "\u0000" }, runCatching { MedicineSort.valueOf(v[2]) }.getOrDefault(MedicineSort.DEFAULT), v[3], v[4].toBoolean(), Attention.entries.firstOrNull { it.name == v[5] }, v[6].toBoolean(), if (v.size > 7) v.drop(8).toSet() else null) },
        )
    }
}

/** The medicine list. Search, categories and adding sit under the thumb; the top only says where you are. */
@Composable
internal fun HomeScreen(
    snapshot: AppSnapshot,
    state: HomeState,
    dock: DockModel,
    listName: String,
    imported: Boolean,
    indexModel: HomeIndexViewModel,
    onLists: () -> Unit,
    onOpenMedicine: (String) -> Unit,
    onMore: (Medicine) -> Unit,
    onToggleFavorite: (Medicine) -> Unit,
    onSavePrice: suspend (String, Long) -> Unit,
    onSetLargeText: (Boolean) -> Unit,
    onSetShowCosts: (Boolean) -> Unit,
    onShare: (List<Medicine>) -> Unit,
    onAddFromSearch: (String) -> Unit,
    onPasteList: () -> Unit,
    loadPhoto: suspend (String) -> ByteArray?,
    photoVersions: Map<String, Int>,
    /** Null where medicines of several lists are shown together. */
    onMoveSelected: (() -> Unit)?,
    onTrashSelected: (List<String>) -> Unit,
    /** The one invoice this list was made from. */
    invoice: PurchaseList?,
    onOpenInvoice: () -> Unit,
    onDeleteList: (() -> Unit)?,
) {
    val view = LocalView.current
    val listState = rememberLazyListState()
    var controlsOpen by rememberSaveable { mutableStateOf(false) }
    val sortedIndexState by indexModel.index.collectAsStateWithLifecycle()
    LaunchedEffect(snapshot.items, state.sort) { indexModel.update(snapshot.items, state.sort) }
    val sortedIndex = sortedIndexState.orEmpty()
    val subcategories = remember(sortedIndex, state.category) { listSubcategories(sortedIndex, state.category) }

    LaunchedEffect(snapshot.categories, state.category) {
        if (state.category != "all" && snapshot.categories.none { it.id == state.category }) { state.category = "all"; state.subcategory = null }
    }
    LaunchedEffect(subcategories, state.subcategory) {
        if (sortedIndexState != null && state.subcategory != null && subcategories.none { it.key == state.subcategory }) state.subcategory = null
    }
    val filters = MedicineFilters(state.category, state.subcategory, state.favorites, state.attention)
    val visible = remember(sortedIndex, filters, state.query) { filterSortedMedicines(sortedIndex, filters, state.query) }
    val rows = remember(visible) { buildRows(visible) }
    val categoryCounts = remember(snapshot.items) { snapshot.items.groupingBy { it.category }.eachCount() + ("all" to snapshot.items.size) }

    val filterKey = "$filters|${state.sort.name}|${state.query}"
    var lastFilterKey by rememberSaveable { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (filterKey != lastFilterKey) { lastFilterKey = filterKey; if (listState.firstVisibleItemIndex > 0) listState.scrollToItem(0) }
    }
    val selected = state.selected
    BackHandler(selected != null && !state.searching) { state.selected = null }
    BackHandler(selected == null && state.narrowed || state.searching) {
        if (state.searching || state.query.isNotEmpty()) { state.query = ""; state.searching = false } else state.clear()
    }

    DockScaffold(dock, state.query, { state.query = it }, state.searching, { state.searching = it },
        topBar = {
            if (selected != null) {
                val all = visible.isNotEmpty() && visible.all { it.id in selected }
                Surface(color = MaterialTheme.colorScheme.background) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { state.selected = null }) { AppIcon(AppSymbol.CLOSE, "Stop selecting") }
                        Text("${selected.size} selected", Modifier.weight(1f).padding(horizontal = 4.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                        IconButton(onClick = { state.searching = true }) { AppIcon(AppSymbol.SEARCH, "Search while selecting") }
                        TextButton(onClick = { Haptics.selection(view); val shown = visible.mapTo(hashSetOf()) { it.id }; state.selected = if (all) selected - shown else selected + shown }) { Text(if (all) "None" else "All") }
                    }
                }
            } else MainTopBar(listName, when {
                sortedIndexState == null -> "Preparing list…"
                visible.size != snapshot.items.size -> "${visible.size} of ${snapshot.items.size} medicines"
                else -> "${visible.size} ${if (visible.size == 1) "medicine" else "medicines"}"
            }, onLists, dock.attention) {
                TopToggle(if (state.favorites) AppSymbol.STAR_FILLED else AppSymbol.STAR, if (state.favorites) "Favorites only, on" else "Show favorites only", state.favorites) { state.favorites = !state.favorites }
                TopToggle(AppSymbol.SETTINGS, "Sort and display", state.sort != MedicineSort.DEFAULT) { controlsOpen = true }
            }
        },
        above = {
            CategoryChips(snapshot, state, categoryCounts, if (imported) emptyList() else subcategories.map { it.key to it.label }, onSelect = { Haptics.selection(view); state.category = it; state.subcategory = null }, onSubcategory = { Haptics.selection(view); state.subcategory = it })
        },
        actions = if (selected == null) null else {
            {
                Button(onClick = { onMoveSelected?.invoke() }, enabled = selected.isNotEmpty() && onMoveSelected != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { AppIcon(AppSymbol.MOVE, modifier = Modifier.size(20.dp)); Spacer(Modifier.size(8.dp)); Text("Move or copy", maxLines = 1) }
                TextButton(onClick = { onTrashSelected(selected.toList()) }, enabled = selected.isNotEmpty(), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.heightIn(min = 48.dp)) { AppIcon(AppSymbol.TRASH, modifier = Modifier.size(20.dp)); Spacer(Modifier.size(6.dp)); Text("Trash", maxLines = 1) }
            }
        },
    ) { padding ->
        // An empty list would forget how far it was scrolled.
        if (sortedIndexState == null) { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(padding).padding(16.dp)); return@DockScaffold }
        LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp)) {
            if (invoice != null && selected == null) item(key = "invoice") {
                Surface(onClick = onOpenInvoice, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppIcon(AppSymbol.RECEIPT, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text("The invoice of this list", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            Text(listOfNotNull(formatDay(invoice.date), invoice.photos.size.takeIf { it > 0 }?.let { if (it == 1) "1 photo" else "$it photos" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AppIcon(AppSymbol.NEXT, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }
            state.attention?.let { attention ->
                item(key = "attention") {
                    Surface(shape = RoundedCornerShape(16.dp), color = cautionContainer, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(when (attention) { Attention.NO_PRICE -> "No selling price yet"; Attention.EXPIRING -> "Expired, or expiring within $EXPIRY_SOON_MONTHS months"; Attention.OUT_OF_STOCK -> "Counted, and none left" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            TextButton(onClick = { state.attention = null }) { Text("Show all") }
                        }
                    }
                }
            }
            if (rows.isEmpty()) item(key = "empty") {
                if (snapshot.items.isEmpty()) EmptyNote(AppSymbol.PILL, "Nothing here yet", "Add a medicine with +, paste a list, or add a purchase and its items come here with their cost.") {
                    androidx.compose.material3.OutlinedButton(onClick = onPasteList, modifier = Modifier.padding(top = 8.dp)) { AppIcon(AppSymbol.PASTE, modifier = Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Paste a list") }
                    onDeleteList?.let { TextButton(onClick = it) { Text("Delete this empty list") } }
                } else EmptyNote(AppSymbol.SEARCH, "No medicines found", if (state.query.isBlank()) "Nothing matches these filters." else "Nothing matches “${state.query.trim()}”.") {
                    if (state.category != "all" || state.subcategory != null || state.favorites || state.attention != null) TextButton(onClick = { val query = state.query; val searching = state.searching; state.clear(); state.query = query; state.searching = searching }) { Text(if (state.query.isBlank()) "Clear filters" else "Search the whole list") }
                    if (state.query.isNotBlank() && !imported) TextButton(onClick = { onAddFromSearch(state.query.trim()) }) { Text("Add “${state.query.trim().take(40)}”") }
                }
            } else {
                items(rows, key = { it.key }, contentType = { it::class }) { row ->
                    when (row) {
                        is HomeRow.Header -> SectionHeading(row.section, snapshot)
                        is HomeRow.Item -> Box(Modifier.padding(bottom = 2.dp)) {
                            MedicineCard(
                                item = row.item, category = categoryById(row.item.category, snapshot.categories), large = snapshot.largeText, currency = snapshot.currency,
                                first = row.first, last = row.last,
                                onOpen = {
                                    if (selected == null) { Haptics.action(view); onOpenMedicine(row.item.id) }
                                    else { Haptics.selection(view); state.selected = if (row.item.id in selected) selected - row.item.id else selected + row.item.id }
                                },
                                onMore = { Haptics.hold(view); onMore(row.item) },
                                onFavorite = { Haptics.selection(view); onToggleFavorite(row.item) },
                                loadPhoto = loadPhoto, photoVersion = photoVersions[row.item.id] ?: 0,
                                onSavePrice = if (selected != null) null else { price -> onSavePrice(row.item.id, price) }, showCosts = snapshot.showCosts, selected = selected?.let { row.item.id in it },
                            )
                        }
                    }
                }
            }
        }
    }

    if (controlsOpen) HomeDisplaySheet(state.sort, snapshot.largeText, state.narrowed || state.sort != MedicineSort.DEFAULT,
        onSort = { state.sort = it; controlsOpen = false; Haptics.selection(view) }, onLargeText = onSetLargeText,
        onReset = { state.clear(); state.sort = MedicineSort.DEFAULT; controlsOpen = false }, onDismiss = { controlsOpen = false },
        showCosts = snapshot.showCosts, onShowCosts = onSetShowCosts,
        shareLabel = if (visible.isEmpty()) null else if (visible.size == snapshot.items.size) "Share this list" else "Share these ${visible.size} medicines", onShare = { controlsOpen = false; onShare(visible.map { it }) },
        onSelect = if (onMoveSelected == null || visible.isEmpty()) null else { { controlsOpen = false; state.selected = emptySet() } })
}

/** The run's category and subcategory, with how many it holds. */
@Composable
private fun SectionHeading(section: MedicineSection, snapshot: AppSnapshot) {
    val category = categoryById(section.category, snapshot.categories)
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(Modifier.size(9.dp), shape = RoundedCornerShape(50), color = colorFromHex(category.color)) {}
        Text(listOf(category.arabic, section.title.takeUnless { it == PharmacyDefaults.generalSubcategory }).filterNotNull().distinct().joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            // Beside its dot, whatever language it is in.
            textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
            color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(section.count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Categories stay where the thumb rests, and step aside while the list is being read. */
@Composable
private fun CategoryChips(snapshot: AppSnapshot, state: HomeState, counts: Map<String, Int>, subcategories: List<Pair<String, String>>, onSelect: (String) -> Unit, onSubcategory: (String?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        // One subcategory is no choice.
        if (state.category != "all" && subcategories.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SoftChip("All", state.subcategory == null) { onSubcategory(null) }
            subcategories.forEach { (key, label) -> SoftChip(label, state.subcategory == key) { onSubcategory(key) } }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(snapshot.categories.sortedBy { it.id != "all" && (counts[it.id] ?: 0) == 0 }, key = { it.id }) { item ->
                SoftChip("${item.arabic}  ${counts[item.id] ?: 0}", state.category == item.id, if (item.id == "all") null else colorFromHex(item.color)) { onSelect(item.id) }
            }
        }
    }
}
