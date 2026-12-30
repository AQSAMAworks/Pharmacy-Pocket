package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import com.aqsama.pharmacypocket.data.formatAmount
import com.aqsama.pharmacypocket.data.formatPrice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Each placeholder owns its dialog; cancelling never writes a draft to storage. */
@Composable
internal fun EmptySellingPrice(currency: String, onSave: suspend (Long) -> Unit, modifier: Modifier = Modifier, name: String? = null, cost: BigDecimal? = null, light: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (light) TextButton(onClick = { open = true }, modifier = modifier.testTag("empty-selling-price")) { Text("Add price", color = priceInk) }
    else FilledTonalButton(onClick = { open = true }, modifier = modifier.testTag("empty-selling-price"), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Add price", maxLines = 1, softWrap = false, letterSpacing = 0.sp) }
    if (open) SellingPriceDialog(currency, onSave, onDismiss = { open = false }, name = name, cost = cost)
}

@Composable
internal fun SellingPriceDialog(currency: String, onSave: suspend (Long) -> Unit, onDismiss: () -> Unit, initial: Long? = null, name: String? = null, cost: BigDecimal? = null, suggestion: Long? = null, written: String? = null) {
    // The old price starts selected, so typing replaces it instead of landing beside it.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(initial?.toString().orEmpty().let { TextFieldValue(it, TextRange(0, it.length)) }) }
    val input = field.text
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val value = com.aqsama.pharmacypocket.data.loosePrice(input)
    val note = listOfNotNull(initial?.takeIf { it != value }?.let { "Was ${formatPrice(it)}" }, cost?.let { "cost ${formatAmount(it)}" },
        if (cost != null && value != null) BigDecimal(value).subtract(cost).let { if (it.signum() < 0) "loses ${formatAmount(it.negate())}" else "profit ${formatAmount(it)}" } else null).joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { null }
    fun save() {
        val price = value ?: return
        if (saving) return
        saving = true
        scope.launch {
            try {
                onSave(price)
                keyboard?.hide()
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not save price."
            } finally { saving = false }
        }
    }
    PocketDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            if (name == null) Text("Pack price")
            else Text(name, Modifier.fillMaxWidth(), textAlign = nameSide(name), style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content), fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column {
            OutlinedTextField(
                value = field, onValueChange = { if (it.text != field.text) error = null; field = it },
                label = { Text("Pack price") }, suffix = { Text(currency) }, singleLine = true, textStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                enabled = !saving, visualTransformation = GroupedDigits,
                isError = error != null || input.isNotBlank() && value == null,
                supportingText = { if (error != null) Text(error!!) else if (input.isNotBlank() && value == null) Text("Whole numbers only") else note?.let { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("selling-price-input"),
            )
            written?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            suggestion?.takeIf { it != value }?.let { price -> TextButton(onClick = { field = price.toString().let { TextFieldValue(it, TextRange(it.length)) } }) { Text("Use ${formatPrice(price)} to keep the same margin") } }
            }
            LaunchedEffect(Unit) {
                // Run after the dialog's field has been attached to its own window.
                withFrameNanos { }
                focus.requestFocus()
                keyboard?.show()
            }
        },
        confirmButton = { Button(onClick = { save() }, enabled = value != null && !saving, modifier = Modifier.testTag("selling-price-save")) { Text(if (saving) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.testTag("selling-price-cancel")) { Text("Cancel") } },
    )
}
