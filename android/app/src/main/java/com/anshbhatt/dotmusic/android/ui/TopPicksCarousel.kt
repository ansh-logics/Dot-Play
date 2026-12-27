package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.ui.player.PlayPauseGlyph
import kotlin.math.abs
import kotlinx.coroutines.launch

/** The carousel's measures and colours for one look and screen. */
@Immutable
internal class CarouselLook(
    val cover: Dp,
    /** How far from the middle the covers on both sides rest. */
    val neighbour: Dp,
    val corner: Dp,
    val title: TextUnit,
    val artist: TextUnit,
    val play: Dp,
    val dot: Color,
    val idleDot: Color,
    val longDot: Dp,
    /** The front cover throws a shadow, and pictures drift in their frames while they move. */
    val deep: Boolean,
)

/** In Glass and Plain the front cover is the hero of the page; elsewhere it keeps the size it had. */
@Composable
internal fun carouselLook(width: Dp): CarouselLook {
    val tiled = LocalSkin.current.tiled
    val cover = if (tiled) heroSize(width.value.toInt(), LocalConfiguration.current.screenHeightDp) else 224f
    return CarouselLook(
        cover = cover.dp,
        neighbour = neighbourAt(width.value, cover).dp,
        corner = if (tiled) 28.dp else 24.dp,
        title = if (tiled) 24.sp else DotType.Xl,
        artist = if (tiled) DotType.Lg else DotType.Md,
        play = if (tiled) 56.dp else 48.dp,
        dot = if (tiled) Dot.Text else Dot.Red,
        idleDot = Dot.Text.copy(alpha = if (tiled) 0.30f else 0.16f),
        longDot = if (tiled) 22.dp else 16.dp,
        deep = tiled && !LocalReduceEffects.current,
    )
}

/**
 * Today's picks as covers to flick through; the front one plays on a tap. It runs round without an
 * end. [onFocus] hears which one is in front once it has come to rest. With [onTogglePlay] the
 * song that is on pauses and goes on from here; without it a tap starts it again.
 */
@Composable
fun TopPicksCarousel(
    items: List<Song>,
    currentVideoId: String?,
    isPlaying: Boolean,
    onPlay: (Song) -> Unit,
    onFocus: (Song) -> Unit = {},
    onTogglePlay: (() -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val count = items.size
    val pager = rememberPagerState(initialPage = if (count > 1) count * 500 else 0) { if (count > 1) count * 1000 else 1 }
    val scope = rememberCoroutineScope()
    val focus by rememberUpdatedState(onFocus)
    LaunchedEffect(pager, items) {
        snapshotFlow { pager.settledPage }.collect { items.getOrNull(it % count)?.let(focus) }
    }
    fun show(page: Int) {
        if (page in 0 until pager.pageCount) {
            scope.launch { pager.animateScrollToPage(page, animationSpec = spring(0.9f, 260f)) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val look = carouselLook(width)
        val side = (width - look.cover) / 2
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.CenterStart) {
                HorizontalPager(
                    state = pager,
                    pageSize = PageSize.Fixed(look.cover),
                    contentPadding = PaddingValues(horizontal = side),
                    beyondViewportPageCount = 1,
                    userScrollEnabled = count > 1,
                    modifier = Modifier.fillMaxWidth(),
                ) { page ->
                    val song = items[page % count]
                    val isOn = song.videoId == currentVideoId
                    PickCover(
                        song = song,
                        isOn = isOn,
                        pausable = isOn && isPlaying && onTogglePlay != null,
                        look = look,
                        at = { page - pager.currentPage - pager.currentPageOffsetFraction },
                        onClick = {
                            when {
                                pager.currentPage != page -> show(page)
                                isOn && onTogglePlay != null -> onTogglePlay()
                                else -> onPlay(song)
                            }
                        },
                        // Which cover lies on top changes while they are placed, not by composing them again.
                        modifier = Modifier.layout { measurable, constraints ->
                            val cover = measurable.measure(constraints)
                            layout(cover.width, cover.height) {
                                cover.place(0, 0, zIndex = -abs(page - pager.currentPage).toFloat())
                            }
                        },
                    )
                }
                if (count > 1) {
                    // In the middle of what can be seen of the covers on both sides.
                    val outer = width / 2 - look.neighbour - look.cover * SIDE_SCALE / 2
                    val middle = (outer + side) / 2 - 24.dp
                    Arrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous pick", Modifier.offset(x = middle)) { show(pager.targetPage - 1) }
                    Arrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next pick", Modifier.offset(x = width - middle - 48.dp)) { show(pager.targetPage + 1) }
                }
            }
            PickWords(items, pager, look)
            if (count > 1) PickDots(count, look, at = { pager.currentPage + pager.currentPageOffsetFraction })
        }
    }
}

/** One cover. [at] says how many pages it is from the front, also in between; it is only asked while drawing. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickCover(
    song: Song,
    isOn: Boolean,
    pausable: Boolean,
    look: CarouselLook,
    at: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(look.corner)
    val press = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(look.cover)
            .graphicsLayer {
                val away = at()
                val scale = coverScale(away)
                scaleX = scale
                scaleY = scale
                // The pager has already moved it a whole page's width for each page.
                translationX = coverAt(away, look.neighbour.toPx(), size.width) - away * size.width
                alpha = coverAlpha(away)
                if (look.deep) {
                    this.shape = shape
                    shadowElevation = 22.dp.toPx() * (1f - abs(away)).coerceAtLeast(0f)
                }
            }
            .pressScale(press)
            .clip(shape)
            .background(Dot.Elevated)
            .edgeLine(shape)
            .combinedClickable(
                interactionSource = press,
                indication = null,
                onClickLabel = if (pausable) "Pause" else "Play",
                role = Role.Button,
                onLongClickLabel = "More options",
                onLongClick = holdForMenu(song),
                onClick = onClick,
            )
            .semantics { contentDescription = "${song.title} by ${song.artist}" },
    ) {
        PickPicture(song.thumbnail, look, at)
        if (isOn && look.deep) OnNow(Modifier.align(Alignment.BottomStart).padding(14.dp).fadeAway(at))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(if (look.play > 50.dp) 14.dp else 12.dp)
                .fadeAway(at)
                .size(look.play)
                .clip(CircleShape)
                .background(Dot.Text),
        ) {
            PlayPauseGlyph(playing = pausable, color = Dot.Black, modifier = Modifier.size(look.play * 0.44f))
        }
    }
}

/** The picture in its frame, darker the further it is from the front. */
@Composable
private fun PickPicture(url: String?, look: CarouselLook, at: () -> Float) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().drawWithContent {
            drawContent()
            drawRect(Color.Black, alpha = 0.48f * abs(at()).coerceAtMost(1f))
        },
    ) {
        if (url.isNullOrBlank()) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Dot.Text3, modifier = Modifier.size(72.dp))
        } else {
            AsyncImage(
                model = thumb(url, 800),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (look.deep) Modifier.drift(at) else Modifier),
            )
        }
    }
}

/** The picture lags a little behind its frame, as if it lay deeper. In front it fills the frame exactly. */
private fun Modifier.drift(at: () -> Float): Modifier = graphicsLayer {
    val away = at().coerceIn(-1f, 1f)
    val zoom = 1f + 0.12f * abs(away)
    scaleX = zoom
    scaleY = zoom
    translationX = -away * size.width * 0.05f
}

/** For what only the front cover has: gone long before the cover has left the front. */
private fun Modifier.fadeAway(at: () -> Float): Modifier = graphicsLayer {
    alpha = (1f - 3.5f * abs(at())).coerceIn(0f, 1f)
}

/** Says that this one is the song that is on. */
@Composable
private fun OnNow(modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        LiveDot()
        Text("On now", style = DotText.Label.copy(fontSize = DotType.Sm, color = Color.White), modifier = Modifier.padding(start = 8.dp))
    }
}

/** Title and artist of the cover in front. They fade out and in while the covers change places. */
@Composable
private fun PickWords(items: List<Song>, pager: PagerState, look: CarouselLook) {
    val index by remember(pager, items) { derivedStateOf { pager.currentPage % items.size } }
    val song = items[index]
    Column(
        Modifier
            .padding(top = if (look.deep) 18.dp else 14.dp, start = 24.dp, end = 24.dp)
            .graphicsLayer { alpha = (1f - 2.6f * abs(pager.currentPageOffsetFraction)).coerceIn(0f, 1f) },
    ) {
        BounceMarquee(
            text = remember(song.title) { AnnotatedString(song.title) },
            style = TextStyle(
                fontFamily = Geist,
                fontSize = look.title,
                lineHeight = 1.25.em,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = if (look.title.value > 20f) (-0.02).em else (-0.005).em,
                color = Dot.Text,
            ),
        )
        BounceMarquee(
            text = artistLinks(song.artist),
            style = TextStyle(fontFamily = Geist, fontSize = look.artist, lineHeight = 1.35.em, color = Dot.Text2),
        )
    }
}

/** Where the carousel stands. The long dot runs along with the finger. */
@Composable
private fun PickDots(count: Int, look: CarouselLook, at: () -> Float) {
    val size = 6.dp
    val gap = 6.dp
    Spacer(
        Modifier
            .padding(top = 14.dp)
            .size(width = size * count + gap * (count - 1) + (look.longDot - size), height = size)
            .drawBehind {
                val here = at()
                var x = 0f
                for (i in 0 until count) {
                    val share = dotShare(i, here, count)
                    val wide = lerp(size.toPx(), look.longDot.toPx(), share)
                    drawRoundRect(
                        color = lerp(look.idleDot, look.dot, share),
                        topLeft = Offset(x, 0f),
                        size = Size(wide, this.size.height),
                        cornerRadius = CornerRadius(this.size.height / 2f),
                    )
                    x += wide + gap.toPx()
                }
            },
    )
}

/** An arrow over the cover beside the front one: always light on dark, since a picture lies under it. */
@Composable
private fun Arrow(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(press, indication = null, role = Role.Button, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .pressScale(press)
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}
