package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.auth.AccountProfile

/**
 * The top of every tab: the logo, on Home the greeting, and the account. [shown] is how much of it
 * there is (a page opened on top has a bar of its own), [home] how much of that is Home; both are
 * read while drawing.
 */
@Composable
internal fun ShellHeader(
    shown: () -> Float,
    home: () -> Float,
    account: AccountProfile?,
    onLogo: () -> Unit,
    onAccount: () -> Unit,
    onSettings: () -> Unit,
    onRemote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val there by remember { derivedStateOf { shown() > 0f } }
    if (!there) return
    val onHome by remember { derivedStateOf { home() > 0f } }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val gone = 1f - shown()
                translationY = -gone * (size.height + 8.dp.toPx())
                alpha = 1f - gone
            }
            .statusBarsPadding()
            // 6 dp less than the page's own margins: that much of the buttons can't be seen.
            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp),
    ) {
        HeaderButton(RoundedCornerShape(12.dp), rim = 0.40f, label = "dot music, home", onClick = onLogo) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(DotColors.Dot))
        }
        Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
            if (onHome && LocalSkin.current != Skin.CASSETTE) CompositionLocalProvider(LocalDensity provides headerDensity) {
                Column(Modifier.graphicsLayer { alpha = home() }.padding(horizontal = 6.dp)) {
                    Text(
                        text = greeting(),
                        fontFamily = Geist,
                        fontSize = DotType.Xs,
                        lineHeight = DotType.Xs * HEADER_LINE,
                        color = Dot.Text2,
                        maxLines = 1,
                    )
                    Text(
                        text = "Home",
                        fontFamily = Geist,
                        fontSize = DotType.Xl2,
                        lineHeight = DotType.Xl2 * HEADER_LINE,
                        fontWeight = FontWeight.SemiBold,
                        color = Dot.Text,
                        maxLines = 1,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }
        }
        var menuOpen by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        Box {
            HeaderButton(CircleShape, rim = 0.30f, label = "Account and settings", onClick = { focus.clearFocus(); menuOpen = true }) {
                if (account?.avatarUrl != null) {
                    AsyncImage(
                        model = account.avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                    )
                } else {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(20.dp))
                }
            }
            GlassDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                HeaderMenuItem(if (account != null) "Account" else "Sign in") { menuOpen = false; onAccount() }
                HeaderMenuItem("Settings") { menuOpen = false; onSettings() }
                HeaderMenuItem("Control your computer") { menuOpen = false; onRemote() }
            }
        }
    }
}

@Composable
private fun HeaderMenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text = label, fontFamily = Geist, fontSize = DotType.Base, color = Dot.Text) },
        onClick = onClick,
    )
}

/** 36 dp to look at, 48 to touch. */
@Composable
private fun HeaderButton(shape: Shape, rim: Float, label: String, onClick: () -> Unit, face: @Composable BoxScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(press, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .pressScale(press)
                .size(36.dp)
                .then(
                    if (LocalSkin.current == Skin.GLASS) {
                        Modifier.glassPane(shape)
                    } else {
                        Modifier
                            .clip(shape)
                            .background(DotColors.ContainerHigh)
                            .border(1.dp, DotColors.Outline.copy(alpha = rim), shape)
                    },
                ),
            contentAlignment = Alignment.Center,
            content = face,
        )
    }
}
