package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* Home before its shelves are there, or without them. */

/** Why there are no shelves and what to do about it. */
@Composable
internal fun HomeNotice(notice: Notice, icon: ImageVector, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(start = Dot.SpaceEdge, end = Dot.SpaceEdge, top = 10.dp)
            .fillMaxWidth()
            .glass(cardShape(28.dp))
            .padding(24.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(52.dp).clip(CircleShape).background(Dot.Text.copy(alpha = 0.10f)),
        ) {
            Icon(icon, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(26.dp))
        }
        Text(notice.title, style = DotText.Title, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
        Text(notice.body, style = DotText.Body.copy(fontSize = DotType.Lg, lineHeight = 22.sp, color = Dot.Text2))
        Spacer(Modifier.height(22.dp))
        DotButton(notice.button, onClick, Modifier.height(52.dp), kind = DotButtonKind.Primary)
    }
}

/** The carousel still to come: its front cover, the two behind it, a title and an artist. */
@Composable
internal fun CarouselSkeleton(pulse: State<Float>) {
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }) {
        val look = carouselLook(maxWidth)
        // Signature's faded word ends behind the covers, so it doesn't shine through these either.
        val page = if (LocalSkin.current == Skin.SIGNATURE) Dot.Black else Color.Transparent
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.fillMaxWidth().height(look.cover).coversToCome(look, page, pulse))
            Spacer(Modifier.padding(top = 24.dp).size(width = 168.dp, height = 20.dp).skeleton(pulse, CircleShape))
            Spacer(Modifier.padding(top = 10.dp).size(width = 96.dp, height = 13.dp).skeleton(pulse, CircleShape))
        }
    }
}

/** The front cover and what shows of the two behind it, on [page]'s colour. Drawn at one go, so none shines through another. */
private fun Modifier.coversToCome(look: CarouselLook, page: Color, pulse: State<Float>): Modifier = drawWithCache {
    fun cover(x: Float, scale: Float): Path {
        val half = look.cover.toPx() * scale / 2f
        return Path().apply { addRoundRect(RoundRect(Rect(Offset(x, size.height / 2f), half), CornerRadius(look.corner.toPx() * scale))) }
    }
    val middle = size.width / 2f
    val front = cover(middle, 1f)
    val behind = listOf(cover(middle - look.neighbour.toPx(), SIDE_SCALE), cover(middle + look.neighbour.toPx(), SIDE_SCALE))
    onDrawBehind {
        val alpha = 0.06f + 0.06f * pulse.value
        val sides = Dot.Text.copy(alpha = alpha * 0.6f).compositeOver(page)
        clipPath(front, ClipOp.Difference) { behind.forEach { drawPath(it, sides) } }
        drawPath(front, Dot.Text.copy(alpha = alpha).compositeOver(page))
    }
}

/** A shelf still to come: its name and either columns' worth of rows or cards. */
@Composable
internal fun ShelfSkeleton(cards: Boolean, pulse: State<Float>) {
    Column {
        Box(Modifier.height(44.dp).padding(start = Dot.SpaceEdge), contentAlignment = Alignment.CenterStart) {
            Spacer(Modifier.width(140.dp).height(20.dp).skeleton(pulse, CircleShape))
        }
        Spacer(Modifier.height(4.dp))
        // The shared rows start 4 dp further in than Home does.
        if (cards) {
            SkeletonCards(cardSize(), 3, Modifier.wrapContentWidth(Alignment.Start, unbounded = true), pulse)
        } else {
            SkeletonRows(4, Modifier.offset(x = (-4).dp), pulse)
        }
    }
}
