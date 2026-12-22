package app.lianxu.independent

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 日常聊天顶栏：名字连同小右箭头一起打开角色资料，右侧一个圆角组里「剧场」「工具」各自点击。
 * 输入中名字仍然可点，状态挪到名字下方；长名最多两行，触控目标不小于 48dp。
 */
@Composable
internal fun ChatTopBar(
    name: String,
    typing: Boolean,
    theaterEnabled: Boolean,
    toolsOpen: Boolean,
    onBack: () -> Unit,
    onOpenRole: () -> Unit,
    onTools: () -> Unit,
    speaking: Boolean = false,
    theater: @Composable (Modifier) -> Unit,
) {
    val statusText = when {
        speaking -> "对方正在说话…"
        typing -> "对方正在输入…"
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).background(ChatBarBackground)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SoftIconButton(
            onClick = onBack,
            modifier = Modifier.size(UiSpace.action).testTag("back").semantics { contentDescription = "返回" },
        ) { ControlIcon("back", Ink) }
        val rolePress = remember { MutableInteractionSource() }
        val openRole = rememberUpdatedState(onOpenRole)
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.align(Alignment.CenterStart).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .indication(rolePress, LocalIndication.current)
                    .pointerInput(name) {
                        detectTapGestures(onPress = { offset ->
                            val press = PressInteraction.Press(offset)
                            rolePress.emit(press)
                            val released = tryAwaitRelease()
                            rolePress.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                        }, onTap = { openRole.value() })
                    }
                    .semantics {
                        role = Role.Button
                        contentDescription = "$name，角色资料"
                        onClick(label = "打开角色资料") { onOpenRole(); true }
                    }
                    .testTag("chat-role-detail")
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        name,
                        Modifier.testTag("chat-title"),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (statusText != null) {
                        TypingLabel(
                            Modifier.testTag("chat-status"),
                            MaterialTheme.typography.bodySmall,
                            statusText,
                            maxLines = 2,
                        )
                    }
                }
                ControlIcon("chevron", Muted, 16.dp)
            }
        }
        ChatHeaderActionGroup(theaterEnabled, toolsOpen, onTools) { theater(it) }
    }
}

/** 右侧圆角组：小剧场开着才有「剧场」，两半各自点击，中间一条细分隔。 */
@Composable
private fun ChatHeaderActionGroup(
    theaterEnabled: Boolean,
    toolsOpen: Boolean,
    onTools: () -> Unit,
    theater: @Composable (Modifier) -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val dark = Paper.luminance() < .5f
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    val edge = if (dark) Color.White.copy(alpha = .10f) else Color.White.copy(alpha = .7f)
    Row(
        Modifier.heightIn(min = 48.dp).clip(shape).background(fill).border(.5.dp, edge, shape)
            .testTag("chat-header-actions"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (theaterEnabled) {
            theater(Modifier.testTag("chat-theater-entry"))
            Box(Modifier.width(.5.dp).height(18.dp).background(Line))
        }
        ChatHeaderButton(
            onClick = onTools,
            modifier = Modifier.testTag("chat-tools")
                .semantics { contentDescription = if (toolsOpen) "收起工具" else "展开工具" }
                .then(if (toolsOpen) Modifier.background(SelectedBackground) else Modifier),
        ) {
            SlidersIcon(if (toolsOpen) MaterialTheme.colorScheme.onSecondaryContainer else Ink, 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                "工具",
                style = MaterialTheme.typography.labelLarge,
                color = if (toolsOpen) MaterialTheme.colorScheme.onSecondaryContainer else Ink,
            )
        }
    }
}

/** 单独绘制被按下的一侧，触摸范围不变。点击立即生效，短触也能看到回弹。 */
@Composable
internal fun ChatHeaderButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val depth = pressDepth(source)
    val wash = if (Paper.luminance() < .5f) Color.White.copy(alpha = .16f) else Color(0x41755334)
    Box(
        modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .drawBehind { drawRect(wash.copy(alpha = wash.alpha * depth.value.coerceIn(0f, 1f))) },
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.padding(horizontal = 12.dp).graphicsLayer {
            scaleX = 1f - .071f * depth.value
            scaleY = scaleX
        }, verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** 双滑杆图形，和设置里的工具入口一致。 */
@Composable
internal fun SlidersIcon(color: Color, box: Dp = 18.dp) {
    Canvas(Modifier.size(box)) {
        val pen = 1.7.dp.toPx()
        val upper = size.height * .32f
        val lower = size.height * .68f
        drawLine(color, Offset(0f, upper), Offset(size.width, upper), pen, StrokeCap.Round)
        drawLine(color, Offset(0f, lower), Offset(size.width, lower), pen, StrokeCap.Round)
        drawCircle(color, 2.1.dp.toPx(), Offset(size.width * .35f, upper))
        drawCircle(color, 2.1.dp.toPx(), Offset(size.width * .68f, lower))
    }
}
