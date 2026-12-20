package com.nekobot.app.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import com.nekobot.app.ui.components.withoutBorder as border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.ui.theme.*

private val FONT_AWESOME_ICON_PATTERN = Regex("fas[a-z]+-[a-z-]+")

/**
 * 玻璃拟态卡片：半透明 + 渐变描边 + 柔和光晕。
 *
 * @param cornerRadius 统一圆角半径（未显式传入 [shape] 时生效）
 * @param shape 自定义形状，用于多张卡片拼接成组时只保留整组首尾圆角
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Int = 20,
    shape: Shape? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    borderWidth: Int = 0,
    borderColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val resolvedShape = shape ?: RoundedCornerShape(cornerRadius.dp)
    Box(
        modifier = modifier
            .clip(resolvedShape)
            .background(
                color = containerColor,
                shape = resolvedShape
            )
            .border(
                width = borderWidth.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        borderColor,
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                    )
                ),
                shape = resolvedShape
            )
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * 选项菜单（三点菜单 / + 号菜单）。
 *
 * 统一使用实心面板 + 1dp 细线 + 14dp 圆角，不再采样下层页面做模糊：
 * 弹出层应当"盖在内容上"，而不是和内容混在一起。
 * 阴影只留极轻的一层（2dp）用于和下方内容分层，避免弹出时出现明显的黑色投影。
 */
@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    NekoMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        content = content,
    )
}

/** 表单里的下拉选择器：与三点菜单同一套扁平样式。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExposedDropdownMenuBoxScope.GlassExposedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        content = content
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) Row(content = trailing)
    }
}

@Composable
fun LoadingOverlay(visible: Boolean, message: String = stringResource(R.string.common_loading)) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(
                modifier = Modifier.padding(32.dp),
                cornerRadius = 24,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(message, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** 自定义弹窗：用于错误提示、确认操作等。
 *  内容过长时自动限制弹窗高度（屏幕 85%）；需要滚动的内容由调用方显式开启。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NekoDialog(
    onDismiss: () -> Unit,
    title: String,
    message: String? = null,
    confirmText: String = stringResource(R.string.common_confirm),
    confirmEnabled: Boolean = true,
    onConfirm: (() -> Unit)? = null,
    /** 确认动作是否不可逆（删除、清空等）：为 true 时确认按钮改用错误色，和「保存」区分开。 */
    destructive: Boolean = false,
    cancelText: String? = stringResource(R.string.common_cancel),
    onCancel: (() -> Unit)? = null,
    /** 可选的低优先级动作，显示在「取消」右侧、「确认」左侧（如「仅保存」）。 */
    extraActionText: String? = null,
    extraActionEnabled: Boolean = true,
    onExtraAction: (() -> Unit)? = null,
    /**
     * 动作按钮是否用紧凑排版。
     *
     * 传 true 时缩小按钮左右内边距，让「关闭 / 接着聊 / 重新生成」这类三按钮组合
     * 能排在同一行（默认排版下它们会因按钮过宽而换行）。
     */
    compactActions: Boolean = false,
    confirmIcon: ImageVector? = null,
    confirmIconContentDescription: String? = null,
    contentScrollable: Boolean = false,
    borderWidth: Int = 0,
    /** 标题最大行数，超出省略；null 表示不限制。 */
    maxTitleLines: Int? = null,
    /**
     * 点击弹窗外部（遮罩）是否关闭。
     *
     * 等待用户处理的弹窗（如 AI 提问）应传 false：从通知进入应用时手指可能带出
     * 一次落在遮罩上的点击，误关会把待处理事项直接当作“跳过”。
     */
    dismissOnClickOutside: Boolean = true,
    content: @Composable (ColumnScope.() -> Unit)? = null
) {
    val shape = RoundedCornerShape(20.dp)
    val containerColor = MaterialTheme.colorScheme.surface
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = dismissOnClickOutside
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            // 限制弹窗最大高度为屏幕 85%，避免内容过长把按钮挤出屏幕
            val maxDialogHeight = maxHeight * 0.85f
            val contentScrollState = rememberScrollState()
            // 弹窗用实心面板 + 细线：不需要背景采样，也不需要额外阴影堆叠
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .heightIn(max = maxDialogHeight)
                    .padding(8.dp),
                shape = shape,
                cornerRadius = 20,
                containerColor = containerColor,
                borderWidth = 1
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = maxTitleLines ?: Int.MAX_VALUE,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!message.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    // 正文长度不可控（完整问候、报错详情等）：做成可滚动区域，超长时只滚正文，
                    // 底部按钮始终留在可视区内（否则按钮会被正文挤出屏幕，看起来像消失了）。
                    // 有内容区时正文最多占屏幕 40%，把剩余空间留给内容区。
                    val messageScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (content == null) {
                                    Modifier.weight(1f, fill = false)
                                } else {
                                    Modifier.heightIn(max = maxDialogHeight * 0.4f)
                                }
                            )
                            .verticalScroll(messageScrollState)
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (content != null) {
                    Spacer(Modifier.height(8.dp))
                    // weight(1f, fill = false)：内容小时保持自然高度，内容超出时占用剩余空间并滚动
                    Column(
                        modifier = (if (contentScrollable) {
                            Modifier.verticalScroll(contentScrollState)
                        } else {
                            Modifier
                        })
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                    ) {
                        content()
                    }
                }
                Spacer(Modifier.height(20.dp))
                // 动作按钮：默认按「取消 → 次要动作 → 确认」顺序排布。
                // 两个分支共用同一份按钮定义，只在容器与是否压缩宽度上有区别。
                val actions = buildList {
                    if (cancelText != null && onCancel != null) {
                        add(
                            NekoDialogAction(
                                label = cancelText,
                                onClick = onCancel,
                                style = NekoDialogActionStyle.TEXT
                            )
                        )
                    }
                    if (extraActionText != null && onExtraAction != null) {
                        add(
                            NekoDialogAction(
                                label = extraActionText,
                                onClick = onExtraAction,
                                enabled = extraActionEnabled,
                                style = NekoDialogActionStyle.NEUTRAL
                            )
                        )
                    }
                    add(
                        NekoDialogAction(
                            label = confirmText,
                            onClick = { onConfirm?.invoke() ?: onDismiss() },
                            enabled = confirmEnabled,
                            style = if (destructive) NekoDialogActionStyle.DANGER else NekoDialogActionStyle.PRIMARY,
                            icon = confirmIcon,
                            iconContentDescription = confirmIconContentDescription
                        )
                    )
                }
                // FlowRow：紧凑排版下三个动作能并排；万一仍然放不下（超大字体）再换行，
                // 而不是把「确认」按钮挤扁或截断文案。
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    actions.forEach { action ->
                        NekoDialogActionButton(
                            action = action,
                            modifier = Modifier,
                            compact = compactActions
                        )
                    }
                }
            }
        }
    }
}

/** 弹窗动作的强调层级：纯文字（取消）/ 次要 / 主要 / 危险（删除、清空等不可逆操作）。 */
private enum class NekoDialogActionStyle { TEXT, NEUTRAL, PRIMARY, DANGER }

/** 弹窗动作按钮的一份声明，供单排与换行两种容器复用。 */
private data class NekoDialogAction(
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val style: NekoDialogActionStyle = NekoDialogActionStyle.PRIMARY,
    val icon: ImageVector? = null,
    val iconContentDescription: String? = null
)

@Composable
private fun NekoDialogActionButton(
    action: NekoDialogAction,
    modifier: Modifier,
    /** 紧凑模式：缩小内边距、单行省略，用于「必须同一排」的布局。 */
    compact: Boolean
) {
    val padding = if (compact) PaddingValues(horizontal = 6.dp) else ButtonDefaults.ContentPadding
    val maxLines = if (compact) 1 else Int.MAX_VALUE
    when (action.style) {
        NekoDialogActionStyle.TEXT -> TextButton(
            onClick = action.onClick,
            modifier = modifier,
            contentPadding = padding
        ) {
            Text(
                text = action.label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        NekoDialogActionStyle.NEUTRAL -> Button(
            onClick = action.onClick,
            enabled = action.enabled,
            modifier = modifier,
            contentPadding = padding,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        ) {
            Text(
                text = action.label,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        // 危险动作：用错误色而不是主色，避免「删除」和「保存」在视觉上完全一样
        NekoDialogActionStyle.DANGER -> {
            val icon = action.icon
            if (icon != null) {
                FilledIconButton(
                    onClick = action.onClick,
                    enabled = action.enabled,
                    modifier = modifier,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = action.iconContentDescription ?: action.label
                    )
                }
            } else {
                Button(
                    onClick = action.onClick,
                    enabled = action.enabled,
                    modifier = modifier,
                    contentPadding = padding,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(
                        text = action.label,
                        color = MaterialTheme.colorScheme.onError,
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        NekoDialogActionStyle.PRIMARY -> {
            val icon = action.icon
            if (icon != null) {
                FilledIconButton(
                    onClick = action.onClick,
                    enabled = action.enabled,
                    modifier = modifier,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = action.iconContentDescription ?: action.label
                    )
                }
            } else {
                Button(
                    onClick = action.onClick,
                    enabled = action.enabled,
                    modifier = modifier,
                    contentPadding = padding,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = action.label,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** 首次使用时居中显示主操作，横屏及大字号下可滚动。 */
@Composable
internal fun ActionEmptyState(
    icon: ImageVector,
    title: String,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center
    ) {
        EmptyState(
            title = title,
            hint = hint,
            icon = { Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) },
            action = { Button(onClick = onClick) { Text(action) } }
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    hint: String? = null,
    icon: @Composable (() -> Unit)? = null,
    /** 空态里的主行动（新建、导入…），避免用户只看到一句提示却不知道下一步点哪。 */
    action: (@Composable ColumnScope.() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            // 柔和渐变圆形底座 + 微光晕，让空状态图标更精致
            Box(
                modifier = Modifier.size(96.dp),
                contentAlignment = Alignment.Center
            ) {
                // 外围光晕
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                // 图标底色圆盘
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    icon()
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (!hint.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

/**
 * 统一错误提示：一律以系统 Toast（屏幕下方横条）呈现，不再在页面内嵌红色错误卡片。
 *
 * @param message 错误文案；为空时不提示。
 * @param onShown 提示发出后的回调，通常用于清除 ViewModel 的 error 状态，
 *                以便同样的错误下次仍能再次弹出。
 */
@Composable
fun ErrorToast(message: String?, onShown: (() -> Unit)? = null) {
    val context = LocalContext.current
    val onShownState = rememberUpdatedState(onShown)
    LaunchedEffect(message) {
        if (!message.isNullOrBlank()) {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            onShownState.value?.invoke()
        }
    }
}

/** 展示一个数据/标签的统计卡片 */
@Composable
fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier, cornerRadius = 16) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
    }
}

/**
 * 解析头像图片 URL：若是相对路径则拼接当前服务器 baseUrl，避免双斜杠。
 * 返回 null 表示无可用图片。
 * 支持 http(s):// 绝对 URL、file:// 本地路径、服务器相对路径。
 * 图标类名（如 fas fa-cat）返回 null，由调用方显示图标。
 */
fun resolveAvatarUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    // 本地文件路径：直接返回，Coil 原生支持（兼容 file:// file:/ file:/// 三种写法）
    if (path.startsWith("file:") || path.startsWith("content://")) return path
    // http(s) 绝对 URL：直接返回
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    // 图标类名（如 fas fa-cat、fasfa-cat）：非图片路径，返回 null 由调用方显示图标
    if (path.startsWith("fas ") || path.startsWith("fa-") || path.matches(FONT_AWESOME_ICON_PATTERN)) return null
    // 服务器相对路径：拼接 baseUrl
    val base = ServiceContainer.network.baseUrl().trimEnd('/')
    val relative = path.trimStart('/')
    return "$base/$relative"
}
