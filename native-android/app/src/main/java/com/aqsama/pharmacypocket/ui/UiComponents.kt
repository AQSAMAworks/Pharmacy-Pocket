package com.aqsama.pharmacypocket.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun colorFromHex(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(Color(0xFF758790))

/** A category's own colour, lifted a little where the ground is dark. */
@Composable
internal fun categoryColor(hex: String): Color = colorFromHex(hex).let { if (LocalPharmacyDarkTheme.current) lerp(it, Color.White, 0.28f) else it }

@Composable
fun tintCategoryColor(hex: String, strength: Float = 0.08f): Color {
    val amount = if (LocalPharmacyDarkTheme.current) {
        (strength * 1.7f).coerceIn(0f, 0.24f)
    } else {
        strength.coerceIn(0f, 1f)
    }
    return lerp(MaterialTheme.colorScheme.surface, colorFromHex(hex), amount)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(onClick = onBack) { AppIcon(AppSymbol.BACK, "Back") }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** Displays a selectable category or filter chip with an optional color marker. */
@Composable
fun SoftChip(
    label: String,
    selected: Boolean = false,
    accent: Color? = null,
    onClick: () -> Unit,
) {
    val background by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface, label = "chip selection")
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(13.dp))
            .selectable(selected, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        color = background,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (accent != null) {
                Surface(shape = RoundedCornerShape(50), color = accent, modifier = Modifier.size(9.dp)) {}
            }
            Text(label, color = foreground, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold)
        }
    }
}

/** One glance, one medicine. The name has a line of its own, and every fact has a fixed place below it, its label above its value. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MedicineCard(
    item: Medicine,
    category: Category,
    large: Boolean,
    currency: String,
    onOpen: () -> Unit,
    onMore: () -> Unit,
    onFavorite: () -> Unit,
    loadPhoto: suspend (String) -> ByteArray?,
    photoVersion: Int,
    onSavePrice: (suspend (Long) -> Unit)? = null,
    showCosts: Boolean = true,
    /** Null while medicines are not being selected. */
    selected: Boolean? = null,
) {
    var photo by remember(item.id, item.hasPhoto, photoVersion) { mutableStateOf<ImageBitmap?>(null) }
    var photoLoading by remember(item.id, item.hasPhoto, photoVersion) { mutableStateOf(item.hasPhoto) }
    var showFullPhoto by remember(item.id, item.hasPhoto, photoVersion) { mutableStateOf(false) }
    LaunchedEffect(item.id, item.hasPhoto, photoVersion) {
        try {
            photo = if (item.hasPhoto) loadPhoto(item.id)?.let { bytes ->
                withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
            } else null
        } finally { photoLoading = false }
    }
    // Reserve space during loading, but fall back to a full-width card for absent/invalid bytes.
    val showMediaRail = item.hasPhoto && (photoLoading || photo != null)
    val shape = RoundedCornerShape(16.dp)
    val accent = categoryColor(category.color)
    val originalDirection = LocalLayoutDirection.current
    val railWidth = if (large) 88.dp else 76.dp
    val fields = if (showCosts) item.importedFields else item.importedFields.filter { it.field != ImportField.WHOLESALE_PRICE }
    fun placed(placement: FieldPlacement) = fields.filter { it.placement == placement && (item.imported || it.field !in factFields || placement != FieldPlacement.BODY) }

    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).then(if (selected == null) Modifier.combinedClickable(onClick = onOpen, onLongClick = onMore, onLongClickLabel = "More actions")
            else Modifier.toggleable(selected, role = Role.Checkbox) { onOpen() }),
        color = if (selected == true) MaterialTheme.colorScheme.primaryContainer else tintCategoryColor(category.color, 0.035f), shape = shape,
        border = BorderStroke(1.dp, if (selected == true) MaterialTheme.colorScheme.primary else tintCategoryColor(category.color, 0.22f)),
    ) {
        // The media rail is intentionally physical-left, matching package imagery in the
        // visual baseline. Restore the user's layout direction for all textual content.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxWidth().then(if (photo == null) Modifier.drawBehind { drawRect(accent, topLeft = Offset(if (originalDirection == LayoutDirection.Rtl) size.width - 4.dp.toPx() else 0f, 0f), size = Size(4.dp.toPx(), size.height)) } else Modifier)) {
                // matchParentSize excludes the bitmap's intrinsic dimensions from measurement.
                // Even a very tall portrait cannot enlarge the card or change it when loading.
                Box(Modifier.matchParentSize()) {
                    photo?.let { bitmap ->
                        Image(bitmap, "Package photo of ${item.name}", Modifier.width(railWidth).fillMaxHeight()
                            .clickable(onClickLabel = "View full photo") { showFullPhoto = true }, contentScale = ContentScale.Crop)
                    }
                }
                // Apply the physical-left inset before restoring RTL for the content.
                Box(Modifier.padding(start = if (showMediaRail) railWidth else 0.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides originalDirection) {
                        Column(Modifier.fillMaxWidth().defaultMinSize(minHeight = 104.dp).padding(start = 16.dp, end = CardActionWidth, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ImportedFields(placed(FieldPlacement.TOP), compact = true, large = large)
                            CardName(item, large)
                            if (!item.imported) CardFacts(item, fields.filter { it.placement == FieldPlacement.BODY && it.onCard }, large, currency, showCosts, if (selected == null) onSavePrice else null)
                            ImportedFields(placed(FieldPlacement.BODY), compact = true, large = large)
                            ImportedFields(placed(FieldPlacement.FOOTER), compact = true, large = large)
                            item.listLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        // The actions keep one column of their own, so nothing written ever moves out of their way.
                        Box(Modifier.matchParentSize()) {
                            if (selected != null) Box(Modifier.align(Alignment.TopEnd).size(CardActionWidth), contentAlignment = Alignment.Center) {
                                Surface(Modifier.size(24.dp), shape = RoundedCornerShape(50), color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    border = if (selected) null else BorderStroke(2.dp, MaterialTheme.colorScheme.outline)) { if (selected) AppIcon(AppSymbol.CHECK, modifier = Modifier.padding(4.dp), tint = MaterialTheme.colorScheme.onPrimary) }
                            } else {
                                IconButton(onClick = onFavorite, modifier = Modifier.align(Alignment.TopEnd).size(CardActionWidth)) {
                                    AppIcon(if (item.favorite) AppSymbol.STAR_FILLED else AppSymbol.STAR, if (item.favorite) "Remove ${item.name} from favorites" else "Add ${item.name} to favorites", Modifier.size(20.dp),
                                        if (item.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = onMore, modifier = Modifier.align(Alignment.BottomEnd).size(CardActionWidth)) { AppIcon(AppSymbol.MORE, "Actions for ${item.name}", Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showFullPhoto && item.hasPhoto) photo?.let { bitmap -> MedicineCardPhotoDialog(item.name, bitmap) { showFullPhoto = false } }
}

private val CardActionWidth = 48.dp

/** Where a name belongs: the right for Arabic, and for everything when the whole screen runs right to left. */
@Composable
internal fun nameSide(text: String): TextAlign =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl || startsRightToLeft(text)) TextAlign.Right else TextAlign.Left

/** The direction of the first letter that has one. */
internal fun startsRightToLeft(text: String): Boolean = text.firstNotNullOfOrNull { char -> when (Character.getDirectionality(char)) {
    Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false; Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true; else -> null } } ?: false

@Composable
private fun CardName(item: Medicine, large: Boolean) {
    // The second line starts on the same side as the name, whatever language either is in.
    val side = nameSide(item.name)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(item.name, Modifier.fillMaxWidth(), maxLines = if (large) 4 else 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
            fontSize = if (large) 23.sp else 19.sp, lineHeight = if (large) 30.sp else 25.sp, fontWeight = FontWeight.Bold, textAlign = side, style = TextStyle(textDirection = TextDirection.Content))
        val merged = !item.imported && item.importedFields.any { it.key == "source-name" && !it.onCard }
        val subtitle = if (merged) item.importedFields.firstOrNull { it.key == "source-name" }?.value?.takeIf { it.isNotBlank() && it != item.name }
            ?: item.importedFields.firstOrNull { it.field == ImportField.SCIENTIFIC && !it.onCard }?.value?.takeIf { it.isNotBlank() && it != item.name }
        else item.note.takeIf { it.isNotBlank() && item.importedFields.none { field -> field.key == "source-name" } }
        subtitle?.let { Text(it, Modifier.fillMaxWidth(), textAlign = side, fontSize = if (large) 16.sp else 13.sp, lineHeight = if (large) 22.sp else 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(textDirection = TextDirection.Content)) }
    }
}

/** One label over one value. [rank] 0 is the pack price, 1 another selling price, 2 what is only checked. */
private class CardFact(val label: String, val value: String, val rank: Int, val color: Color? = null, val pack: Boolean = false)

/**
 * Three columns that never move: what is said to the customer first, what is checked below it. A fact that is not known leaves
 * its place empty, so the same fact is always found in the same spot. Bigger type and photos get two columns by the same rule.
 */
@Composable
private fun CardFacts(item: Medicine, fields: List<ImportedField>, large: Boolean, currency: String, showCosts: Boolean, onSavePrice: (suspend (Long) -> Unit)?) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    fun shown(field: ImportField) = fields.factField(field)?.takeIf { it.value.isNotBlank() }
    fun tint(field: ImportedField) = field.color?.let(::colorFromHex)
    val error = MaterialTheme.colorScheme.error; val caution = cautionColor
    val money = item.displayCurrency
    val pack = CardFact(if (money != null) "Pack · $money" else "Pack price", item.official?.let(::formatPrice).orEmpty(), 0, pack = true)
    val asked = item.discounted?.let { value -> (item.official?.let { value > it } == true).let { verify -> CardFact(if (verify) "Verify" else "If asked", formatPrice(value), 1, if (verify) error else null) } }
    val strip = (shown(ImportField.STRIP_PRICE) ?: shown(ImportField.STRIPS))?.let { field ->
        val price = item.stripPrice
        if (price != null) CardFact("Strip price", formatPrice(price), 1, tint(field)) else shown(ImportField.STRIPS)?.let { CardFact("Strips", "${it.value} in a pack", 2, tint(it)) } ?: CardFact("Strip price", field.value, 1, tint(field))
    }
    val cost = shown(ImportField.WHOLESALE_PRICE)?.let { CardFact("Purchase price", item.purchasePrice?.let { amount -> formatAmount(amount) } ?: it.value, 2, tint(it)) }
    val stock = shown(ImportField.QUANTITY)?.let { CardFact("In stock", item.quantity?.let(::formatPrice) ?: it.value, 2, if (item.quantity == 0L) caution else tint(it)) }
    val expires = shown(ImportField.EXPIRY)?.let {
        val month = looseMonth(it.value)
        CardFact(if (month != null && monthsLeft(month) < 0) "Expired" else "Expires", month?.let(::formatMonth) ?: it.value, 2, if (item.quantity == 0L) MaterialTheme.colorScheme.onSurfaceVariant else if (expiresNow(month)) error else if (expiresSoon(month)) caution else tint(it))
    }
    val extras = fields.filter { it.value.isNotBlank() && it.field in listOf(ImportField.MANUFACTURER, ImportField.PRODUCED, ImportField.BATCH) }.map { CardFact(factLabel(it.field), if (it.field == ImportField.PRODUCED) looseMonth(it.value)?.let(::formatMonth) ?: it.value else it.value, 2, tint(it)) }
    fun size(rank: Int) = if (large) listOf(28, 20, 17)[rank].sp else listOf(24, 18, 15)[rank].sp
    val labelSize = if (large) 14.sp else 12.sp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 10.dp
        // Of two columns the first holds the largest number, so it is a little wider.
        fun share(column: Int, columns: Int) = if (columns == 2 && column == 0) 1.15f else 1f
        fun fits(columns: Int, scale: Float = 1f): Boolean {
            val room = with(density) { (maxWidth - gap * (columns - 1)).toPx() } / (if (columns == 2) 2.15f else columns.toFloat())
            return listOfNotNull(pack, asked, strip, cost, stock, expires).all { fact -> measurer.measure(AnnotatedString(fact.value), TextStyle(fontSize = size(fact.rank) * scale, fontWeight = FontWeight.ExtraBold), maxLines = 1, softWrap = false).size.width <= room * (if (fact.pack) share(0, columns) else 1f) }
        }
        val columns = if (!large && density.fontScale <= 1.15f && maxWidth >= 240.dp && fits(3)) 3 else if (fits(2, 0.84f)) 2 else 1
        // Slightly smaller numbers beside each other are found sooner than large ones below each other.
        val scale = if (columns == 2 && !fits(2)) 0.84f else 1f
        // With costs hidden the row below starts with the stock, on every card alike.
        val places = when {
            columns == 3 -> listOf(listOf(pack, asked, strip), if (showCosts) listOf(cost, stock, expires) else listOf(stock, expires, null))
            // Never the cost beside a selling price: a hurried eye takes the wrong one.
            columns == 2 && showCosts -> listOf(listOf(pack, asked), listOf(strip, stock), listOf(cost, expires))
            columns == 2 -> listOf(listOf(pack, asked), listOf(strip, stock), listOf(null, expires))
            else -> listOf(pack, asked, strip, cost, stock, expires).map { listOf(it) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (places + extras.chunked(if (columns == 3) 2 else 1)).filter { row -> row.any { it != null } }.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    // Values in a row stand on one line, however large each is.
                    val tallest = row.filterNotNull().minOf { it.rank }
                    row.forEachIndexed { column, fact ->
                        if (fact == null) { androidx.compose.foundation.layout.Spacer(Modifier.weight(share(column, columns))); return@forEachIndexed }
                        Column(Modifier.weight(share(column, columns))) {
                            // Two narrow columns or large letters leave no room for both words.
                            val label = if (fact === cost && (large || columns == 2 || density.fontScale > 1.05f)) "Purchase" else fact.label
                            Text(label, fontSize = labelSize, lineHeight = labelSize * 1.35f, letterSpacing = 0.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (fact.pack && item.official == null) {
                                if (onSavePrice != null) EmptySellingPrice(currency, onSavePrice, name = item.name, cost = item.purchasePrice.takeIf { showCosts })
                                else Text("No price", Modifier.paddingFromBaseline(top = size(tallest) * scale * 1.12f), fontSize = size(2), lineHeight = size(2) * 1.4f, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else Text(fact.value, Modifier.paddingFromBaseline(top = size(tallest) * scale * 1.12f), fontSize = size(fact.rank) * scale, lineHeight = size(fact.rank) * scale * 1.25f,
                                // Alone on its line and still too long: all its digits matter more than its size.
                                autoSize = if (columns == 1 && fact !in extras) androidx.compose.foundation.text.TextAutoSize.StepBased(6.sp, size(fact.rank), 1.sp) else null, letterSpacing = 0.sp, fontWeight = if (fact.rank == 0) FontWeight.ExtraBold else FontWeight.Bold,
                                color = fact.color ?: if (fact.rank == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = if (fact in extras) 2 else 1, softWrap = fact in extras, overflow = TextOverflow.Ellipsis, style = TextStyle(textDirection = TextDirection.Content))
                        }
                    }
                }
            }
        }
    }
}

/** Prices written by hand that a new pack price does not move. */
internal fun writtenPrices(item: Medicine): String? = listOfNotNull(item.ownStripPrice?.let { "strip price ${formatPrice(it)}" }, item.discounted?.let { "if asked ${formatPrice(it)}" })
    .takeIf { it.isNotEmpty() }?.joinToString(" and ", postfix = " stay as they are")?.replaceFirstChar { it.uppercase() }

/** The fitted image consumes its own taps; the surrounding backdrop dismisses the dialog. */
@Composable
private fun MedicineCardPhotoDialog(name: String, bitmap: ImageBitmap, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = "Close full photo",
                    onClick = onDismiss,
                )
                .semantics { contentDescription = "Close full photo" }
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
            val imageWidth = minOf(maxWidth, maxHeight * ratio)
            Surface(
                modifier = Modifier
                    .width(imageWidth)
                    .height(imageWidth / ratio)
                    .clickable(interactionSource = null, indication = null, onClick = {}),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp,
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Full image of $name",
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}
