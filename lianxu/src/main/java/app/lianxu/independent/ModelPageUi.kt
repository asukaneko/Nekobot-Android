package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 2026-12-12 全局 UI 整理·批次一。
 * 模型页共用的行、标签框、胶囊按钮和更多操作面板。只服务设置与模型相关页面，
 * 不改动聊天、记忆等页面的既有组件。
 */

private val ModelUiMuted: Color @Composable get() = Muted
private val ModelUiInk: Color @Composable get() = Ink
private val ModelUiLine: Color @Composable get() = Line

/** 分组卡片：暖白圆角、细边，行与行之间用细分隔线。 */
@Composable internal fun ModelCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper)
            .border(.5.dp, ModelUiLine, RoundedCornerShape(UiSpace.radius)),
        content = content
    )
}

@Composable internal fun ModelCardDivider(start: Int = 16) {
    HorizontalDivider(Modifier.padding(start = start.dp, end = 16.dp), thickness = .5.dp, color = ModelUiLine)
}

/** 小节标题。右侧可以带一个文字动作，例如「模型用途」。 */
@Composable internal fun ModelSectionHeader(
    title: String,
    action: String? = null,
    actionTag: String = "",
    onAction: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (action == null) 28.dp else 48.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = ModelUiMuted)
        if (action != null && onAction != null) {
            Box(
                Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onAction)
                    .testTag(actionTag),
                contentAlignment = Alignment.Center
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = GreenText)
            }
        }
    }
}

/** 顶部无框下划线大号抬头输入（如模型配置名称），与下方表单字段拉开主次层次。 */
@Composable internal fun ConfigUnderlineTitleField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    tag: String,
    description: String = "配置名称",
) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ModelUiInk,
                ),
                cursorBrush = SolidColor(GreenText),
                modifier = Modifier.weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .testTag(tag)
                    .semantics { contentDescription = description },
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 28.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = ModelUiMuted.copy(alpha = .55f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
            ControlIcon("edit", if (focused) GreenText else ModelUiMuted.copy(alpha = .65f), 16.dp)
        }
        HorizontalDivider(
            thickness = if (focused) 1.5.dp else 1.dp,
            color = if (focused) GreenText.copy(alpha = .7f) else ModelUiLine,
        )
    }
}

/** 卡片内无外框满宽输入行：彻底去掉输入框套框，仅保留清晰小标签与整行可编辑区域。 */
@Composable internal fun ConfigFlatField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    placeholder: String = "",
    keyboard: KeyboardType = KeyboardType.Text,
    monospace: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    supporting: (@Composable () -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = ModelUiMuted)
            trailing?.invoke(this)
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                visualTransformation = visualTransformation,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = if (monospace) 13.5.sp else 14.5.sp,
                    lineHeight = 21.sp,
                    fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                    color = ModelUiInk,
                ),
                cursorBrush = SolidColor(GreenText),
                modifier = Modifier.weight(1f)
                    .testTag(tag)
                    .semantics { contentDescription = label },
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = if (monospace) 13.5.sp else 14.5.sp,
                                    fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                                ),
                                color = ModelUiMuted.copy(alpha = .58f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
            trailingIcon?.invoke()
        }
        supporting?.invoke()
    }
}

/** 数字参数行（去框版）：左侧名称与可选说明，右侧右对齐下划线数字输入。 */
@Composable internal fun ConfigTokenRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    tag: String,
    keyboard: KeyboardType = KeyboardType.Number,
    hint: String = "",
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = ModelUiInk)
            if (hint.isNotEmpty()) {
                Text(hint, style = MaterialTheme.typography.labelSmall, color = ModelUiMuted)
            }
        }
        Column(Modifier.widthIn(min = 88.dp, max = 120.dp)) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = ModelUiInk,
                    textAlign = TextAlign.End,
                ),
                cursorBrush = SolidColor(GreenText),
                modifier = Modifier.fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .testTag(tag)
                    .semantics { contentDescription = label },
            )
            Spacer(Modifier.height(3.dp))
            HorizontalDivider(
                thickness = if (focused) 1.5.dp else 1.dp,
                color = if (focused) GreenText.copy(alpha = .7f) else ModelUiLine,
            )
        }
    }
}

/** 紧凑动作胶囊：视觉小、热区仍是 48 dp。 */
@Composable internal fun SoftChip(
    text: String, tag: String, enabled: Boolean = true, tonal: Boolean = true, onClick: () -> Unit
) {
    Box(
        Modifier.heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        val ground = if (tonal) SelectedBackground else Color.Transparent
        val ink = when {
            !enabled -> ModelUiMuted.copy(alpha = .5f)
            tonal -> if (Paper.luminance() < .5f) Ink else GreenText
            else -> GreenText
        }
        Text(
            text, Modifier.clip(CircleShape).background(ground)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1
        )
    }
}

/** 用途小标：出现在模型名称旁边，表示这份配置当前承担的分工。 */
@Composable internal fun PurposePill(text: String, tag: String = "") {
    val ground = if (Paper.luminance() < .5f) ConfigSuccess.copy(alpha = .18f) else ConfigSuccess.copy(alpha = .13f)
    Text(
        text,
        Modifier.then(if (tag.isEmpty()) Modifier else Modifier.testTag(tag))
            .clip(CircleShape).background(ground).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = ConfigSuccess, maxLines = 1
    )
}

/** 列表一行的信息块：名称与用途 ▸ 服务商 · 模型 ▸ 连通状态，三行分开读。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ModelRowBody(
    name: String, roles: List<String>, provider: String, model: String,
    testOk: Boolean, modifier: Modifier = Modifier, rolesTag: String = ""
) {
    Column(modifier.heightIn(min = 56.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium,
                color = ModelUiInk, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (roles.isNotEmpty()) {
                val label = if (roles.size <= 2) roles.joinToString(" · ") else "${roles.first()}等${roles.size}项"
                PurposePill(label, rolesTag)
            }
        }
        // 长模型 ID 折行显示，不截断成看不懂的省略号；行高随内容增长。
        Text(
            "$provider · $model", style = MaterialTheme.typography.bodySmall, color = ModelUiMuted,
            maxLines = 3, overflow = TextOverflow.Visible
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (testOk) ConnectedLight(Modifier) else Spacer(Modifier.size(6.dp).background(ModelUiMuted.copy(alpha = .45f), CircleShape))
            Text(
                if (testOk) "上次测试通过" else "未测通",
                style = MaterialTheme.typography.labelSmall, color = ModelUiMuted, maxLines = 1
            )
        }
    }
}

/** 「+ 添加…」行：圆角加号块 + 说明文字，整行可点。 */
@Composable internal fun ModelAddRow(label: String, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClick = onClick)
            .testTag(tag).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(SelectedBackground),
            contentAlignment = Alignment.Center
        ) { ControlIcon("plus", if (Paper.luminance() < .5f) Ink else Muted, 18.dp) }
        Text(label, style = MaterialTheme.typography.bodyMedium, color = GreenText)
    }
}

/** 服务商标记：首字母方块，与首页目录徽章同一手感。 */
@Composable internal fun ProviderMark(p: ProviderPreset) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        if (ProviderCatalog.isManual(p)) NavigationIcon(2, false)
        else Text(
            providerName(p).take(1), style = MaterialTheme.typography.titleMedium,
            color = ModelUiMuted, fontWeight = FontWeight.Medium
        )
    }
}

/** 协议名：服务商下面只写接口形态，密钥和地域留在各自位置。 */
internal fun modelProtocolLabel(preset: ProviderPreset): String = when {
    preset.id.endsWith("responses") -> "OpenAI Responses"
    preset.id.endsWith("anthropic") -> "Anthropic Messages"
    preset.base.isBlank() -> "自定义兼容接口"
    else -> "OpenAI Chat Completions"
}

/** 高级设置摘要：直接展示上下文容量缩写与聊天生成上限。 */
internal fun advancedSummary(budgets: ModelBudgetDraft): String =
    "${ContextSize.label(budgets.context)} / ${budgets.chat.ifBlank { "0" }}"

/** 配置操作面板：低频动作从主表单退出，危险操作仍保留确认。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ModelMoreSheet(
    id: String, isDefault: Boolean, enabled: Boolean,
    onDismiss: () -> Unit,
    makeDefault: () -> Unit, duplicate: () -> Unit, delete: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Paper,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        // 面板内容可滚动：小屏和大字号下仍能逐项触及，也让自动化测试可以滚到目标行。
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("config-more-sheet")) {
            Row(
                Modifier.fillMaxWidth().padding(start = UiSpace.page, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "配置操作", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    color = Ink, fontWeight = FontWeight.Medium
                )
                Box(
                    Modifier.size(UiSpace.action).clickable(role = Role.Button, onClick = onDismiss)
                        .testTag("config-more-close"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", style = MaterialTheme.typography.titleMedium, color = Muted)
                }
            }
            ModelMoreAction(if (isDefault) "已为默认" else "设为默认", "config-default-$id", enabled && !isDefault) {
                onDismiss(); makeDefault()
            }
            ModelMoreAction("复制一份", "config-duplicate-$id", enabled) { duplicate() }
            ModelMoreAction("删除配置", "config-delete-$id", enabled, danger = true) { onDismiss(); delete() }
            Spacer(Modifier.height(UiSpace.small))
        }
    }
}

@Composable private fun ModelMoreAction(
    label: String, tag: String, enabled: Boolean, danger: Boolean = false, onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = UiSpace.action)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag)
            .padding(horizontal = UiSpace.page),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, style = MaterialTheme.typography.bodyLarge,
            color = when {
                danger -> MaterialTheme.colorScheme.error
                enabled -> Ink
                else -> Muted
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    HorizontalDivider(Modifier.padding(horizontal = UiSpace.page), thickness = .5.dp, color = Line)
}

/** 顶部「…」入口，和保存按钮并排。 */
@Composable internal fun ModelMoreButton(onClick: () -> Unit) {
    Box(
        Modifier.size(UiSpace.action).clickable(role = Role.Button, onClick = onClick)
            .testTag("config-more"),
        contentAlignment = Alignment.Center
    ) { ControlIcon("more", Ink, 22.dp) }
}

/** 列表页「更换」这类轻动作。 */
@Composable internal fun InlineTextAction(text: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.bodyMedium, color = if (enabled) GreenText else Muted) }
}

/** 行尾的当前值，例如「日常对话」「未配置」。 */
@Composable internal fun ModelRowValue(text: String, tag: String = "", maxWidth: Int = 160) {
    Text(
        text,
        Modifier.then(if (tag.isEmpty()) Modifier else Modifier.testTag(tag))
            .widthIn(max = maxWidth.dp),
        style = MaterialTheme.typography.bodyMedium, color = ModelUiMuted,
        maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}
