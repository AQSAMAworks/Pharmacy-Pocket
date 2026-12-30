package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aqsama.pharmacypocket.data.ALL_MANUAL_LISTS
import com.aqsama.pharmacypocket.data.MedicationList
import com.aqsama.pharmacypocket.data.formatDate
import com.aqsama.pharmacypocket.data.normalizeSearch

/**
 * Opens with what needs doing now, then the lists with what they hold, then the rare things.
 */
@Composable
internal fun LibraryDrawer(lists: List<MedicationList>, selectedKey: String, enabled: Boolean,
    onSelect: (String) -> Unit, onCreate: () -> Unit, onRename: (MedicationList) -> Unit,
    onSpreadsheet: () -> Unit, onImportSettings: () -> Unit, onBackups: () -> Unit, onSettings: () -> Unit,
    importSettingsAvailable: Boolean = true, attention: List<PeekChoice> = emptyList(), counts: Map<String, Int> = emptyMap(), added: Map<String, Long> = emptyMap(),
    onPaste: (() -> Unit)? = null, onShare: ((MedicationList) -> Unit)? = null, onDelete: ((MedicationList) -> Unit)? = null,
    purchases: String? = null, onPurchases: (() -> Unit)? = null, onMoveAll: ((MedicationList) -> Unit)? = null, trashCount: Int = 0, onTrash: (() -> Unit)? = null, deleted: List<MedicationList> = emptyList(), onRestore: (MedicationList) -> Unit = {},
    /** Lets the phone's Back close the menu before anything behind it. */
    drawerState: DrawerState? = null) {
    var search by remember { mutableStateOf("") }
    val needle = normalizeSearch(search.trim())
    val manual = lists.filter { !it.imported }
    val imported = lists.filter { it.imported }
    val sheet: @Composable (@Composable ColumnScope.() -> Unit) -> Unit = { content ->
        if (drawerState != null) ModalDrawerSheet(drawerState, Modifier.widthIn(max = 340.dp), drawerContainerColor = MaterialTheme.colorScheme.background, content = content)
        else ModalDrawerSheet(Modifier.widthIn(max = 340.dp), drawerContainerColor = MaterialTheme.colorScheme.background, content = content)
    }
    sheet {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item { Text("Pharmacy Pocket", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground) }
                onPurchases?.let { open -> item { DrawerRow(AppSymbol.RECEIPT, "Purchases", null, false, detail = purchases) { if (enabled) open() } } }
                if (attention.isNotEmpty()) item {
                    var all by remember { mutableStateOf(false) }
                    Surface(shape = RoundedCornerShape(20.dp), color = cautionContainer, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp)) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            attention.take(if (all) attention.size else 2).forEach { choice ->
                                Surface(onClick = { if (enabled) choice.onChoose() }, color = Color.Transparent) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        AppIcon(choice.symbol, tint = cautionColor)
                                        Column(Modifier.weight(1f)) {
                                            Text(choice.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                            choice.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        }
                                        AppIcon(AppSymbol.NEXT, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            if (!all && attention.size > 2) TextButton(onClick = { all = true }, modifier = Modifier.padding(start = 38.dp)) { Text("${attention.size - 2} more") }
                        }
                    }
                }
                if (lists.size > 8) item {
                    OutlinedTextField(search, { search = it }, singleLine = true, placeholder = { Text("Find a list") }, shape = RoundedCornerShape(16.dp),
                        leadingIcon = { AppIcon(AppSymbol.SEARCH) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                }
                item { DrawerHeading("My lists") { IconButton(onClick = onCreate, enabled = enabled) { AppIcon(AppSymbol.ADD, "Create a list") } } }
                // With a single list, "all" would be the same list again.
                if (manual.size > 1) item {
                    DrawerRow(AppSymbol.FIELDS, "All my lists", manual.mapNotNull { counts[it.key] }.takeIf { it.isNotEmpty() }?.sum()?.toString(), selectedKey == ALL_MANUAL_LISTS) { if (enabled) onSelect(ALL_MANUAL_LISTS) }
                }
                items(manual.filter { normalizeSearch(it.name).contains(needle) }, key = { it.key }) { list -> DrawerList(list, AppSymbol.PILL, counts[list.key], added[list.key], list.key == selectedKey, enabled, onSelect, onRename, onShare, onDelete, onMoveAll = onMoveAll.takeIf { manual.size > 1 && (counts[list.key] ?: 0) > 0 }) }
                item { DrawerHeading("Imported lists") { IconButton(onClick = onSpreadsheet, enabled = enabled) { AppIcon(AppSymbol.ADD, "Import spreadsheet") } } }
                items(imported.filter { normalizeSearch(it.name).contains(needle) }, key = { it.key }) { list ->
                    DrawerList(list, AppSymbol.FIELDS, counts[list.key], added[list.key], list.key == selectedKey, enabled, onSelect, onRename, onShare, onDelete, (onImportSettings).takeIf { importSettingsAvailable && list.key == selectedKey })
                }
                if (imported.isEmpty()) item { Text("Price lists from a spreadsheet appear here", Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (deleted.isNotEmpty()) {
                    item { DrawerHeading("Recently deleted") {} }
                    items(deleted, key = { "deleted:${it.key}" }) { list ->
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(list.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { onRestore(list) }, enabled = enabled) { Text("Restore") }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                onPaste?.let { DrawerRow(AppSymbol.PASTE, "Paste a list", null, false) { if (enabled) it() } }
                DrawerRow(AppSymbol.COPY, "Backup & restore", null, false) { if (enabled) onBackups() }
                onTrash?.let { DrawerRow(AppSymbol.TRASH, "Trash", trashCount.takeIf { it > 0 }?.toString(), false) { if (enabled) it() } }
                DrawerRow(AppSymbol.GEAR, "Settings", null, false, detail = "Themes, text size, categories") { if (enabled) onSettings() }
            }
        }
    }
}

@Composable
private fun DrawerHeading(text: String, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); action()
    }
}

@Composable
private fun DrawerRow(symbol: AppSymbol, label: String, badge: String?, selected: Boolean, modifier: Modifier = Modifier, detail: String? = null, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Surface(modifier = modifier.fillMaxWidth().selectable(selected, role = Role.Button, onClick = onClick), shape = RoundedCornerShape(16.dp), color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onBackground) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(symbol, tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            badge?.let { Text(it, Modifier.padding(end = 14.dp), style = MaterialTheme.typography.labelLarge, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }
            trailing()
        }
    }
}

@Composable
private fun DrawerList(list: MedicationList, symbol: AppSymbol, count: Int?, added: Long?, selected: Boolean, enabled: Boolean, onSelect: (String) -> Unit, onRename: (MedicationList) -> Unit,
    onShare: ((MedicationList) -> Unit)?, onDelete: ((MedicationList) -> Unit)?, onImportSettings: (() -> Unit)? = null, onMoveAll: ((MedicationList) -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    DrawerRow(symbol, list.name, count?.let { "%,d".format(java.util.Locale.US, it) }, selected, detail = added?.let { "Added ${formatDate(it)}" }, trailing = {
        Box {
            IconButton(onClick = { menu = true }, enabled = enabled) { AppIcon(AppSymbol.MORE, "Manage ${list.name}", Modifier.size(20.dp)) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Rename") }, leadingIcon = { AppIcon(AppSymbol.EDIT) }, onClick = { menu = false; onRename(list) })
                onMoveAll?.let { DropdownMenuItem({ Text("Move or copy all") }, leadingIcon = { AppIcon(AppSymbol.MOVE) }, onClick = { menu = false; it(list) }) }
                onShare?.let { DropdownMenuItem({ Text("Share as text") }, leadingIcon = { AppIcon(AppSymbol.SHARE) }, onClick = { menu = false; it(list) }) }
                onImportSettings?.let { DropdownMenuItem({ Text("Import settings") }, leadingIcon = { AppIcon(AppSymbol.SETTINGS) }, onClick = { menu = false; it() }) }
                if (onDelete != null && list.id != null) DropdownMenuItem({ Text("Delete list") }, leadingIcon = { AppIcon(AppSymbol.TRASH) }, onClick = { menu = false; onDelete(list) })
            }
        }
    }) { if (enabled) onSelect(list.key) }
}
