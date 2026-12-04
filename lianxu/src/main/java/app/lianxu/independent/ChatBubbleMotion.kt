package app.lianxu.independent

import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class ChatBubbleEntranceTracker(private val history: Set<Long>) {
    private val draftCounts = mutableMapOf<String, Int>()
    private val played = mutableSetOf<Pair<Long, Int>>()

    fun draft(owner: String, index: Int): Boolean {
        if (index < draftCounts.getOrDefault(owner, 0)) return false
        draftCounts[owner] = index + 1
        return true
    }

    fun saved(message: Message, owner: String?, index: Int): Boolean =
        !message.mine && message.text != "【已撤回】" && message.id !in history &&
            index >= (draftCounts[owner] ?: 0) && played.add(message.id to index)
}

@Composable
internal fun Modifier.bubbleEntrance(owner: Any, index: Int, draft: Boolean = false, claim: () -> Boolean): Modifier {
    val scale = rememberCoroutineScope().coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
    val play = remember(owner, index) { claim() }
    if (!play || scale == 0f) return this
    val distance = with(LocalDensity.current) { 26.dp.toPx() }
    val progress = remember(owner,index) { Animatable(0f) }
    val opacity = remember(owner,index) { Animatable(0f) }
    LaunchedEffect(owner,index) {
        if (!draft) delay(minOf(index,4) * 55L)
        launch { opacity.animateTo(1f, tween(210, easing = LinearOutSlowInEasing)) }
        progress.animateTo(1f, spring(dampingRatio = .56f, stiffness = 245f))
    }
    return graphicsLayer {
        val remaining = 1f - progress.value
        translationX = -distance * remaining
        scaleX = 1f - .15f * remaining
        scaleY = 1f - .10f * remaining
        transformOrigin = TransformOrigin(0f,.5f)
        alpha = opacity.value
    }
}
