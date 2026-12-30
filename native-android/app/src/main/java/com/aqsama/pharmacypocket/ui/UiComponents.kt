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
import androidx.compose.foundation.layout.FlowRow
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

/** One glance, one medicine: the name on the left, what it sells for on the right, and the facts worth knowing below. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MedicineCard(
    item: Medicine,
    category: Category,
    large: Boolean,
    currency: String,
    first: Boolean,
    last: Boolean,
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
    val shape = RoundedCornerShape(
        topStart = if (first) 20.dp else 4.dp, topEnd = if (first) 20.dp else 4.dp,
        bottomStart = if (last) 20.dp else 4.dp, bottomEnd = if (last) 20.dp else 4.dp,
    )
    val accent = colorFromHex(category.color)
    val originalDirection = LocalLayoutDirection.current
    val railWidth = if (large) 88.dp else 76.dp
    val fields = if (showCosts) item.importedFields else item.importedFields.filter { it.field != ImportField.WHOLESALE_PRICE }
    fun placed(placement: FieldPlacement) = fields.filter { it.placement == placement && (item.imported || it.field !in factFields || placement != FieldPlacement.BODY) }

    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).then(if (selected == null) Modifier.combinedClickable(onClick = onOpen, onLongClick = onMore, onLongClickLabel = "More actions")
            else Modifier.toggleable(selected, role = Role.Checkbox) { onOpen() }),
        color = if (selected == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, shape = shape,
    ) {
        // The media rail is intentionally physical-left, matching package imagery in the
        // visual baseline. Restore the user's layout direction for all textual content.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxWidth().then(if (photo == null) Modifier.drawBehind { drawRect(accent.copy(alpha = 0.85f), topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - 3.dp.toPx() else 0f, 0f), size = Size(3.dp.toPx(), size.height)) } else Modifier)) {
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
                        Column(Modifier.fillMaxWidth().defaultMinSize(minHeight = if (large) 104.dp else 88.dp).padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ImportedFields(placed(FieldPlacement.TOP), compact = true, large = large)
                            CardHeading(item, large, item.displayCurrency ?: currency, showCosts, onSavePrice)
                            ImportedFields(placed(FieldPlacement.BODY), compact = true, large = large)
                            ImportedFields(placed(FieldPlacement.FOOTER), compact = true, large = large)
                            // Beside two buttons there is no room for big type: the facts take their own full row then.
                            val roomy = LocalDensity.current.fontScale > 1.2f || large
                            val facts = fields.filter { it.placement == FieldPlacement.BODY && it.onCard }
                            if (roomy && !item.imported) FactStrip(item, facts, large)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (!roomy && !item.imported) FactStrip(item, facts, large)
                                    item.listLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                                if (selected != null) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                    Surface(Modifier.size(24.dp), shape = RoundedCornerShape(50), color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        border = if (selected) null else BorderStroke(2.dp, MaterialTheme.colorScheme.outline)) { if (selected) AppIcon(AppSymbol.CHECK, modifier = Modifier.padding(4.dp), tint = MaterialTheme.colorScheme.onPrimary) }
                                } else {
                                IconButton(onClick = onFavorite, modifier = Modifier.size(44.dp)) {
                                    AppIcon(if (item.favorite) AppSymbol.STAR_FILLED else AppSymbol.STAR, if (item.favorite) "Remove ${item.name} from favorites" else "Add ${item.name} to favorites", Modifier.size(20.dp),
                                        if (item.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = onMore, modifier = Modifier.size(44.dp)) { AppIcon(AppSymbol.MORE, "Actions for ${item.name}", Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showFullPhoto && item.hasPhoto) photo?.let { bitmap -> MedicineCardPhotoDialog(item.name, bitmap) { showFullPhoto = false } }
}

/** Where a name belongs: the right for Arabic, and for everything when the whole screen runs right to left. */
@Composable
internal fun nameSide(text: String): TextAlign =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl || startsRightToLeft(text)) TextAlign.Right else TextAlign.Left

/** The direction of the first letter that has one. */
internal fun startsRightToLeft(text: String): Boolean = text.firstNotNullOfOrNull { char -> when (Character.getDirectionality(char)) {
    Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false; Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true; else -> null } } ?: false

/** Name and price share a row while both stay readable; an amount too long for that gets the full width. */
@Composable
private fun CardHeading(item: Medicine, large: Boolean, currency: String, showCosts: Boolean, onSavePrice: (suspend (Long) -> Unit)?) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val priceSize = if (large) 25.sp else 20.sp
    val askedSize = if (large) 17.sp else 14.sp
    fun width(text: String, size: androidx.compose.ui.unit.TextUnit) = measurer.measure(AnnotatedString(text), TextStyle(fontSize = size, fontWeight = FontWeight.ExtraBold), maxLines = 1, softWrap = false).size.width
    val asked = item.discounted
    // The second line starts on the same side as the name, whatever language either is in.
    val side = nameSide(item.name)
    val verify = asked != null && item.official?.let { asked > it } == true
    val askedLabel = if (verify) "Verify" else "If asked"
    BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 8.dp)) {
        val limit = with(density) { maxWidth.toPx() * if (density.fontScale > 1.3f) 0.4f else 0.56f }
        val stacked = !item.imported && maxOf(width(formatPrice(item.official), priceSize), asked?.let { width("$askedLabel ${formatPrice(it)}", askedSize) } ?: 0) > limit
        val name: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name, Modifier.fillMaxWidth(), maxLines = if (large) 4 else 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
                    fontSize = if (large) 22.sp else 17.sp, lineHeight = if (large) 28.sp else 22.sp, fontWeight = FontWeight.Bold, textAlign = side, style = TextStyle(textDirection = TextDirection.Content))
                val merged = !item.imported && item.importedFields.any { it.key == "source-name" && !it.onCard }
                val subtitle = if (merged) item.importedFields.firstOrNull { it.key == "source-name" }?.value?.takeIf { it.isNotBlank() && it != item.name }
                    ?: item.importedFields.firstOrNull { it.field == ImportField.SCIENTIFIC && !it.onCard }?.value?.takeIf { it.isNotBlank() && it != item.name }
                else item.note.takeIf { it.isNotBlank() && item.importedFields.none { field -> field.key == "source-name" } }
                subtitle?.let { Text(it, Modifier.fillMaxWidth(), textAlign = side, fontSize = if (large) 15.sp else 13.sp, lineHeight = if (large) 21.sp else 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(textDirection = TextDirection.Content)) }
            }
        }
        val price: @Composable (Modifier, Boolean) -> Unit = { modifier, wide ->
            Column(modifier, horizontalAlignment = if (wide) Alignment.Start else Alignment.End) {
                if (item.official == null && onSavePrice != null) EmptySellingPrice(currency, onSavePrice, name = item.name, cost = item.purchasePrice.takeIf { showCosts })
                else if (item.official == null && !item.imported) Text("No price", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Text(formatPrice(item.official), fontSize = priceSize, lineHeight = priceSize * 1.25f, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, style = TextStyle(textDirection = TextDirection.Ltr))
                if (item.official != null && (item.displayCurrency != null || wide)) Text(currency, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (asked != null) {
                    val color = if (verify) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    if (wide) { Text(askedLabel, style = MaterialTheme.typography.labelMedium, color = color, modifier = Modifier.padding(top = 4.dp)); Text(formatPrice(asked), fontSize = askedSize, lineHeight = askedSize * 1.3f, fontWeight = FontWeight.Bold, color = color, style = TextStyle(textDirection = TextDirection.Ltr)) }
                    else Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(askedLabel, fontSize = askedSize * 0.8f, color = color); Text(formatPrice(asked), fontSize = askedSize, fontWeight = FontWeight.Bold, color = color, style = TextStyle(textDirection = TextDirection.Ltr))
                    }
                }
            }
        }
        if (item.imported) name(Modifier.fillMaxWidth())
        else if (stacked) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { name(Modifier.fillMaxWidth()); price(Modifier.fillMaxWidth(), true) }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { name(Modifier.weight(1f)); price(Modifier, false) }
    }
}

/** Cost, stock, strips and dates in one quiet line that wraps. Only what is known takes room. */
@Composable
internal fun FactStrip(item: Medicine, fields: List<ImportedField>, large: Boolean) {
    val shown = fields.filter { it.field in factFields && it.value.isNotBlank() && !(it.field == ImportField.STRIP_PRICE && item.stripsPerPack != null && fields.any { other -> other.field == ImportField.STRIPS }) }
    if (shown.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        shown.forEach { field ->
            val expiry = if (field.field == ImportField.EXPIRY) looseMonth(field.value) else null
            val label = when (field.field) { ImportField.EXPIRY -> if (expiry != null && monthsLeft(expiry) < 0) "Expired" else "Expires"; ImportField.STRIPS -> if (item.stripPrice != null && item.stripsPerPack != null) "${item.stripsPerPack} strips" else "Strips"; else -> factLabel(field.field) }
            val value = when (field.field) {
                ImportField.WHOLESALE_PRICE -> item.purchasePrice?.let { formatAmount(it) } ?: field.value
                ImportField.QUANTITY -> item.quantity?.let(::formatPrice) ?: field.value
                ImportField.STRIPS -> item.stripPrice?.takeIf { item.stripsPerPack != null }?.let { "${formatPrice(it)} each" } ?: field.value
                ImportField.STRIP_PRICE -> item.stripPrice?.let(::formatPrice) ?: field.value
                ImportField.EXPIRY -> expiry?.let(::formatMonth) ?: field.value
                else -> field.value
            }
            val alert = when { expiresNow(expiry) -> MaterialTheme.colorScheme.error; expiresSoon(expiry) -> cautionColor; field.field == ImportField.QUANTITY && item.quantity == 0L -> cautionColor; else -> null }
            val size = if (large) 15.sp else 12.5.sp
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, Modifier.weight(1f, fill = false), fontSize = size, lineHeight = size * 1.35f, color = alert ?: field.color?.let(::colorFromHex) ?: MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.SemiBold, color = alert ?: field.color?.let(::colorFromHex) ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
            }
        }
    }
}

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
