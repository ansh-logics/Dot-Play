package com.anshbhatt.dotmusic.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * The desktop app's design tokens (src/styles/base.css + glass.css), copied value for value.
 * Rules carried over: pure black page, the album's colours are the only colour, one Nothing red
 * used sparingly (now-playing dot, switches that are on), nothing heavier than SemiBold,
 * every text size is one of DotType's, glass only over colour.
 */
object Dot {
    private val p get() = ThemeState.palette

    // Backgrounds (follow the active palette; the Legacy palette keeps the old skins as they were)
    val Black: Color get() = p.bg
    val Sidebar: Color get() = p.bg
    val Surface: Color get() = p.surface
    val Elevated: Color get() = p.surfaceHigh
    val Card: Color get() = p.text.copy(alpha = 0.04f)
    val CardPressed: Color get() = p.text.copy(alpha = 0.08f)

    // Accent (Nothing red on the classic palettes)
    val Red: Color get() = p.accent
    val RedPressed: Color get() = p.accent.copy(alpha = 0.88f)
    val RedGlow: Color get() = p.accent.copy(alpha = 0.45f)
    val RedSubtle: Color get() = p.accent.copy(alpha = 0.16f)
    val OnRed: Color get() = p.onAccent

    // Text
    val Text: Color get() = p.text
    val Text2: Color get() = p.text2
    val Text3: Color get() = p.text3

    // Borders
    val BorderSubtle: Color get() = p.text.copy(alpha = 0.06f)
    val BorderGlass: Color get() = p.text.copy(alpha = 0.12f)
    val BorderActive: Color get() = p.text.copy(alpha = 0.22f)

    // Glass
    val GlassFill: Color get() = p.text.copy(alpha = 0.06f)
    val GlassFillPressed: Color get() = p.text.copy(alpha = 0.10f)
    val GlassFillStrong: Color get() = p.text.copy(alpha = 0.14f)
    val GlassRim: Color get() = p.text.copy(alpha = 0.10f)
    val GlassPanelRim: Color get() = p.text.copy(alpha = 0.20f)

    /** True on the light Signature palettes. */
    val isLight: Boolean get() = p.isLight

    // Corner radii
    val RadiusXs = 4.dp
    val RadiusSm = 8.dp
    val RadiusMd = 12.dp
    val RadiusLg = 16.dp
    val RadiusXl = 20.dp
    val RadiusPanel = 28.dp

    // Rhythm (phone: the desktop's 48/16 scaled down for a narrow screen)
    val SpaceSection = 32.dp
    val SpaceHeading = 12.dp
    val SpaceEdge = 16.dp
}

/** The desktop type scale: every text size in the app is one of these. */
object DotType {
    val Xs2 = 10.sp   // tiny uppercase badges
    val Xs = 11.sp    // labels, timestamps
    val Sm = 12.sp    // secondary text
    val Md = 13.sp    // default UI text
    val Base = 14.sp  // inputs, list titles
    val Lg = 15.sp
    val Xl = 17.sp    // card and section titles
    val Xl2 = 22.sp   // shelf headings
    val Title = 28.sp // page titles
}

/** Ready-made text styles. Plain text is Geist; numbers that should look Nothing use Numeral (Doto). */
object DotText {
    val Title: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Title, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em, color = Dot.Text)
    val Heading: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Xl2, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.015).em, color = Dot.Text)
    val CardTitle: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Xl, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.005).em, color = Dot.Text)
    val Body: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Base, fontWeight = FontWeight.Normal, color = Dot.Text)
    val BodyStrong: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Base, fontWeight = FontWeight.SemiBold, color = Dot.Text)
    val Label: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Md, fontWeight = FontWeight.Medium, color = Dot.Text)
    val Caption: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Sm, fontWeight = FontWeight.Normal, color = Dot.Text2)
    val Micro: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Xs, fontWeight = FontWeight.Medium, color = Dot.Text3)
    val Badge: TextStyle get() = TextStyle(fontFamily = Geist, fontSize = DotType.Xs2, fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em, color = Dot.Text2)
    val Numeral: TextStyle get() = TextStyle(fontFamily = Doto, fontSize = DotType.Md, fontWeight = FontWeight.Bold, color = Dot.Text2)
}
