@file:OptIn(ExperimentalFoundationApi::class)

package com.atube

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import android.content.res.Configuration
import android.app.UiModeManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage

/** Spacing: every gap and padding of the redesigned screens is one of these (0.12). */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** The smallest touch target (Material, Android accessibility). */
val Touch = 48.dp

class ItemAction(val icon: Int, val label: String, val run: () -> Unit)

/**
 * What an item's menu shows: a header (picture, title, subtitle) and groups of actions with lines between them.
 * One menu per item, opened the same way everywhere: ⋮, a long-press, a right-click, or TalkBack's actions.
 */
class Menu(val title: String, val sub: String?, val image: String?, val round: Boolean, val groups: List<List<ItemAction>>) {
    val actions get() = groups.flatten()
}

/** The open item menu (Sheets.menu), drawn at the root. */
@Composable
fun ActionSheet() {
    val m = Sheets.menu
    var last by remember { mutableStateOf(m) }
    if (m != null) last = m
    GlassSheet(m != null, { Sheets.menu = null }) {
        val menu = last ?: return@GlassSheet
        Row(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            menu.image?.let {
                val shape = if (menu.round) Modifier.size(Touch).clip(CircleShape) else Modifier.width(96.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small)
                AsyncImage(it, null, shape.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Text(menu.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                menu.sub?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            menu.groups.filter { it.isNotEmpty() }.forEachIndexed { k, group ->
                if (k > 0) HorizontalDivider(Modifier.padding(horizontal = Space.l, vertical = Space.xs), color = MaterialTheme.colorScheme.outlineVariant)
                group.forEach { a -> ActionRow(a.icon, a.label) { Sheets.menu = null; a.run() } }
            }
        }
    }
}

/** A row of a menu or a list of links: icon, label (and a line under it), at least 48 dp tall. */
@Composable
fun ActionRow(icon: Int, label: String, modifier: Modifier = Modifier, sub: String? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = Touch).clickable(onClick = onClick).padding(horizontal = Space.l, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing?.invoke()
    }
}

/** ⋮: the item's menu. */
@Composable
fun MoreButton(menu: () -> Menu) = IconButton({ Sheets.menu = menu() }) {
    Icon(painterResource(R.drawable.ic_more_vert), "More actions", tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * An item's taps: a tap opens it; a long-press or a right-click shows its menu (the one ⋮ shows), and TalkBack
 * offers the same actions.
 */
@Composable
fun Modifier.itemGestures(menu: () -> Menu, onClick: () -> Unit): Modifier {
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(menu)
    return focusRing().pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                    e.changes.forEach { it.consume() } // not a tap: the click below never sees it
                    Sheets.menu = current()
                }
            }
        }
    }.combinedClickable(
        onLongClickLabel = "More actions",
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            Sheets.menu = current()
        },
        onClick = onClick,
    ).semantics { customActions = current().actions.map { a -> CustomAccessibilityAction(a.label) { a.run(); true } } }
}

/** Nothing to show (yet): a picture, what's going on, and what to do about it. */
@Composable
fun EmptyState(
    icon: Int, title: String, body: String? = null, action: Pair<String, () -> Unit>? = null, second: Pair<String, () -> Unit>? = null, modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Icon(painterResource(icon), null, Modifier.size(Touch), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        if (action != null || second != null) Row(Modifier.padding(top = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            action?.let { (label, run) -> Button(run) { Text(label) } }
            second?.let { (label, run) -> OutlinedButton(run) { Text(label) } }
        }
    }
}

/** A list or page that failed to load, with Retry when trying again can help. */
@Composable
fun ErrorState(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier, second: Pair<String, () -> Unit>? = null) =
    EmptyState(R.drawable.ic_cloud_off, "Couldn't load this", message, onRetry?.let { "Retry" to it }, second, modifier = modifier)

@Composable
fun Loading(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().padding(Space.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

/** A video card's shape while the first page loads, so the layout doesn't jump when it arrives. Pulses gently, unless animations are off. */
@Composable
fun SkeletonCard(label: String? = null) {
    val pulse = if (Motion.reduced || Power.saver) null
    else rememberInfiniteTransition("skeleton").animateFloat(.45f, .9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), "pulse")
    val c = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier.graphicsLayer { alpha = pulse?.value ?: .7f }.clearAndSetSemantics { label?.let { contentDescription = it } },
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(c))
        Box(Modifier.fillMaxWidth(.9f).height(14.dp).clip(MaterialTheme.shapes.small).background(c))
        Box(Modifier.fillMaxWidth(.6f).height(12.dp).clip(MaterialTheme.shapes.small).background(c))
    }
}

/** `n` skeleton cards in a grid's own columns; TalkBack hears "Loading" once. */
fun LazyGridScope.skeleton(n: Int = 6) = items(n, key = { "skeleton$it" }) { SkeletonCard(if (it == 0) "Loading" else null) }

/** "1 video", "12 videos". */
fun videos(n: Number) = if (n.toLong() == 1L) "1 video" else "$n videos"

/** A section's title, with an optional action at the end ("View all"). */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = Touch).padding(start = Space.l, end = Space.xs, top = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        action?.let { (label, run) -> TextButton(run) { Text(label) } }
    }
}

/** A one-time hint where it applies; its X hides it for good (Settings › Advanced › Show tips again). */
@Composable
fun Tip(id: String, text: String, modifier: Modifier = Modifier) {
    val p = App.prefs
    if (id in p.tipsSeen) return
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(c.secondaryContainer).padding(start = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Icon(painterResource(R.drawable.ic_info), null, Modifier.size(20.dp), tint = c.onSecondaryContainer)
        Text(text, Modifier.weight(1f).padding(vertical = Space.m), style = MaterialTheme.typography.bodyMedium, color = c.onSecondaryContainer)
        IconButton({ p.tipsSeen = p.tipsSeen + id }) { Icon(painterResource(R.drawable.ic_close), "Dismiss tip", tint = c.onSecondaryContainer) }
    }
}

@Composable
fun searchFieldColors() = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .6f).let { fill ->
    TextFieldDefaults.colors(
        focusedContainerColor = fill, unfocusedContainerColor = fill,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    )
}

/** A search field inside a page (History, Settings), shaped like the one in the top bar. */
@Composable
fun SearchField(value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onSearch: (() -> Unit)? = null) = TextField(
    value, onValue, modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s).typing(),
    placeholder = { Text(placeholder) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
    keyboardOptions = KeyboardOptions(imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Done),
    keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
    trailingIcon = if (value.isEmpty()) null else { { IconButton({ onValue("") }) { Icon(painterResource(R.drawable.ic_close), "Clear the search") } } },
    colors = searchFieldColors(),
)

/** An Android TV (or Google TV): its own defaults (Prefs), focus rings, overscan, and the remote's keys (Main). */
fun isTv(ctx: Context) = ctx.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

object Tv {
    /** A TV, or (debug builds, e2e on a phone) `prefs.forceTv`. Set at start (App). */
    var on = false
}

/** The remote's D-pad and keyboards' arrows land somewhere visible: a 3 dp ring, a little bigger. Touch never focuses, so phones don't see it. */
@Composable
fun Modifier.focusRing(shape: Shape = MaterialTheme.shapes.large): Modifier {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused && !Motion.reduced) 1.05f else 1f, label = "focus")
    val ring = if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
    return graphicsLayer { scaleX = scale; scaleY = scale }.then(ring).onFocusChanged { focused = it.isFocused }
}

/** Lists of rows stay readable on wide screens: `max` wide at most, in the middle. */
@Composable
fun Narrow(max: Dp = 840.dp, content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = max)) { content() } }

/** A web page in the browser; a phone without one gets a message instead of a crash. */
fun openWeb(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Snack.show("No app can open $url") }
}
