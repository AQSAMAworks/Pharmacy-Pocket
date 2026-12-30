package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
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
    // The price takes the place of the sheet, so one Back or one tap outside closes everything.
    if (pricing && onSavePrice != null) {
        SellingPriceDialog(currency, onSavePrice, onDismiss = onDismiss, initial = item.official,
            name = item.name, cost = item.purchasePrice?.takeIf { showCosts }, written = writtenPrices(item))
        return
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (onStock != null) Surface(Modifier.fillMaxWidth().padding(bottom = 6.dp), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                Box(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) { StockControls(item, large = false, onStock) }
            }
            if (onSavePrice != null) SheetRow(AppSymbol.PRICE, if (item.official == null) "Set the selling price" else "Change the selling price", item.official?.let { "${formatPrice(it)} $currency" }) { pricing = true }
            SheetRow(AppSymbol.EDIT, "Edit") { onDismiss(); onEdit() }
            SheetRow(AppSymbol.CAMERA, "Photo or package code", if (item.hasPhoto) "Has a photo" else null) { onDismiss(); onCapture() }
            onTransfer?.let { SheetRow(AppSymbol.MOVE, "Copy, move or merge") { onDismiss(); it() } }
            onSelect?.let { SheetRow(AppSymbol.CHECK, "Select more", "Move or delete several at once") { onDismiss(); it() } }
            onTrash?.let { SheetRow(AppSymbol.TRASH, "Move to Trash", danger = true) { onDismiss(); it() } }
        }
    }
}

/** One less, one more, none, or the number itself: touch it to write what was counted. */
@Composable
internal fun StockControls(item: Medicine, large: Boolean, onStock: (Long) -> Unit) {
    val view = LocalView.current
    val stock = item.quantity
    var typing by rememberSaveable(item.id) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Write the stock") { typing = true }.heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
            Text("In stock", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stock?.let(::formatPrice) ?: item.fact(ImportField.QUANTITY).ifBlank { "Not counted" }, fontSize = if (large) 21.sp else 18.sp, fontWeight = FontWeight.Bold, color = if (stock == 0L) cautionColor else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (stock != 0L) TextButton(onClick = { Haptics.selection(view); onStock(0) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("None left") }
        FilledTonalIconButton(onClick = { Haptics.selection(view); onStock((stock ?: 0) - 1) }, enabled = (stock ?: 0) > 0) { AppIcon(AppSymbol.MINUS, "One less in stock") }
        FilledTonalIconButton(onClick = { Haptics.selection(view); onStock((stock ?: 0) + 1) }) { AppIcon(AppSymbol.ADD, "One more in stock") }
    }
    if (typing) {
        var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(stock?.toString().orEmpty().let { TextFieldValue(it, TextRange(0, it.length)) }) }
        val value = loosePrice(field.text)
        val focus = remember { FocusRequester() }
        fun save() { value?.let { Haptics.confirm(view); onStock(it); typing = false } }
        PocketDialog(onDismissRequest = { typing = false }, title = { Text("Packs in stock") }, text = {
            OutlinedTextField(field, { field = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("stock-input"), singleLine = true, visualTransformation = GroupedDigits, isError = field.text.isNotBlank() && value == null,
                supportingText = { Text(if (field.text.isNotBlank() && value == null) "Whole numbers only" else item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, textStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
            LaunchedEffect(Unit) { withFrameNanos { }; focus.requestFocus() }
        }, dismissButton = { TextButton(onClick = { typing = false }) { Text("Cancel") } }, confirmButton = { Button(onClick = ::save, enabled = value != null) { Text("Save") } })
    }
}
