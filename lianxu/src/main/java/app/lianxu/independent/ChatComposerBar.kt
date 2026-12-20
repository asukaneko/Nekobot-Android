package app.lianxu.independent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ChatComposerBar(
    draft: androidx.compose.ui.text.input.TextFieldValue,
    onDraftChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    attachment: Boolean,
    tray: Boolean,
    onToggleTray: () -> Unit,
    importingImage: Boolean,
    sendBlocked: Boolean,
    inputAvailable: Boolean,
    replyStarted: Boolean,
    focused: Boolean,
    openTurnId: String?,
    submittedAt: Long,
    inputFocus: FocusRequester,
    onFocused: (Boolean) -> Unit,
    onPickMedia: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val draftText = draft.text
    val action = ChatComposerRules.action(draftText, attachment, importingImage, replyStarted)
    val enabled = ChatComposerRules.enabled(action, draftText, attachment, importingImage, sendBlocked, inputAvailable)
    val dark = Paper.luminance() < .5f
    val shape = RoundedCornerShape(24.dp)
    val interaction = remember { MutableInteractionSource() }
    Surface(Modifier.testTag("chat-input-bar"), color = ChatPageBackground, shadowElevation = 0.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).shadow(
                    2.dp, shape,
                    ambientColor = Ink.copy(alpha = if (dark) .22f else .06f),
                    spotColor = Ink.copy(alpha = if (dark) .28f else .10f),
                ).background(Paper, shape).border(
                    1.dp,
                    if (focused) Outline.copy(alpha = .55f) else Line,
                    shape,
                ).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                AttachButton(importingImage, onPickMedia)
                BasicTextField(
                    draft,
                    onDraftChange,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .focusRequester(inputFocus)
                        .onFocusChanged { onFocused(it.hasFocus) }
                        .testTag("message-input")
                        .semantics { contentDescription = "输入消息" },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    maxLines = ChatComposerRules.MAX_LINES,
                    singleLine = false,
                    interactionSource = interaction,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    decorationBox = { inner ->
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (draftText.isEmpty()) {
                                Text(
                                    "说点什么…",
                                    Modifier.testTag("message-placeholder"),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Muted.copy(alpha = .58f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box(Modifier.fillMaxWidth()) { inner() }
                        }
                    },
                )
                TrayButton(tray, importingImage, onToggleTray)
                AnimatedVisibility(
                    visible = action != ChatComposerAction.HIDDEN,
                    enter = fadeIn(if (motionReduced()) snap() else tween(120)) + expandHorizontally(),
                    exit = fadeOut(if (motionReduced()) snap() else tween(90)) + shrinkHorizontally(),
                ) {
                    SendFace(action, enabled, dark, openTurnId, submittedAt, onSend, onStop)
                }
            }
        }
    }
}

@Composable
private fun motionReduced(): Boolean =
    (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f

@Composable
private fun AttachButton(importingImage: Boolean, onPickMedia: () -> Unit) {
    val muted = Muted
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .clickable(interaction, indication = null, enabled = !importingImage, role = Role.Button, onClick = onPickMedia)
            .testTag("chat-attach")
            .semantics { contentDescription = "选择图片或视频" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(muted.copy(alpha = if (pressed) .12f else .055f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val pen = 1.8.dp.toPx()
                drawLine(muted, Offset(size.width / 2, 1.5.dp.toPx()), Offset(size.width / 2, size.height - 1.5.dp.toPx()), pen, StrokeCap.Round)
                drawLine(muted, Offset(1.5.dp.toPx(), size.height / 2), Offset(size.width - 1.5.dp.toPx(), size.height / 2), pen, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun TrayButton(tray: Boolean, importingImage: Boolean, onToggleTray: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .clickable(enabled = !importingImage, role = Role.Button, onClick = onToggleTray)
            .testTag("chat-stickers")
            .semantics {
                contentDescription = "表情包"
                stateDescription = if (tray) "表情面板已打开" else "表情面板已收起"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(if (tray) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            ComposerTrayIcon(tray)
        }
    }
}

@Composable
private fun ComposerTrayIcon(tray: Boolean) {
    val ink = if (tray) GreenText else Muted
    val iconModifier = if (tray) Modifier.size(width = 21.dp, height = 15.dp) else Modifier.size(21.dp)
    Canvas(iconModifier) {
        val pen = 1.8.dp.toPx()
        if (!tray) {
            drawCircle(ink, size.minDimension / 2 - pen / 2, style = Stroke(pen))
            drawCircle(ink, 1.35.dp.toPx(), Offset(size.width * .36f, size.height * .38f))
            drawCircle(ink, 1.35.dp.toPx(), Offset(size.width * .64f, size.height * .38f))
            drawArc(
                ink, 24f, 132f, false,
                topLeft = Offset(size.width * .29f, size.height * .34f),
                size = androidx.compose.ui.geometry.Size(size.width * .42f, size.height * .28f),
                style = Stroke(pen, cap = StrokeCap.Round),
            )
        } else {
            val left = pen / 2
            val top = pen / 2
            val right = size.width - pen / 2
            val bottom = size.height - pen / 2
            val radius = 3.dp.toPx()
            drawRoundRect(
                ink, topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(right - left, bottom - top),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                style = Stroke(pen),
            )
            val dot = 0.85.dp.toPx()
            repeat(2) { row ->
                repeat(3) { col ->
                    drawCircle(
                        ink, dot,
                        Offset(
                            left + (right - left) * (0.22f + col * 0.28f),
                            top + (bottom - top) * (0.34f + row * 0.26f),
                        ),
                    )
                }
            }
            val spaceY = bottom - (bottom - top) * 0.18f
            drawLine(ink, Offset(left + (right - left) * 0.28f, spaceY),
                Offset(right - (right - left) * 0.28f, spaceY), pen, StrokeCap.Round)
        }
    }
}

@Composable
private fun SendFace(
    action: ChatComposerAction,
    enabled: Boolean,
    dark: Boolean,
    openTurnId: String?,
    submittedAt: Long,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val stopping = action == ChatComposerAction.STOP
    val reduced = motionReduced()
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val stopFace = if (dark) Color(0xFF573A38) else Color(0xFFF1D6D2)
    val stopIcon = if (dark) Color(0xFFE9B6B1) else Color(0xFF915753)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val faceScale by animateFloatAsState(
        if (pressed && enabled) .94f else 1f,
        if (reduced) snap() else tween(140, easing = CubicBezierEasing(.22f, 1f, .36f, 1f)),
        label = "发送按钮",
    )
    val faceColor by animateColorAsState(
        when {
            !enabled -> primary.copy(alpha = .14f)
            stopping -> if (pressed) stopFace.copy(alpha = .86f) else stopFace
            pressed -> primary.copy(alpha = .86f)
            else -> primary
        },
        if (reduced) snap() else tween(120),
        label = "发送底色",
    )
    val fontScale = LocalDensity.current.fontScale
    val sendTextSize = (13.5f * fontScale.coerceAtMost(1.22f) / fontScale).sp
    Box(
        Modifier
            .then(if (stopping) Modifier.size(48.dp) else Modifier.height(48.dp).widthIn(min = 56.dp))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                if (stopping) {
                    if (android.os.SystemClock.uptimeMillis() - submittedAt > android.view.ViewConfiguration.getDoubleTapTimeout()) onStop()
                } else onSend()
            }
            .testTag(if (stopping) "cancel-turn-${openTurnId.orEmpty()}" else "send-message")
            .semantics { contentDescription = if (stopping) "停止回复" else "发送" }
            .then(if (stopping) Modifier else Modifier.padding(start = 2.dp, end = 6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (stopping) {
            Box(
                Modifier.size(36.dp).scale(faceScale).clip(CircleShape).background(faceColor).testTag("chat-send-face"),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(stopIcon))
            }
        } else {
            Box(
                Modifier.height(36.dp).widthIn(min = 52.dp).scale(faceScale)
                    .clip(RoundedCornerShape(18.dp)).background(faceColor).testTag("chat-send-face")
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "发送",
                    fontSize = sendTextSize,
                    lineHeight = (13.5f * fontScale.coerceAtMost(1.22f) / fontScale + 4f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) onPrimary else primary.copy(alpha = .5f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
