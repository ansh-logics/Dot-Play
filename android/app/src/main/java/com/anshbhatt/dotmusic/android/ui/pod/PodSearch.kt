package com.anshbhatt.dotmusic.android.ui.pod

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

@Composable
fun PodSearch(
    theme: PodLcdTheme,
    query: String,
    keyboardOpen: Boolean,
    retro: Boolean,
    dialLetter: String?,          // retro: letter under the finger, shown big in the middle of the LCD
    sectionTitle: String?,        // "Recent searches" / "Suggestions" / "Results" / null
    rows: List<PodRow>,
    frame: PodFrame,
    loading: Boolean,
    emptyText: String,
    onVisibleRows: (Int) -> Unit,
    onTapRow: (Int) -> Unit,
    onLongPressRow: (Int) -> Unit,
    onScrollRows: (Int) -> Unit,
    onTapField: () -> Unit,
    onKeyboardText: (String) -> Unit,
    onKeyboardDone: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SearchQueryField(
            theme = theme,
            query = query,
            keyboardOpen = keyboardOpen,
            onTapField = onTapField,
            onKeyboardText = onKeyboardText,
            onKeyboardDone = onKeyboardDone,
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .height(28.dp),
        )

        if (!sectionTitle.isNullOrBlank()) {
            Text(
                text = if (theme.mono) sectionTitle else sectionTitle.uppercase(),
                fontFamily = theme.font,
                fontSize = if (theme.mono) 17.sp else 11.sp,
                letterSpacing = if (theme.mono) 0.sp else 0.06.em,
                color = theme.subText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            PodList(
                theme = theme,
                rows = rows,
                frame = frame,
                loading = loading,
                emptyText = emptyText,
                letter = null,
                onVisibleRows = onVisibleRows,
                onTap = onTapRow,
                onLongPress = onLongPressRow,
                onScrollRows = onScrollRows,
                modifier = Modifier.fillMaxSize(),
            )

            if (retro && dialLetter != null) {
                val corner = if (theme.mono) 4.dp else 14.dp
                val bgColor = if (theme.mono) theme.text else Color(0xFF282830).copy(alpha = 0.78f)
                val fgColor = if (theme.mono) theme.background else Color.White
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                        .clip(RoundedCornerShape(corner))
                        .background(bgColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = dialLetter,
                        fontFamily = theme.font,
                        fontSize = if (theme.mono) 56.sp else 46.sp,
                        fontWeight = if (theme.mono) FontWeight.Normal else FontWeight.Bold,
                        color = fgColor,
                    )
                }
            }
        }

        if (retro) {
            Text(
                text = "Touch the ring to type · centre = space · MENU = delete",
                fontFamily = theme.font,
                fontSize = if (theme.mono) 16.sp else 10.sp,
                color = theme.subText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SearchQueryField(
    theme: PodLcdTheme,
    query: String,
    keyboardOpen: Boolean,
    onTapField: () -> Unit,
    onKeyboardText: (String) -> Unit,
    onKeyboardDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val caretColor = if (theme.mono) theme.text else Color(0xFF1F6FD0)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(keyboardOpen) {
        if (keyboardOpen) {
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    val fieldModifier = if (theme.mono) {
        modifier
            .border(2.dp, theme.text)
            .padding(horizontal = 8.dp)
    } else {
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFEEF0F3))
            .drawBehind {
                val r = 14.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.12f),
                    topLeft = Offset(0f, 0.5.dp.toPx()),
                    size = Size(size.width, size.height),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawRoundRect(
                    color = Color(0xFFC8CCD2),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            .padding(horizontal = 10.dp)
    }

    val textStyle = TextStyle(
        fontFamily = theme.font,
        fontSize = if (theme.mono) 19.sp else 14.sp,
        color = theme.text,
    )

    Box(
        modifier = fieldModifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onTapField,
        ),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (keyboardOpen) {
            BasicTextField(
                value = query,
                onValueChange = onKeyboardText,
                singleLine = true,
                textStyle = textStyle,
                cursorBrush = SolidColor(caretColor),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onKeyboardDone() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        } else {
            val blink = rememberInfiniteTransition(label = "searchCaret")
            val caretAlpha by blink.animateFloat(
                initialValue = 1f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = keyframes {
                        durationMillis = 1060
                        1f at 0
                        1f at 529
                        0f at 530
                        0f at 1059
                    },
                    repeatMode = RepeatMode.Restart,
                ),
                label = "caretAlpha",
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = query,
                    style = textStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(1.dp))
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(16.dp)
                        .drawBehind {
                            if (caretAlpha > 0.5f) {
                                drawRect(color = caretColor)
                            }
                        },
                )
            }
        }
    }
}
