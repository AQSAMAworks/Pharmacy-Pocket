package com.aqsama.pharmacypocket.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal enum class MainTab { MEDICINES, PURCHASES }

internal class PeekChoice(val symbol: AppSymbol, val label: String, val detail: String? = null, val onChoose: () -> Unit)

/**
 * The card a held dock item opens. The finger that opened it chooses by sliding: letting go on a row does it, letting go
 * where it started keeps the card open for a tap, letting go anywhere else means never mind.
 */
@Stable
internal class PeekState {
    var choices by mutableStateOf<List<PeekChoice>>(emptyList()); private set
    var anchor by mutableStateOf(Rect.Zero); private set
    var highlighted by mutableIntStateOf(-1); private set
    var following by mutableStateOf(false); private set
    val rows = mutableStateMapOf<Int, Rect>()
    private var left = false

    val open: Boolean get() = choices.isNotEmpty()

    fun show(options: List<PeekChoice>, from: Rect, byFinger: Boolean) {
        rows.clear(); highlighted = -1; left = false; following = byFinger; anchor = from; choices = options
    }

    /** Returns true when another row lit up, so the caller can tick. */
    fun follow(position: Offset): Boolean {
        if (!anchor.inflate(12f).contains(position)) left = true
        val next = rows.entries.firstOrNull { position in it.value }?.key ?: -1
        if (next == highlighted) return false
        highlighted = next
        return next >= 0
    }

    fun release(): PeekChoice? {
        following = false
        val choice = choices.getOrNull(highlighted)
        if (choice != null || left) close()
        return choice
    }

    fun close() { choices = emptyList(); highlighted = -1; following = false; rows.clear() }
}

internal class DockModel(
    val tab: MainTab,
    val onTab: (MainTab) -> Unit,
    val waiting: Int,
    val medicineChoices: List<PeekChoice>,
    val purchaseChoices: List<PeekChoice>,
    val addChoices: List<PeekChoice>,
    val addLabel: String,
    /** Null when the button only opens its choices. */
    val onAdd: (() -> Unit)?,
    val onScan: () -> Unit,
    val searchHint: String,
    /** Something in the side menu needs the pharmacist. */
    val attention: Boolean = false,
)

private val DockItemHeight = 56.dp

/** The frame both tabs share: the dock keeps its place while the screen above it changes. */
@Composable
internal fun DockScaffold(
    dock: DockModel, query: String, onQuery: (String) -> Unit, searching: Boolean, onSearching: (Boolean) -> Unit,
    topBar: @Composable () -> Unit, above: (@Composable () -> Unit)? = null,
    /** Takes the place of the tabs while several medicines are selected. */
    actions: (@Composable RowScope.() -> Unit)? = null, content: @Composable (PaddingValues) -> Unit,
) {
    val peek = remember { PeekState() }
    var aboveVisible by remember { mutableStateOf(true) }
    val scroll = remember {
        object : NestedScrollConnection {
            private var travel = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                travel = if (consumed.y * travel < 0) consumed.y else travel + consumed.y
                if (travel < -60f) aboveVisible = false else if (travel > 40f || available.y > 0f) aboveVisible = true
                return Offset.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Scaffold(Modifier.fillMaxSize().nestedScroll(scroll), topBar = topBar, contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = { DockBar(dock, peek, query, onQuery, searching, onSearching, above, aboveVisible, actions) }, content = content)
        PeekCard(peek)
    }
}

@Composable
private fun DockBar(dock: DockModel, peek: PeekState, query: String, onQuery: (String) -> Unit, searching: Boolean, onSearching: (Boolean) -> Unit,
    above: (@Composable () -> Unit)?, aboveVisible: Boolean, actions: (@Composable RowScope.() -> Unit)?) {
    val ground = MaterialTheme.colorScheme.background
    // The list fades out before it reaches the dock instead of showing in slices around it.
    Surface(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.35f to ground)).navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column {
            if (above != null) AnimatedVisibility(aboveVisible && !searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { above() }
            if (searching) SearchField(query, onQuery, dock.searchHint, onClose = { onSearching(false) }, onScan = dock.onScan)
            else if (actions != null) Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
            else Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DockTab(AppSymbol.PILL, "Medicines", dock.tab == MainTab.MEDICINES, 0, dock.medicineChoices, peek) { dock.onTab(MainTab.MEDICINES) }
                DockTab(AppSymbol.RECEIPT, "Purchases", dock.tab == MainTab.PURCHASES, dock.waiting, dock.purchaseChoices, peek) { dock.onTab(MainTab.PURCHASES) }
                Surface(onClick = { onSearching(true) }, modifier = Modifier.weight(1f).height(48.dp).semantics { contentDescription = dock.searchHint },
                    shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    BoxWithConstraints { val wide = maxWidth >= 100.dp
                    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (wide) Arrangement.spacedBy(8.dp) else Arrangement.Center) {
                        AppIcon(AppSymbol.SEARCH, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier)
                        if (wide) Text(query.ifBlank { "Search" }, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = with(LocalDensity.current) { 15.sp * (1.1f / fontScale).coerceAtMost(1f) })
                    } }
                }
                var bounds by remember { mutableStateOf(Rect.Zero) }
                val view = LocalView.current
                Surface(modifier = Modifier.size(DockItemHeight, 48.dp).onGloballyPositioned { bounds = it.boundsInRoot() }
                    .holdToPeek(peek, dock.addChoices, { bounds })
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button) { Haptics.action(view); dock.onAdd?.invoke() ?: peek.show(dock.addChoices, bounds, byFinger = false) }
                    .semantics { contentDescription = dock.addLabel },
                    shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Box(contentAlignment = Alignment.Center) { AppIcon(AppSymbol.ADD) }
                }
            }
        }
    }
}

@Composable
private fun DockTab(symbol: AppSymbol, label: String, selected: Boolean, badge: Int, choices: List<PeekChoice>, peek: PeekState, onClick: () -> Unit) {
    val view = LocalView.current
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    // A dock has a fixed height. Its two words stop growing where they would no longer fit; the icon still says it.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.1f))) { Box(Modifier.width(68.dp).height(DockItemHeight).onGloballyPositioned { bounds = it.boundsInRoot() }
        .holdToPeek(peek, choices) { bounds }
        .clip(RoundedCornerShape(18.dp))
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .selectable(selected, role = Role.Tab) { if (!selected) Haptics.selection(view); onClick() },
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BadgedBox(badge = { if (badge > 0) Badge(Modifier.offset(x = (-2).dp, y = 5.dp), containerColor = cautionColor, contentColor = MaterialTheme.colorScheme.surface) { Text(badge.toString()) } }) { AppIcon(symbol, tint = color) }
            Text(label, color = color, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
                autoSize = TextAutoSize.StepBased(8.sp, 11.sp, 0.5.sp), modifier = Modifier.padding(horizontal = 4.dp))
        }
    } }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, onClose: () -> Unit, onScan: () -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Coming back to a finished search shows its results, not the keyboard.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Row(Modifier.fillMaxWidth().height(DockItemHeight + 12.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { focusManager.clearFocus(); onQuery(""); onClose() }) { AppIcon(AppSymbol.BACK, "Close search") }
        BasicTextField(query, onQuery, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            })
        if (query.isNotEmpty()) IconButton(onClick = { onQuery(""); focus.requestFocus() }) { AppIcon(AppSymbol.CLOSE, "Clear search") }
        else IconButton(onClick = onScan) { AppIcon(AppSymbol.CAMERA, "Scan a package") }
    }
}

/** Taps stay with the clickable below; a hold takes the finger over and follows it until it lifts. */
private fun Modifier.holdToPeek(peek: PeekState, choices: List<PeekChoice>, bounds: () -> Rect): Modifier = composed {
    val view = LocalView.current
    val current by rememberUpdatedState(choices)
    this.semantics {
        customActions = choices.map { choice -> CustomAccessibilityAction(choice.label) { choice.onChoose(); true } }
    }.pointerInput(peek) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                    if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                }
                @Suppress("UNREACHABLE_CODE") true
            }
            if (ended != null || current.isEmpty()) return@awaitEachGesture
            peek.show(current, bounds(), byFinger = true); Haptics.hold(view)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) {
                        peek.release()?.let { Haptics.confirm(view); it.onChoose() }
                        break
                    }
                    if (peek.follow(bounds().topLeft + change.position)) Haptics.selection(view)
                }
            } finally { if (peek.following) peek.close() }
        }
    }
}

@Composable
private fun PeekCard(peek: PeekState) {
    val view = LocalView.current
    BackHandler(peek.open) { peek.close() }
    val shown by animateFloatAsState(if (peek.open) 1f else 0f, if (peek.open) spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow) else spring(stiffness = Spring.StiffnessMedium), label = "peek")
    // The rows stay drawn while the card leaves.
    var last by remember { mutableStateOf<List<PeekChoice>>(emptyList()) }
    if (peek.open) last = peek.choices
    if (shown < 0.01f && !peek.open) return
    BoxWithConstraints(Modifier.fillMaxSize()
        .background(Color.Black.copy(alpha = 0.32f * shown.coerceIn(0f, 1f)))
        .then(if (peek.open && !peek.following) Modifier.clickable(interactionSource = null, indication = null, onClickLabel = "Close") { peek.close() } else Modifier)) {
        val density = LocalDensity.current
        val width = minOf(maxWidth - 24.dp, 300.dp)
        val x = with(density) {
            val half = width.toPx() / 2
            (peek.anchor.center.x - half).coerceIn(12.dp.toPx(), (maxWidth.toPx() - 12.dp.toPx() - half * 2).coerceAtLeast(12.dp.toPx()))
        }
        val bottom = with(density) { (maxHeight.toPx() - peek.anchor.top).coerceAtLeast(0f).toDp() } + 14.dp
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Surface(Modifier.align(Alignment.BottomStart).offset { IntOffset(x.roundToInt(), 0) }.padding(bottom = bottom).width(width).graphicsLayer {
                val scale = 0.86f + 0.14f * shown
                scaleX = scale; scaleY = scale; alpha = shown.coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(((peek.anchor.center.x - x) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f), 1f)
            }, shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 16.dp) {
                Column(Modifier.padding(8.dp)) {
                    last.forEachIndexed { index, choice ->
                        val lit = peek.highlighted == index
                        val grow by animateFloatAsState(if (lit) 1.04f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "row")
                        Row(Modifier.fillMaxWidth().graphicsLayer { scaleX = grow; scaleY = grow }
                            .onGloballyPositioned { if (peek.open) peek.rows[index] = it.boundsInRoot() }
                            .clip(RoundedCornerShape(16.dp)).background(if (lit) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable(enabled = peek.open, role = Role.Button) { Haptics.action(view); peek.close(); choice.onChoose() }
                            .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            AppIcon(choice.symbol, tint = if (lit) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(choice.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                choice.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Identity and rare things only: the name of the place, and what narrows it. */
@Composable
internal fun MainTopBar(title: String, detail: String, onMenu: () -> Unit, waiting: Boolean = false, actions: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMenu, modifier = Modifier.semantics { if (waiting) stateDescription = "Something needs you" }) {
                BadgedBox(badge = { if (waiting) Badge(containerColor = cautionColor) }) { AppIcon(AppSymbol.MENU, "Lists and settings") }
            }
            Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                Text(title, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
    }
}

@Composable
internal fun TopToggle(symbol: AppSymbol, description: String, active: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    IconButton(onClick = { Haptics.selection(view); onClick() }, modifier = Modifier.semantics { contentDescription = description },
        colors = if (active) IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
        else IconButtonDefaults.iconButtonColors()) { AppIcon(symbol) }
}
