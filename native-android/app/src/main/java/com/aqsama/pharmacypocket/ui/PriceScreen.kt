package com.aqsama.pharmacypocket.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** As many as a screen may safely keep when Android puts the app away. */
internal const val MAX_KEPT_IDS = 1000

/** The medicines still waiting for a price, in the order of the paper they came from. */
internal fun unpriced(items: List<Medicine>): List<Medicine> = items.filter(Attention.NO_PRICE::matches).sortedByDescending { it.createdAt ?: 0 }

/** One price after another without the keyboard ever leaving. An empty field moves on without a price. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PriceScreen(snapshot: AppSnapshot, loadReferences: suspend (List<Medicine>) -> Map<String, PriceReference>, onSave: suspend (String, Long) -> Unit, onMoveAll: (() -> Unit)?, onBack: () -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var queue by rememberSaveable(stateSaver = listSaver<List<String>, String>({ it }, { it })) { mutableStateOf(unpriced(snapshot.items).take(MAX_KEPT_IDS).map { it.id }) }
    var at by rememberSaveable { mutableIntStateOf(0) }
    val byId = remember(snapshot.items) { snapshot.items.associateBy { it.id } }
    val references by produceState(emptyMap<String, PriceReference>(), queue) {
        value = try { loadReferences(queue.mapNotNull(byId::get)) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyMap() }
    }
    val item = queue.getOrNull(at)?.let(byId::get)
    LaunchedEffect(at, item == null) { if (item == null && at < queue.size) at++ }
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    fun show(index: Int) {
        at = index; problem = null
        val price = queue.getOrNull(index)?.let(byId::get)?.official?.toString().orEmpty()
        field = TextFieldValue(price, TextRange(0, price.length))
    }
    fun next() {
        val current = item ?: return
        if (saving) return
        if (field.text.isBlank()) { Haptics.selection(view); show(at + 1); return }
        val price = loosePrice(field.text) ?: return
        if (price == current.official) { show(at + 1); return }
        saving = true
        scope.launch {
            try { onSave(current.id, price); Haptics.confirm(view); show(at + 1) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { Haptics.reject(view); problem = failure.message ?: "This price could not be saved." }
            finally { saving = false }
        }
    }
    val left = queue.count { id -> byId[id]?.official == null && id in byId }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets(0, 0, 0, 0), topBar = { ScreenTopBar("Set prices", onBack) }, bottomBar = {
        if (item != null) Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedIconButton(onClick = { Haptics.selection(view); show(at - 1) }, enabled = at > 0 && !saving, modifier = Modifier.size(52.dp), shape = RoundedCornerShape(16.dp)) { AppIcon(AppSymbol.BACK, "Previous medicine") }
                Button(onClick = ::next, enabled = !saving && (field.text.isBlank() || loosePrice(field.text) != null), modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("price-next"),
                    colors = if (field.text.isBlank()) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors()) { Text(if (field.text.isBlank()) "Skip for now" else if (at == queue.lastIndex) "Save" else "Save and next") }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (queue.isNotEmpty()) LinearProgressIndicator({ at.toFloat() / queue.size }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), drawStopIndicator = {})
            if (item == null) { if (at >= queue.size) Finished(queue.size - left, left, onAgain = { queue = unpriced(snapshot.items).take(MAX_KEPT_IDS).map { it.id }; show(0) }, onMoveAll, onBack); return@Column }
            val currency = item.displayCurrency ?: snapshot.currency
            val cost = item.purchasePrice.takeIf { snapshot.showCosts }
            val value = loosePrice(field.text)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${at + 1} of ${queue.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.name, Modifier.fillMaxWidth(), textAlign = nameSide(item.name), fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground, style = TextStyle(textDirection = TextDirection.Content))
                    listOfNotNull(item.fact(ImportField.MANUFACTURER).takeIf { it.isNotBlank() }, item.stripsPerPack?.let { "$it strips" }, item.listLabel).joinToString(" · ").takeIf { it.isNotEmpty() }
                        ?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (snapshot.showCosts) SmallFact("Purchase price", item.purchasePrice?.let { formatAmount(it) } ?: "—", Modifier.weight(1f))
                    SmallFact("In stock", item.quantity?.let(::formatPrice) ?: "—", Modifier.weight(1f))
                    SmallFact("Expires", item.expiry?.let(::formatMonth) ?: "—", Modifier.weight(1f))
                }
                OutlinedTextField(field, { if (it.text != field.text) problem = null; field = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("price-input"), label = { Text("Pack price") }, suffix = { Text(currency) }, singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, textDirection = TextDirection.Ltr), shape = RoundedCornerShape(16.dp), visualTransformation = GroupedDigits,
                    isError = problem != null || field.text.isNotBlank() && value == null || value != null && cost != null && BigDecimal(value) < cost,
                    supportingText = { Text(problem ?: if (field.text.isNotBlank() && value == null) "Whole numbers only" else profitNote(value, cost) ?: "Leave it empty to come back later") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next), keyboardActions = KeyboardActions(onNext = { next() }))
                references[item.id]?.let { reference ->
                    val margin = priceKeepingMargin(reference.price, reference.cost, item.purchasePrice, currency).takeIf { snapshot.showCosts && it != reference.price }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("In ${reference.listName}${reference.changedAt?.takeIf { it > 0 }?.let { ", since ${formatDate(it)}" }.orEmpty()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            fun use(price: Long) { Haptics.selection(view); field = price.toString().let { TextFieldValue(it, TextRange(it.length)) } }
                            reference.price?.let { price -> SoftChip("${formatPrice(price)} · same price", value == price) { use(price) } }
                            margin?.let { price -> SoftChip("${formatPrice(price)} · same margin", value == price) { use(price) } }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
        }
    }
}

/** What a price earns, or what it costs. */
internal fun profitNote(price: Long?, cost: BigDecimal?): String? {
    if (price == null || cost == null) return null
    val profit = BigDecimal(price).subtract(cost)
    return when (profit.signum()) { -1 -> "Loses ${formatAmount(profit.negate())} a pack"; 0 -> "No profit"
        else -> "Profit ${formatAmount(profit)}${if (cost.signum() > 0) " · ${profit.multiply(BigDecimal(100)).divide(cost, 0, java.math.RoundingMode.HALF_UP)}%" else ""}" }
}

@Composable
private fun SmallFact(label: String, value: String, modifier: Modifier) = Column(modifier) {
    Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Finished(priced: Int, left: Int, onAgain: () -> Unit, onMoveAll: (() -> Unit)?, onBack: () -> Unit) {
    EmptyNote(AppSymbol.CHECK, if (left == 0) "Every medicine has its price" else "$priced priced, $left left", if (left == 0) "New purchases will show here what still needs one." else "The ones you passed over are still marked “Add price”.") {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (left > 0) FilledTonalButton(onClick = onAgain, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text(if (left == 1) "Price the last one" else "Go through the $left left") }
            onMoveAll?.let { FilledTonalButton(onClick = it, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { AppIcon(AppSymbol.MOVE, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Move all to another list") } }
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("Done") }
        }
    }
}

/** Shows 1750000 as 1,750,000 while it is typed. Anything that isn't plain digits is left as written. */
internal object GroupedDigits : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val digits = text.text
        if (digits.length < 4 || digits.any { it !in '0'..'9' }) return androidx.compose.ui.text.input.TransformedText(text, androidx.compose.ui.text.input.OffsetMapping.Identity)
        val shown = buildString { digits.forEachIndexed { index, char -> if (index > 0 && (digits.length - index) % 3 == 0) append(','); append(char) } }
        /** The place in [shown] just before each digit, and one after the last. */
        val places = shown.indices.filter { shown[it] != ',' } + shown.length
        return androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(shown), object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int) = places[offset.coerceIn(0, digits.length)]
            override fun transformedToOriginal(offset: Int) = shown.take(offset).count { it != ',' }
        })
    }
}
