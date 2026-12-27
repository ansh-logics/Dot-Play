package com.anshbhatt.dotmusic.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import com.anshbhatt.dotmusic.android.R

private val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

// The app's own two fonts are part of the app: they are there from the very first frame, without
// a moment in another font, and on phones that can't fetch any.
val Doto: FontFamily = FontFamily(Font(R.font.doto_700, FontWeight.Bold))

val SpaceGrotesk: FontFamily = FontFamily(
    Font(googleFont = GoogleFont("Space Grotesk"), fontProvider = provider, weight = FontWeight.SemiBold),
)

val Geist: FontFamily = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    // Google's cut also has the Vietnamese letters; until it has loaded, ours stands in.
    Font(googleFont = GoogleFont("Geist"), fontProvider = provider, weight = FontWeight.SemiBold),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)

val Mukta: FontFamily = FontFamily(
    Font(googleFont = GoogleFont("Mukta"), fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = GoogleFont("Mukta"), fontProvider = provider, weight = FontWeight.SemiBold),
)

val BalooPaaji: FontFamily = FontFamily(
    Font(googleFont = GoogleFont("Baloo Paaji 2"), fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = GoogleFont("Baloo Paaji 2"), fontProvider = provider, weight = FontWeight.SemiBold),
)

val BarlowCondensed: FontFamily = FontFamily(
    Font(googleFont = GoogleFont("Barlow Condensed"), fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = GoogleFont("Barlow Condensed"), fontProvider = provider, weight = FontWeight.SemiBold),
)

val ShareTechMono: FontFamily = FontFamily(
    Font(googleFont = GoogleFont("Share Tech Mono"), fontProvider = provider, weight = FontWeight.Normal),
)

val VT323: FontFamily = FontFamily(
    Font(googleFont = GoogleFont("VT323"), fontProvider = provider, weight = FontWeight.Normal),
)

/** Older names kept so existing screens compile; the values are now the desktop's (see Dot). */
object DotColors {
    private val p get() = ThemeState.palette
    val Dot: Color get() = p.accent
    val Surface: Color get() = p.surface
    val ContainerLow: Color get() = p.surface
    val Container: Color get() = p.surfaceHigh
    val ContainerHigh: Color get() = p.surfaceHigh
    val ContainerHighest: Color get() = p.border
    val OnSurface: Color get() = p.text
    val Secondary: Color get() = p.text2
    val Outline: Color get() = p.text.copy(alpha = 0.12f)
    val Inverse: Color get() = p.text
    val OnInverse: Color get() = p.bg
}
