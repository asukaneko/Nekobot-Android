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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelEditorActions(
    id: String, isDefault: Boolean, enabled: Boolean,
    makeDefault: () -> Unit, duplicate: () -> Unit, delete: () -> Unit
) {
    val label = MaterialTheme.typography.bodySmall
    FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TextButton(makeDefault, enabled = enabled && !isDefault,
            modifier = Modifier.heightIn(min = 48.dp).testTag("config-default-$id")) {
            Text(if (isDefault) "已为默认" else "设为默认", style = label, softWrap = false)
        }
        TextButton(duplicate, enabled = enabled,
            colors = ButtonDefaults.textButtonColors(containerColor = SelectedBackground, contentColor = Ink),
            modifier = Modifier.heightIn(min = 48.dp).testTag("config-duplicate-$id")) {
            Text("复制一份", style = label, softWrap = false)
        }
        TextButton(delete, enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp).testTag("config-delete-$id")) {
            Text("删除配置", style = label, color = MaterialTheme.colorScheme.error, softWrap = false)
        }
    }
}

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
