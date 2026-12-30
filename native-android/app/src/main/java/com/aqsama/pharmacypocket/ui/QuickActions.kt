package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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

/** What a card does most, without opening it. Null actions don't apply where the card was held. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickActionsSheet(item: Medicine, currency: String, showCosts: Boolean, onDismiss: () -> Unit, onEdit: () -> Unit, onCapture: () -> Unit,
    onSavePrice: (suspend (Long) -> Unit)?, onStock: ((Long) -> Unit)?, onTransfer: (() -> Unit)?, onSelect: (() -> Unit)?, onTrash: (() -> Unit)?) {
    var pricing by rememberSaveable { mutableStateOf(false) }
    val view = LocalView.current
    // The price takes the place of the sheet, so one Back or one tap outside closes everything.
    if (pricing && onSavePrice != null) {
        SellingPriceDialog(currency, onSavePrice, onDismiss = onDismiss, initial = item.official,
            name = item.name, cost = item.purchasePrice?.takeIf { showCosts })
        return
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (onStock != null) Surface(Modifier.fillMaxWidth().padding(bottom = 6.dp), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("In stock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(item.quantity?.let(::formatPrice) ?: "Not counted", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalIconButton(onClick = { Haptics.selection(view); onStock((item.quantity ?: 0) - 1) }, enabled = (item.quantity ?: 0) > 0) { AppIcon(AppSymbol.MINUS, "One less in stock") }
                    FilledTonalIconButton(onClick = { Haptics.selection(view); onStock((item.quantity ?: 0) + 1) }) { AppIcon(AppSymbol.ADD, "One more in stock") }
                }
            }
            if (onSavePrice != null) SheetRow(AppSymbol.RECEIPT, if (item.official == null) "Set the selling price" else "Change the selling price", item.official?.let { "${formatPrice(it)} $currency" }) { pricing = true }
            SheetRow(AppSymbol.EDIT, "Edit") { onDismiss(); onEdit() }
            SheetRow(AppSymbol.CAMERA, "Photo or package code", if (item.hasPhoto) "Has a photo" else null) { onDismiss(); onCapture() }
            onTransfer?.let { SheetRow(AppSymbol.MOVE, "Copy, move or merge") { onDismiss(); it() } }
            onSelect?.let { SheetRow(AppSymbol.CHECK, "Select more", "Move or delete several at once") { onDismiss(); it() } }
            onTrash?.let { SheetRow(AppSymbol.TRASH, "Move to Trash", danger = true) { onDismiss(); it() } }
        }
    }
}
