package com.spotdl.android.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.spotdl.android.ui.MainTab
import com.spotdl.android.ui.PlaybackUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

// ---------------------------------------------------------------------------
// Gesture & Spring Physics Engine (adapted from Kyant0/AndroidLiquidGlass)
// ---------------------------------------------------------------------------

private suspend fun PointerInputScope.inspectDragGestures(
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit,
) {
    awaitEachGesture {
        val initialDown = awaitFirstDown(false, PointerEventPass.Initial)
        val down = awaitFirstDown(false)
        onDragStart(down)
        onDrag(initialDown, Offset.Zero)
        val upEvent = trackDrag(
            pointerId = initialDown.id,
            onDrag = { onDrag(it, it.positionChange()) },
        )
        if (upEvent == null) {
            onDragCancel()
        } else {
            onDragEnd(upEvent)
        }
    }
}

private suspend inline fun AwaitPointerEventScope.trackDrag(
    pointerId: PointerId,
    onDrag: (PointerInputChange) -> Unit,
): PointerInputChange? {
    val isPointerUp = currentEvent.changes.fastFirstOrNull { it.id == pointerId }?.pressed != true
    if (isPointerUp) return null
    var pointer = pointerId
    while (true) {
        val change = awaitDragOrUp(pointer) ?: return null
        if (change.isConsumed) return null
        if (change.changedToUpIgnoreConsumed()) return change
        onDrag(change)
        pointer = change.id
    }
}

private suspend inline fun AwaitPointerEventScope.awaitDragOrUp(
    pointerId: PointerId,
): PointerInputChange? {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val dragEvent = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (dragEvent.changedToUpIgnoreConsumed()) {
            val otherDown = event.changes.fastFirstOrNull { it.pressed }
            if (otherDown == null) {
                return dragEvent
            } else {
                pointer = otherDown.id
            }
        } else if (dragEvent.previousPosition != dragEvent.position) {
            return dragEvent
        }
    }
}

private class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
) {
    private val valueAnimationSpec = spring(1f, 950f, visibilityThreshold)
    private val velocityAnimationSpec = spring(0.5f, 300f, visibilityThreshold * 10f)
    private val pressProgressAnimationSpec = spring(1f, 900f, 0.001f)
    private val scaleXAnimationSpec = spring(0.55f, 260f, 0.001f)
    private val scaleYAnimationSpec = spring(0.68f, 260f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)

    private val mutatorMutex = MutatorMutex()
    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    fun press() {
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        animationScope.launch {
            awaitFrame()
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                snapshotFlow { valueAnimation.value }
                    .filter { abs(it - valueAnimation.targetValue) < threshold }
                    .first()
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
            if (velocity != 0f) {
                launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
            }
        }
    }

    fun updateValue(newValue: Float) {
        val clamped = newValue.coerceIn(valueRange)
        animationScope.launch {
            valueAnimation.animateTo(clamped, valueAnimationSpec) { updateVelocity() }
        }
    }

    fun animateToValue(newValue: Float) {
        animationScope.launch {
            mutatorMutex.mutate {
                press()
                val clamped = newValue.coerceIn(valueRange)
                launch { valueAnimation.animateTo(clamped, valueAnimationSpec) }
                if (velocity != 0f) {
                    launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
                }
                release()
            }
        }
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(System.currentTimeMillis(), Offset(value, 0f))
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
        val targetVelocity = velocityTracker.calculateVelocity().x / span
        animationScope.launch { velocityAnimation.animateTo(targetVelocity, velocityAnimationSpec) }
    }
}

private class InteractiveHighlight(
    private val animationScope: CoroutineScope,
    private val positionProvider: (size: Size, offset: Offset) -> Offset = { _, offset -> offset },
) {
    private val pressProgressSpec = spring(0.5f, 300f, 0.001f)
    private val positionSpec = spring(0.5f, 300f, Offset.VisibilityThreshold)

    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation = Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)
    private var startPosition = Offset.Zero

    private val shader: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(
                """
                uniform float2 size;
                layout(color) uniform half4 color;
                uniform float radius;
                uniform float2 position;

                half4 main(float2 coord) {
                    float dist = distance(coord, position);
                    float intensity = smoothstep(radius, radius * 0.45, dist);
                    return color * intensity;
                }
                """.trimIndent(),
            )
        } else {
            null
        }

    fun onPress(pos: Offset) {
        startPosition = pos
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressSpec) }
            launch { positionAnimation.snapTo(pos) }
        }
    }

    fun onMove(pos: Offset) {
        animationScope.launch { positionAnimation.snapTo(pos) }
    }

    fun onRelease() {
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(0f, pressProgressSpec) }
            launch { positionAnimation.animateTo(startPosition, positionSpec) }
        }
    }

    val drawModifier: Modifier = Modifier.drawWithContent {
        val progress = pressProgressAnimation.value
        if (progress > 0.001f) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader != null) {
                drawRect(
                    Color.White.copy(alpha = 0.07f * progress),
                    blendMode = BlendMode.Plus,
                )
                val pos = positionProvider(size, positionAnimation.value)
                shader.setFloatUniform("size", size.width, size.height)
                shader.setColorUniform("color", Color.White.copy(alpha = 0.16f * progress).toArgb())
                shader.setFloatUniform("radius", size.minDimension * 1.6f)
                shader.setFloatUniform(
                    "position",
                    pos.x.fastCoerceIn(0f, size.width),
                    pos.y.fastCoerceIn(0f, size.height),
                )
                drawRect(
                    brush = ShaderBrush(shader),
                    blendMode = BlendMode.Plus,
                )
            } else {
                drawRect(
                    Color.White.copy(alpha = 0.18f * progress),
                    blendMode = BlendMode.Plus,
                )
            }
        }
        drawContent()
    }
}

private val LocalLiquidTabScale = staticCompositionLocalOf { { 1f } }

// ---------------------------------------------------------------------------
// Floating Liquid Glass Bottom Navigation Bar (Kyant0 Backdrop + spoti.pw)
// ---------------------------------------------------------------------------

@Composable
fun LiquidGlassNavBar(
    tabs: List<Pair<MainTab, ImageVector>>,
    selectedIndex: Int,
    backdrop: Backdrop,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabsCount = tabs.size
    val accentColor = MaterialTheme.colorScheme.primary
    val containerColor = Color(0xFF101311).copy(alpha = 0.44f)
    val tabsBackdrop = rememberLayerBackdrop()
    val haptic = LocalHapticFeedback.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        val horizontalInsetPx = with(density) { 4.dp.toPx() }
        val tabWidthPx = (constraints.maxWidth.toFloat() - horizontalInsetPx * 2f) / tabsCount

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth.coerceAtLeast(1)).fastCoerceIn(-1f, 1f)
                with(density) {
                    4.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val scope = rememberCoroutineScope()

        var hoveredIndex by remember { mutableIntStateOf(selectedIndex) }
        val dragAnim = remember(scope, tabsCount) {
            DampedDragAnimation(
                animationScope = scope,
                initialValue = selectedIndex.toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 76f / 56f,
            )
        }

        // Sync droplet smoothly when tab changes externally (e.g. BackHandler or Offline shortcut)
        LaunchedEffect(selectedIndex) {
            hoveredIndex = selectedIndex
            if (abs(dragAnim.targetValue - selectedIndex.toFloat()) > 0.01f) {
                dragAnim.animateToValue(selectedIndex.toFloat())
            }
        }

        val highlight = remember(scope) {
            InteractiveHighlight(
                animationScope = scope,
                positionProvider = { size, _ ->
                    Offset(
                        x = if (isLtr) (dragAnim.value + 0.5f) * tabWidthPx + panelOffset
                        else size.width - (dragAnim.value + 0.5f) * tabWidthPx + panelOffset,
                        y = size.height / 2f,
                    )
                },
            )
        }

        val capsuleShape = remember { Capsule() }
        val combinedBackdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop)

        // Unified press / hold / drag gesture across the entire floating glass bar:
        // - Tap any tab -> liquid bubble swells, glides elastically to tab, and selects it
        // - Press & hold -> bubble inflates into a refractive magnifying droplet with chromatic edges
        // - Hold & slide across tabs -> droplet tracks finger with velocity squash/stretch & haptics
        val unifiedGestureModifier = Modifier.pointerInput(tabsCount, tabWidthPx, isLtr) {
            inspectDragGestures(
                onDragStart = { down ->
                    highlight.onPress(down.position)
                    dragAnim.press()
                    val rawIdx = ((down.position.x - horizontalInsetPx) / tabWidthPx)
                        .toInt()
                        .fastCoerceIn(0, tabsCount - 1)
                    val idx = if (isLtr) rawIdx else (tabsCount - 1 - rawIdx)
                    if (idx != hoveredIndex) {
                        hoveredIndex = idx
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    dragAnim.updateValue(idx.toFloat())
                },
                onDrag = { change, dragAmount ->
                    highlight.onMove(change.position)
                    if (dragAmount != Offset.Zero) {
                        val rawFloat = ((change.position.x - horizontalInsetPx) / tabWidthPx) - 0.5f
                        val mapped = if (isLtr) rawFloat else (tabsCount - 1f - rawFloat)
                        val clamped = mapped.fastCoerceIn(0f, (tabsCount - 1).toFloat())
                        dragAnim.updateValue(clamped)

                        val rounded = clamped.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                        if (rounded != hoveredIndex) {
                            hoveredIndex = rounded
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        scope.launch {
                            offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                        }
                    }
                },
                onDragEnd = {
                    val target = dragAnim.targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    hoveredIndex = target
                    dragAnim.updateValue(target.toFloat())
                    dragAnim.release()
                    highlight.onRelease()
                    scope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 320f, 0.5f))
                    }
                    onSelectTab(tabs[target].first)
                },
                onDragCancel = {
                    val target = dragAnim.targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    hoveredIndex = target
                    dragAnim.updateValue(target.toFloat())
                    dragAnim.release()
                    highlight.onRelease()
                    scope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 320f, 0.5f))
                    }
                },
            )
        }

        // Layer 1: Main Floating Liquid Glass Capsule Bar (unselected crisp white/translucent icons)
        Row(
            modifier = Modifier
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { capsuleShape },
                    effects = {
                        vibrancy()
                        blur(10.dp.toPx())
                        lens(22.dp.toPx(), 24.dp.toPx())
                    },
                    highlight = { Highlight.Default.copy(alpha = 0.65f) },
                    shadow = { Shadow(radius = 20.dp, alpha = 0.35f) },
                    layerBlock = {
                        val p = dragAnim.pressProgress
                        val scale = lerp(1f, 1f + 12.dp.toPx() / size.width.coerceAtLeast(1f), p)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawSurface = { drawRect(containerColor) },
                )
                .then(highlight.drawModifier)
                .then(unifiedGestureModifier)
                .height(64.dp)
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { (tab, icon) ->
                LiquidTabSlot(
                    label = tab.label,
                    icon = icon,
                    contentColor = Color.White.copy(alpha = 0.78f),
                )
            }
        }

        // Layer 2: Hidden accented + magnified tab layer captured into `tabsBackdrop`
        // so the floating liquid droplet refracts & magnifies the accented icons inside itself!
        CompositionLocalProvider(
            LocalLiquidTabScale provides {
                lerp(1f, 1.18f, dragAnim.pressProgress)
            },
        ) {
            Row(
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer { translationX = panelOffset }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { capsuleShape },
                        effects = {
                            val p = dragAnim.pressProgress
                            vibrancy()
                            blur(10.dp.toPx())
                            lens(22.dp.toPx() * p, 24.dp.toPx() * p)
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = dragAnim.pressProgress)
                        },
                        onDrawSurface = { drawRect(containerColor) },
                    )
                    .then(highlight.drawModifier)
                    .height(56.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (tab, icon) ->
                    LiquidTabSlot(
                        label = tab.label,
                        icon = icon,
                        contentColor = accentColor,
                    )
                }
            }
        }

        // Layer 3: The Floating Liquid Glass Droplet Bubble (chromatic aberration + elastic squash/stretch)
        Box(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .graphicsLayer {
                    translationX = if (isLtr) {
                        dragAnim.value * tabWidthPx + panelOffset
                    } else {
                        size.width - (dragAnim.value + 1f) * tabWidthPx + panelOffset
                    }
                }
                .drawBackdrop(
                    backdrop = combinedBackdrop,
                    shape = { capsuleShape },
                    effects = {
                        val p = dragAnim.pressProgress
                        lens(
                            refractionHeight = 11.dp.toPx() * p,
                            refractionAmount = 16.dp.toPx() * p,
                            chromaticAberration = true,
                        )
                    },
                    highlight = {
                        val p = dragAnim.pressProgress
                        Highlight.Default.copy(alpha = lerp(0.35f, 1f, p))
                    },
                    shadow = {
                        val p = dragAnim.pressProgress
                        Shadow(radius = 16.dp, alpha = p * 0.65f)
                    },
                    innerShadow = {
                        val p = dragAnim.pressProgress
                        InnerShadow(radius = 8.dp * p, alpha = p * 0.85f)
                    },
                    layerBlock = {
                        scaleX = dragAnim.scaleX
                        scaleY = dragAnim.scaleY
                        val v = dragAnim.velocity / 10f
                        scaleX /= 1f - (v * 0.75f).fastCoerceIn(-0.22f, 0.22f)
                        scaleY *= 1f - (v * 0.25f).fastCoerceIn(-0.22f, 0.22f)
                    },
                    onDrawSurface = {
                        val p = dragAnim.pressProgress
                        // Resting state: sleek tinted glass pill; Pressed/held: ultra-clear magnifying droplet!
                        drawRect(
                            color = Color.White.copy(alpha = 0.12f),
                            alpha = 1f - p,
                        )
                        drawRect(
                            color = accentColor.copy(alpha = 0.14f * (1f - p)),
                        )
                        drawRect(
                            color = Color.White.copy(alpha = 0.04f * p),
                        )
                    },
                )
                .height(56.dp)
                .fillMaxWidth(1f / tabsCount),
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.LiquidTabSlot(
    label: String,
    icon: ImageVector,
    contentColor: Color,
) {
    val scaleProvider = LocalLiquidTabScale.current
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val s = scaleProvider()
                scaleX = s
                scaleY = s
            },
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// spoti.pw-Inspired Floating Liquid Glass Mini-Player Pill
// ---------------------------------------------------------------------------

@Composable
fun LiquidMiniPlayerBar(
    playback: PlaybackUiState,
    isLiked: Boolean,
    backdrop: Backdrop,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = playback.currentSong ?: return
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val capsuleShape = remember { Capsule() }
    val surfaceTint = Color(0xFF0E1210).copy(alpha = 0.52f)
    val pressScale = remember { Animatable(1f) }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(60.dp)
            .graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            }
            .drawBackdrop(
                backdrop = backdrop,
                shape = { capsuleShape },
                effects = {
                    vibrancy()
                    blur(10.dp.toPx())
                    lens(16.dp.toPx(), 20.dp.toPx())
                },
                highlight = { Highlight.Default.copy(alpha = 0.65f) },
                shadow = { Shadow(radius = 18.dp, alpha = 0.35f) },
                onDrawSurface = { drawRect(surfaceTint) },
            )
            .clip(capsuleShape)
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onOpenNowPlaying,
            )
            .pointerInput(song.key) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragAccum = 0f
                        scope.launch { pressScale.animateTo(0.985f, spring(0.7f, 500f)) }
                    },
                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                    onDragEnd = {
                        scope.launch { pressScale.animateTo(1f, spring(0.6f, 400f)) }
                        if (dragAccum < -75f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSkipNext()
                        } else if (dragAccum > 75f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSkipPrevious()
                        }
                        dragAccum = 0f
                    },
                    onDragCancel = {
                        dragAccum = 0f
                        scope.launch { pressScale.animateTo(1f, spring(0.6f, 400f)) }
                    },
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                artworkUrl = song.artworkUrl,
                title = song.title,
                size = 44.dp,
                shape = CircleShape,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        playback.isResolving -> "Loading stream..."
                        playback.isLocalOffline -> "${song.artist} · Offline"
                        else -> song.artist
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(onClick = onToggleLike, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp),
                )
            }

            IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(40.dp)) {
                if (playback.isResolving || playback.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.2.dp,
                        color = Color.White,
                    )
                } else {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            IconButton(onClick = onSkipNext, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        // Subtle glowing accent progress line nestled inside the capsule bottom
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(2.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.White.copy(alpha = 0.14f),
        )
    }
}
