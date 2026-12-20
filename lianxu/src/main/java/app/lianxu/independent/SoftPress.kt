package app.lianxu.independent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** 轻触很可能在同一帧内按下和释放。保留视觉反馈，不推迟业务回调。 */
internal suspend fun InteractionSource.animatePress(depth: Animatable<Float, AnimationVector1D>) {
    interactions.collectLatest { event ->
        if (event is PressInteraction && (!android.animation.ValueAnimator.areAnimatorsEnabled() ||
                currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f)) {
            depth.snapTo(if (event is PressInteraction.Press) 1f else 0f)
            return@collectLatest
        }
        when (event) {
            is PressInteraction.Press -> depth.animateTo(1f, tween(90))
            is PressInteraction.Release -> {
                if (depth.value < 1f) depth.animateTo(1f, tween((90 * (1f - depth.value)).toInt()))
                depth.animateTo(0f, keyframes {
                    durationMillis = 232
                    1f at 0 using FastOutSlowInEasing
                    -.225f at 132 using FastOutSlowInEasing
                })
            }
            is PressInteraction.Cancel -> depth.animateTo(0f, tween(100))
            else -> Unit
        }
    }
}

@Composable
internal fun pressDepth(source: MutableInteractionSource): State<Float> {
    val depth = remember(source) { Animatable(0f) }
    LaunchedEffect(source) { source.animatePress(depth) }
    return depth.asState()
}

@Composable
internal fun Modifier.pressedFace(source: MutableInteractionSource, amount: Float): Modifier {
    val depth = pressDepth(source)
    return graphicsLayer { scaleX = 1f - amount * depth.value; scaleY = scaleX }
}

/** 普通列表和无底色的点击区。按下时只影响当前绘制范围，不缩小触控区。 */
internal data class SoftIndication(val tint: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource) = SoftPressNode(interactionSource, tint)
}

internal class SoftPressNode(private val source: InteractionSource, private val tint: Color) :
    Modifier.Node(), DrawModifierNode {
    private val depth = Animatable(0f)
    private var focused by mutableStateOf(false)
    override fun onAttach() {
        coroutineScope.launch { source.animatePress(depth) }
        coroutineScope.launch {
            source.interactions.collect {
                if (it is FocusInteraction.Focus) focused = true
                if (it is FocusInteraction.Unfocus) focused = false
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val value = depth.value
        val longRow = size.width > 155.dp.toPx()
        val strength = if (focused) 1f else value.coerceIn(0f, 1f)
        if (strength > 0f && (longRow || focused)) {
            drawRoundRect(tint.copy(alpha = tint.alpha * strength), cornerRadius = CornerRadius(12.dp.toPx()))
        }
        if (longRow || value == 0f) drawContent()
        else scale(1f - .046f * value) { this@draw.drawContent() }
    }
}
