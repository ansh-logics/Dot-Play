package com.anshbhatt.dotmusic.android.ui.pod

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.VT323

data class PodLcdTheme(
    val mono: Boolean,
    val background: Color,
    val text: Color,
    val subText: Color,
    val selectionBrush: Brush,
    val selectionText: Color,
    val barBrush: Brush,        // title bar background
    val barText: Color,
    val barLine: Color,         // line under the title bar
    val font: FontFamily,
    val titleSize: TextUnit,    // row title
    val subSize: TextUnit,      // row subtitle
    val barSize: TextUnit,
    val rowHeight: Dp,          // single-line row
    val richRowHeight: Dp,      // row with thumbnail + subtitle (colour only)
)

object PodThemes {
    private val colour = PodLcdTheme(
        mono = false,
        background = Color(0xFFFFFFFF),
        text = Color(0xFF111111),
        subText = Color(0xFF6A6A70),
        selectionBrush = Brush.verticalGradient(listOf(Color(0xFF5AA3F2), Color(0xFF1F6FD0))),
        selectionText = Color.White,
        barBrush = Brush.verticalGradient(listOf(Color(0xFFFDFDFD), Color(0xFFD6D9DE))),
        barText = Color(0xFF222222),
        barLine = Color(0xFF9AA0A8),
        font = FontFamily.Default,
        titleSize = 15.sp,
        subSize = 12.sp,
        barSize = 13.sp,
        rowHeight = 30.dp,
        richRowHeight = 42.dp,
    )

    private val mono = PodLcdTheme(
        mono = true,
        background = Color(0xFFA9B8A6),
        text = Color(0xFF1B2419),
        subText = Color(0xFF2F3A2D),
        selectionBrush = SolidColor(Color(0xFF1B2419)),
        selectionText = Color(0xFFA9B8A6),
        barBrush = SolidColor(Color.Transparent),
        barText = Color(0xFF1B2419),
        barLine = Color(0xFF1B2419),
        font = VT323,
        titleSize = 22.sp,
        subSize = 18.sp,
        barSize = 21.sp,
        rowHeight = 32.dp,
        richRowHeight = 32.dp,
    )

    fun lcd(style: PodScreenStyle): PodLcdTheme = when (style) {
        PodScreenStyle.COLOUR -> colour
        PodScreenStyle.MONO -> mono
    }
}
