package app.lianxu.independent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 复制成功的短暂提示。设为默认、复制和删除已按批准稿收进顶栏「…」的
 * 配置操作面板（见 ModelPageUi.kt 的 ModelMoreSheet），这里只保留提示本身。
 */
@Composable
internal fun DuplicateSuccessToast(id: String, onToastFinished: () -> Unit, modifier: Modifier = Modifier) {
    val opacity = remember(id) { Animatable(1f) }
    LaunchedEffect(id) {
        delay(2000)
        opacity.animateTo(0f, tween(200))
        onToastFinished()
    }
    Text(
        "复制成功",
        modifier
            .graphicsLayer { alpha = opacity.value }.background(Ink, CircleShape)
            .semantics { liveRegion = LiveRegionMode.Polite }.testTag("config-duplicate-toast")
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium, color = Paper
    )
}
