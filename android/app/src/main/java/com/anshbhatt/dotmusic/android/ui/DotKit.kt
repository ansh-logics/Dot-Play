package com.anshbhatt.dotmusic.android.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val DotEase = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private val DotEaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** Visual style variants for [DotButton]. */
enum class DotButtonKind { Primary, Secondary, Ghost, Accent }

/** Pill-shaped action button matching the desktop Dot Music button styles. */
@Composable
fun DotButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: DotButtonKind = DotButtonKind.Secondary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val pane = kind == DotButtonKind.Secondary && LocalSkin.current == Skin.GLASS
    val targetBg = when (kind) {
        DotButtonKind.Primary -> Dot.Text
        DotButtonKind.Secondary -> if (pane) Color.Transparent else Dot.Text.copy(alpha = 0.08f)
        DotButtonKind.Ghost -> Color.Transparent
        DotButtonKind.Accent -> Dot.Red
    }
    val targetContent = when (kind) {
        DotButtonKind.Primary -> Dot.Black
        DotButtonKind.Secondary -> Dot.Text
        DotButtonKind.Ghost -> Dot.Text2
        DotButtonKind.Accent -> Dot.OnRed
    }
    val bg by animateColorAsState(targetBg, tween(200, easing = DotEase), label = "dotButtonBg")
    val contentColor by animateColorAsState(
        targetContent,
        tween(200, easing = DotEase),
        label = "dotButtonContent",
    )

    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .pressScale(interactionSource)
            .height(if (small) 34.dp else 44.dp)
            .then(if (pane) Modifier.glassPane(shape, 0.8f) else Modifier.clip(shape))
            .background(bg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (small) 14.dp else 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (small) 16.dp else 18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontFamily = Geist,
            fontSize = if (small) DotType.Md else DotType.Lg,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Visual style variants for [DotIconButton]. */
enum class DotIconKind { Plain, Glass, Solid }

/** Circular icon button with plain, glass, or solid white treatment. */
@Composable
fun DotIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: DotIconKind = DotIconKind.Plain,
    size: Dp = 44.dp,
    tint: Color? = null,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pane = kind == DotIconKind.Glass && LocalSkin.current == Skin.GLASS
    val targetBg = when (kind) {
        DotIconKind.Plain -> Color.Transparent
        DotIconKind.Glass -> if (pane) Color.Transparent else Dot.Text.copy(alpha = 0.10f)
        DotIconKind.Solid -> Dot.Text
    }
    val targetTint = tint ?: when (kind) {
        DotIconKind.Plain, DotIconKind.Glass -> Dot.Text
        DotIconKind.Solid -> Dot.Black
    }
    val bg by animateColorAsState(targetBg, tween(200, easing = DotEase), label = "dotIconBg")
    val iconTint by animateColorAsState(targetTint, tween(200, easing = DotEase), label = "dotIconTint")

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .pressScale(interactionSource)
            .size(size)
            .then(if (pane) Modifier.glassPane(CircleShape, 0.8f) else Modifier.clip(CircleShape))
            .background(bg)
            .then(
                if (kind == DotIconKind.Glass && !pane) {
                    Modifier.border(1.dp, Dot.Text.copy(alpha = 0.16f), CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/** Pill toggle switch matching the desktop settings switch. */
@Composable
fun DotSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val trackBg by animateColorAsState(
        targetValue = if (checked) Dot.Red else Dot.Text.copy(alpha = 0.08f),
        animationSpec = tween(200, easing = DotEase),
        label = "dotSwitchBg",
    )
    val trackBorder by animateColorAsState(
        targetValue = if (checked) Color.Transparent else Dot.Text.copy(alpha = 0.16f),
        animationSpec = tween(200, easing = DotEase),
        label = "dotSwitchBorder",
    )
    val knobX by animateDpAsState(
        targetValue = if (checked) 18.dp else 2.dp,
        animationSpec = tween(200, easing = DotEase),
        label = "dotSwitchKnob",
    )

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .size(width = 40.dp, height = 24.dp)
            .clip(CircleShape)
            .background(trackBg)
            .border(1.dp, trackBorder, CircleShape)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = knobX)
                .size(18.dp)
                .shadow(2.dp, CircleShape)
                .background(if (Dot.isLight) Color.White else Dot.Text, CircleShape),
        )
    }
}

/** Selectable pill chip with animated glass-to-white active state. */
@Composable
fun DotChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val pane = LocalSkin.current == Skin.GLASS
    val bg by animateColorAsState(
        targetValue = if (selected) Dot.Text else Dot.Text.copy(alpha = if (pane) 0f else 0.06f),
        animationSpec = tween(200, easing = DotEase),
        label = "dotChipBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected || pane) Color.Transparent else Dot.Text.copy(alpha = 0.10f),
        animationSpec = tween(200, easing = DotEase),
        label = "dotChipBorder",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Dot.Black else Dot.Text2,
        animationSpec = tween(200, easing = DotEase),
        label = "dotChipContent",
    )

    Row(
        modifier = modifier
            .pressScale(interactionSource)
            .height(34.dp)
            .then(if (pane) Modifier.glassPane(shape, 0.7f) else Modifier.clip(shape))
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Checkbox,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontFamily = Geist,
            fontSize = DotType.Md,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
        )
    }
}

/** Horizontally scrollable segmented filter pill bar. */
@Composable
fun DotSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Signature: a filled pill track with pill choices and no border, like the desktop.
    // Glass: the same shape as a pane of it.
    val skin = LocalSkin.current
    val signature = skin == Skin.SIGNATURE
    val pane = skin == Skin.GLASS
    val containerShape = if (signature || pane) CircleShape else RoundedCornerShape(Dot.RadiusXl)
    val itemShape = if (signature || pane) CircleShape else RoundedCornerShape(Dot.RadiusLg)

    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .then(
                if (pane) {
                    Modifier.glassPane(containerShape, 0.7f)
                } else {
                    Modifier
                        .clip(containerShape)
                        .background(Dot.Text.copy(alpha = if (signature) 0.06f else 0.03f))
                        .border(1.dp, if (signature) Color.Transparent else Dot.BorderSubtle, containerShape)
                },
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val isSelected = index == selected
            val interactionSource = remember { MutableInteractionSource() }
            val bg by animateColorAsState(
                targetValue = if (isSelected) Dot.Text else Color.Transparent,
                animationSpec = tween(200, easing = DotEase),
                label = "dotSegmentedBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) Dot.Black else Dot.Text2,
                animationSpec = tween(200, easing = DotEase),
                label = "dotSegmentedText",
            )

            Box(
                modifier = Modifier
                    .pressScale(interactionSource)
                    .clip(itemShape)
                    .background(bg)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontFamily = Geist,
                    fontSize = DotType.Sm,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Glass-styled text input field with optional pill shape and leading/trailing slots. */
@Composable
fun DotTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    pill: Boolean = false,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (pill) RoundedCornerShape(50) else RoundedCornerShape(Dot.RadiusMd)
    val bg by animateColorAsState(
        targetValue = if (focused) Dot.Text.copy(alpha = 0.09f) else Dot.Text.copy(alpha = 0.06f),
        animationSpec = tween(200, easing = DotEase),
        label = "dotFieldBg",
    )
    val border by animateColorAsState(
        targetValue = if (focused) Dot.Text.copy(alpha = 0.36f) else Dot.Text.copy(alpha = 0.12f),
        animationSpec = tween(200, easing = DotEase),
        label = "dotFieldBorder",
    )
    val textStyle = TextStyle(
        fontFamily = Geist,
        fontSize = DotType.Lg,
        color = Dot.Text,
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines,
        textStyle = textStyle,
        cursorBrush = SolidColor(Dot.Text),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (singleLine) 46.dp else 88.dp)
                    .clip(shape)
                    .background(bg)
                    .border(1.dp, border, shape)
                    .padding(horizontal = 14.dp, vertical = if (singleLine) 0.dp else 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = Dot.Text2,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = textStyle.copy(color = Dot.Text3),
                            maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    trailing()
                }
            }
        },
    )
}

/** Glass modal dialog card with entrance animation and optional action row. */
@Composable
fun DotDialog(
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val signature = LocalSkin.current == Skin.SIGNATURE
    val shape = if (signature) SquircleShape(28.dp) else RoundedCornerShape(Dot.RadiusXl)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(250, easing = DotEaseOut))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = progress.value
                        val scale = 0.95f + 0.05f * progress.value
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - progress.value) * 10.dp.toPx()
                    }
                    .shadow(24.dp, shape)
                    .clip(shape)
                    .then(
                        if (signature) {
                            // Signature: a flat card in the theme's own surface colour.
                            Modifier.background(Dot.Surface)
                        } else {
                            Modifier
                                .background(Color(0xFF16161A))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Dot.Text.copy(alpha = 0.10f),
                                            Dot.Text.copy(alpha = 0.04f),
                                            Dot.Text.copy(alpha = 0.03f),
                                        ),
                                        start = Offset(0f, 0f),
                                        end = Offset.Infinite,
                                    )
                                )
                                .border(1.dp, Dot.GlassPanelRim, shape)
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = DotText.BodyStrong.copy(fontSize = DotType.Lg),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Dot.Text.copy(alpha = 0.07f)),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
                if (actions != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

/** Minimal pill drag handle for [DotGlassSheet]. */
@Composable
fun DotDragHandle() {
    Box(
        modifier = Modifier.padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 4.dp)
                .background(Dot.BorderActive, CircleShape),
        )
    }
}

/** Action row for use inside [DotGlassSheet]. */
@Composable
fun DotSheetRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val tint = if (destructive) Dot.Red else Dot.Text2
    val labelColor = if (destructive) Dot.Red else Dot.Text

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(if (pressed) Dot.Text.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = Geist,
                fontSize = DotType.Lg,
                fontWeight = FontWeight.Normal,
                color = labelColor,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = DotText.Caption,
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

/** Radio-style selectable option row for sheets and pickers. */
@Composable
fun DotOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(if (pressed) Dot.Text.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = Geist,
                fontSize = DotType.Lg,
                fontWeight = FontWeight.Normal,
                color = Dot.Text,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = DotText.Caption,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier.background(Dot.Red, CircleShape)
                    } else {
                        Modifier.border(1.5.dp, Dot.BorderActive, CircleShape)
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Dot.OnRed,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** A 3x3 dot-matrix loader: a lit head runs clockwise round the outer ring, leaving a fading trail. */
object DotLoaderMath {
    /** Grid cells numbered row by row (0 1 2 / 3 4 5 / 6 7 8), in clockwise ring order from top-left. */
    val RING: List<Int> = listOf(0, 1, 2, 5, 8, 7, 6, 3)
    const val FLOOR = 0.18f
    const val CENTRE = 0.25f
    private const val STEP = 0.22f

    /** Alpha of grid [cell] when the head is at ring position floor([phase] mod 8). */
    fun alpha(cell: Int, phase: Float): Float {
        if (cell == 4) return CENTRE
        val pos = RING.indexOf(cell)
        if (pos < 0) return FLOOR
        val head = (((phase % 8f) + 8f) % 8f).toInt()
        val steps = ((head - pos) % 8 + 8) % 8
        return maxOf(FLOOR, 1f - steps * STEP)
    }
}

/** Animated 3x3 dot-matrix progress indicator. */
@Composable
fun DotLoader(
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    color: Color = Dot.Text,
) {
    val phase by rememberInfiniteTransition(label = "dotLoader").animateFloat(
        initialValue = 0f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(tween(880, easing = LinearEasing)),
        label = "phase",
    ).standsStill()

    Canvas(modifier = modifier.size(size)) {
        val pitch = size.toPx() / 3f
        val radius = pitch * 0.3f
        for (cell in 0..8) {
            val r = cell / 3
            val c = cell % 3
            val center = Offset((c + 0.5f) * pitch, (r + 0.5f) * pitch)
            drawCircle(
                color = color.copy(alpha = color.alpha * DotLoaderMath.alpha(cell, phase)),
                radius = radius,
                center = center,
            )
        }
    }
}

/** The Nothing red dot that marks the song that is playing (desktop: before the card title). */
@Composable
fun PlayingDot(modifier: Modifier = Modifier, size: Dp = 6.dp) {
    Canvas(modifier = modifier.size(size * 2)) {
        val radius = size.toPx()
        drawCircle(
            brush = Brush.radialGradient(listOf(Dot.RedGlow, Color.Transparent)),
            radius = radius,
        )
        drawCircle(
            color = Dot.Red,
            radius = radius / 2f,
        )
    }
}

/** Section heading row with an optional trailing action label. */
@Composable
fun DotSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dot.SpaceEdge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = DotText.Heading,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (action != null && onAction != null) {
            val interactionSource = remember { MutableInteractionSource() }
            Text(
                text = action,
                style = DotText.Label.copy(color = Dot.Text2),
                modifier = Modifier
                    .pressScale(interactionSource)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onAction,
                    ),
            )
        }
    }
}

/** Subtle 1.dp horizontal divider line. */
@Composable
fun DotHairline(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Dot.BorderSubtle),
    )
}

/** Closes the sheet this is in, sliding it away first. */
val LocalCloseSheet = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * A bottom sheet drawn inside the current screen (not a separate window), so it can be real frosted
 * glass over what is behind it: it blurs [LocalHazeState]. Slides up on open; tap outside, pull it
 * down anywhere or go back to close.
 */
@Composable
fun DotGlassSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    maxHeightFraction: Float = 0.75f,
    content: @Composable ColumnScope.() -> Unit,
) {
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, spring(dampingRatio = 1f, stiffness = 380f))
    }
    var drag by remember { mutableFloatStateOf(0f) }
    // How far a back swipe has come, 0..1: the sheet gives way under it.
    var back by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                enter.animateTo(0f, tween(Motion.MEDIUM, easing = Motion.ExitEase))
                onDismiss()
            }
        }
    }
    PredictiveBackHandler(enabled = !closing) { swipe ->
        try {
            swipe.collect { back = it.progress }
            close()
        } catch (e: CancellationException) {
            scope.launch { animate(back, 0f) { v, _ -> back = v } }
            throw e
        }
    }
    val dismissThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }
    fun pull(by: Float): Float {
        settling?.cancel()
        val next = (drag + by).coerceAtLeast(0f)
        return (next - drag).also { drag = next }
    }
    fun release(velocity: Float) {
        if (drag > dismissThresholdPx || (drag > 0f && velocity > 1200f)) {
            close()
        } else {
            settling = scope.launch {
                animate(drag, 0f, animationSpec = spring(dampingRatio = 1f, stiffness = 500f)) { v, _ -> drag = v }
            }
        }
    }
    // A list in the sheet scrolls first; past its top the sheet itself comes along.
    val withList = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f && drag > 0f) Offset(0f, pull(available.y)) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0f && source == NestedScrollSource.UserInput) Offset(0f, pull(available.y)) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag <= 0f) return Velocity.Zero
                release(available.y)
                return available
            }
        }
    }
    val shape = RoundedCornerShape(topStart = Dot.RadiusPanel, topEnd = Dot.RadiusPanel)

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = enter.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = "Close",
                    onClick = close,
                ),
        )
        Column(
            modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction)
                .graphicsLayer {
                    translationY = (1f - enter.value) * size.height + drag + back * 40.dp.toPx()
                    val s = 1f - 0.05f * back
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .nestedScroll(withList)
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { pull(it) },
                    onDragStopped = { release(it) },
                )
                .frosted(LocalHazeState.current, shape)
                // Keeps touches from what lies behind. Not "clickable": that would make the whole
                // sheet one single button for people who have the screen read to them.
                .pointerInput(Unit) { }
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { DotDragHandle() }
            if (title != null) {
                Text(
                    text = title,
                    style = DotText.CardTitle,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 8.dp),
                )
            }
            CompositionLocalProvider(LocalCloseSheet provides close) { content() }
        }
    }
}
