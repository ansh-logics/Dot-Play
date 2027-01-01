package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.SearchFilter

/* The pieces of the search page. */

/** Where you type. A pane of glass on Glass, a flat pill elsewhere. */
@Composable
internal fun SearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onFocus: (Boolean) -> Unit,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val ring = animateFloatAsState(if (focused) 0.42f else 0f, tween(200), label = "fieldRing")
    val style = TextStyle(fontFamily = Geist, fontSize = 16.sp, color = Dot.Text)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(Dot.Text),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier
            // A real keyboard's Enter searches as it is let go. Searching takes the focus away, and the rest of that
            // key press would open whatever has it then.
            .onPreviewKeyEvent {
                val enter = it.key == Key.Enter || it.key == Key.NumPadEnter
                if (enter && it.type == KeyEventType.KeyUp) onSearch()
                enter
            }
            .focusRequester(focus)
            .onFocusChanged {
                focused = it.isFocused
                onFocus(it.isFocused)
            },
        decorationBox = { field ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .glass(CircleShape)
                    .drawWithCache {
                        val line = Stroke(1.5.dp.toPx())
                        val inside = CircleShape.createOutline(size, layoutDirection, this)
                        onDrawBehind { drawOutline(inside, Dot.Text, alpha = ring.value, style = line) }
                    }
                    .padding(start = 16.dp, end = 4.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = Dot.Text2, modifier = Modifier.size(22.dp))
                Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (value.text.isEmpty()) Text("Songs, artists, albums", style = style.copy(color = Dot.Text2), maxLines = 1)
                    field()
                }
                if (value.text.isNotEmpty()) {
                    DotIconButton(Icons.Rounded.Close, "Clear", onClear, tint = Dot.Text2)
                }
            }
        },
    )
}

private val Filters = listOf(
    SearchFilter.ALL to "All",
    SearchFilter.SONGS to "Songs",
    SearchFilter.VIDEOS to "Videos",
    SearchFilter.ALBUMS to "Albums",
    SearchFilter.ARTISTS to "Artists",
    SearchFilter.PLAYLISTS to "Playlists",
)

@Composable
internal fun FilterChips(selected: SearchFilter, onSelect: (SearchFilter) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dot.SpaceEdge),
    ) {
        for ((filter, label) in Filters) {
            // The room above and below belongs to the chip's touch area.
            DotChip(label, selected = filter == selected, onClick = { onSelect(filter) }, Modifier.padding(vertical = 7.dp))
        }
    }
}

/** An earlier search or a suggestion. The button at the end removes the one and copies the other into the field. */
@Composable
internal fun SearchLineRow(
    line: SearchLine,
    typed: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onFill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Search", onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(start = Dot.SpaceEdge + 2.dp, end = 4.dp),
    ) {
        Icon(
            imageVector = if (line.recent) Icons.Rounded.History else Icons.Rounded.Search,
            contentDescription = null,
            tint = Dot.Text2,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = remember(line.text, typed) { newPartStrong(line.text, typed) },
            style = DotText.Body.copy(fontSize = 16.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
        )
        if (line.recent) {
            DotIconButton(Icons.Rounded.Close, "Remove ${line.text}", onRemove, tint = Dot.Text2, size = 44.dp)
        } else if (line.text != typed) {
            DotIconButton(Icons.Rounded.NorthWest, "Put ${line.text} in the field", onFill, tint = Dot.Text2, size = 44.dp)
        }
    }
}

/** What is typed already stays quiet, what a suggestion adds stands out. */
private fun newPartStrong(text: String, typed: String): AnnotatedString {
    if (typed.isEmpty() || text.length == typed.length || !text.startsWith(typed, ignoreCase = true)) return AnnotatedString(text)
    return buildAnnotatedString {
        withStyle(SpanStyle(color = Dot.Text2)) { append(text.take(typed.length)) }
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.drop(typed.length)) }
    }
}

/** The result that is most likely meant, big. A song plays right from here, anything else opens. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BestResult(item: MusicItem, isCurrent: Boolean, onClick: () -> Unit, onPlayNext: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val menu = LocalSongMenu.current
    val song = item.song
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .padding(horizontal = Dot.SpaceEdge)
            .fillMaxWidth()
            .pressScale(press)
            .glass(cardShape(28.dp))
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Button,
                onLongClickLabel = "More options",
                onLongClick = holdForMenu(song),
                onClick = onClick,
            )
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallCover(item.thumbnail, item.kind, size = 104.dp, radius = 18.dp)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isCurrent) {
                        LiveDot()
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (isCurrent) "On now" else item.kind.word, style = DotText.Label.copy(color = Dot.Text2))
                }
                Text(
                    text = item.title,
                    style = DotText.Heading,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
                val about = item.about()
                if (about.isNotEmpty()) {
                    Text(
                        text = if (song != null) artistLinks(about) else AnnotatedString(about),
                        style = DotText.Body.copy(color = Dot.Text2),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (song != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DotButton("Play", onClick, Modifier.weight(1f).height(48.dp), DotButtonKind.Primary, Icons.Rounded.PlayArrow)
                DotIconButton(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next", onPlayNext, kind = DotIconKind.Glass, size = 48.dp)
                DotIconButton(Icons.Rounded.MoreVert, "More options for ${item.title}", { menu?.show(song) }, kind = DotIconKind.Glass, size = 48.dp)
            }
        }
    }
}

/** Results still to come. */
@Composable
internal fun ResultsSkeleton(all: Boolean) {
    val pulse = rememberSkeletonPulse()
    Column(Modifier.padding(top = 8.dp)) {
        if (all) {
            Spacer(Modifier.padding(horizontal = Dot.SpaceEdge).fillMaxWidth().height(200.dp).skeleton(pulse, cardShape(28.dp)))
            Spacer(Modifier.height(24.dp))
        }
        // The shared rows start 4 dp further in than this page does.
        SkeletonRows(if (all) 6 else 9, Modifier.offset(x = (-4).dp), pulse)
    }
}

/** A few friendly words where there is nothing to show. */
@Composable
internal fun SearchMessage(icon: ImageVector, title: String, body: String, button: String = "", onClick: () -> Unit = {}) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        // It only scrolls where the keyboard leaves too little room for all of it.
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 40.dp, end = 40.dp, bottom = barRoom(120.dp)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(72.dp).clip(CircleShape).background(Dot.Text.copy(alpha = 0.08f)),
        ) {
            Icon(icon, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(32.dp))
        }
        Text(title, style = DotText.Heading, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
        Text(body, style = DotText.Body.copy(fontSize = DotType.Lg, lineHeight = 22.sp, color = Dot.Text2), textAlign = TextAlign.Center)
        if (button.isNotEmpty()) DotButton(button, onClick, Modifier.padding(top = 20.dp).height(48.dp), DotButtonKind.Primary)
    }
}

/** What stands under a group's heading as cards instead of rows. */
internal val SearchFilter.asCards: Boolean
    get() = this == SearchFilter.ARTISTS || this == SearchFilter.ALBUMS || this == SearchFilter.PLAYLISTS

/** What scrolls out at the top fades away there instead of being cut off below the field. */
internal fun Modifier.meltAtTop(list: LazyListState): Modifier = graphicsLayer {
    compositingStrategy = if (list.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithCache {
    val deep = 22.dp.toPx()
    val edge = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = deep)
    onDrawWithContent {
        drawContent()
        // It comes in with the first bit of scrolling.
        val out = if (list.firstVisibleItemIndex > 0) deep else minOf(deep, list.firstVisibleItemScrollOffset.toFloat())
        if (out > 0f) translate(top = out - deep) { drawRect(edge, size = Size(size.width, deep), blendMode = BlendMode.DstIn) }
    }
}

/**
 * Ends a page's content above the keyboard, however much of the screen lies below the page already.
 * [room] is what the content leaves free at its end anyway; that much may lie behind the keyboard.
 */
@Composable
internal fun Modifier.aboveKeyboard(room: Dp): Modifier {
    val keyboard = WindowInsets.ime
    var under by remember { mutableIntStateOf(0) }
    return onGloballyPositioned {
        under = (it.findRootCoordinates().size.height - it.positionInRoot().y - it.size.height).toInt()
    }.layout { measurable, constraints ->
        val covered = (keyboard.getBottom(this) - under - room.roundToPx()).coerceIn(0, constraints.maxHeight)
        val content = measurable.measure(constraints.copy(minHeight = 0, maxHeight = constraints.maxHeight - covered))
        // It takes up all the room as before, so what it measures doesn't change by it.
        layout(content.width, constraints.maxHeight) { content.place(0, 0) }
    }
}
