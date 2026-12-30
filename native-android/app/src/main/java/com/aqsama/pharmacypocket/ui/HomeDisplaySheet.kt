package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aqsama.pharmacypocket.data.MedicineSort

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeDisplaySheet(sort: MedicineSort, large: Boolean, canReset: Boolean, onSort: (MedicineSort) -> Unit,
    onLargeText: (Boolean) -> Unit, onReset: () -> Unit, onDismiss: () -> Unit,
    showCosts: Boolean = true, onShowCosts: ((Boolean) -> Unit)? = null, shareLabel: String? = null, onShare: () -> Unit = {}, onSelect: (() -> Unit)? = null) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sort & display", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
            MedicineSort.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(sort == option, role = Role.RadioButton, onClick = { onSort(option) }).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(option.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    RadioButton(selected = sort == option, onClick = null)
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Large text", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(large, onLargeText)
            }
            onShowCosts?.let { change ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Purchase prices", style = MaterialTheme.typography.bodyLarge)
                        Text("Turn off when a customer can see the screen", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(showCosts, change)
                }
            }
            onSelect?.let { SheetRow(AppSymbol.CHECK, "Select medicines", "Move or delete several at once", onClick = it) }
            shareLabel?.let { SheetRow(AppSymbol.SHARE, it, "As text another phone or an agent can read", onClick = onShare) }
            TextButton(onClick = onReset, enabled = canReset, modifier = Modifier.fillMaxWidth()) { Text("Reset filters") }
        }
    }
}
