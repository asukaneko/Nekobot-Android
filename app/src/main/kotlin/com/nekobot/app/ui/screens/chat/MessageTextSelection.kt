package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import com.nekobot.app.data.model.Message
import com.nekobot.app.ui.components.LocalBubbleHandlesSelection
import kotlinx.coroutines.awaitCancellation

/** 系统手柄和菜单各占一个窗口。只在主窗口收到新的按下事件时收起选区。 */
internal class MessageMenuState(private val focusManager: FocusManager) : TextContextMenuSession {
    var current by mutableStateOf<MessageMenu?>(null)

    override fun close() {
        val menu = current ?: return
        current = null
        if (menu.hasSelection) focusManager.clearFocus()
    }

    fun dismissOnChatTouch(): Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (current?.hasSelection == true) close()
        }
    }
}

internal class MessageMenu(
    val target: Message,
    private val coordinates: () -> LayoutCoordinates?,
    private val selection: TextContextMenuDataProvider?
) {
    val hasSelection get() = selection != null

    // Compose 提供的选区已经包含手柄高度。长气泡按选区定位，空白处长按仍按整个气泡定位。
    val anchor: IntRect?
        get() {
            val coords = coordinates()?.takeIf { it.isAttached } ?: return null
            val bounds = selection?.contentBounds(coords)?.translate(coords.positionInWindow())
            return (bounds ?: coords.boundsInWindow()).roundToIntRect()
        }

    // 使用当前渲染文本的操作，避免从 Markdown 原文反推偏移或误复制隐藏内容。
    private fun action(key: Any) = selection?.data()?.components
        ?.firstOrNull { it.key == key } as? TextContextMenuItem

    val copy get() = action(TextContextMenuKeys.CopyKey)
    val selectAll get() = action(TextContextMenuKeys.SelectAllKey)
}

/** 每个气泡段只建一个正文选区，复用 Compose 的分词、长按拖选、双手柄和放大镜。 */
@Composable
internal fun MessageBubbleSegment(
    message: Message,
    segmentKey: String,
    menuState: MessageMenuState?,
    selectionMode: Boolean,
    onToggleSelection: () -> Unit,
    modifier: Modifier,
    padding: Modifier,
    content: @Composable () -> Unit
) {
    if (selectionMode || menuState == null) {
        val interaction = if (selectionMode) Modifier.combinedClickable(
            onClick = onToggleSelection, onLongClick = onToggleSelection
        ) else Modifier
        Box(modifier.then(interaction).then(padding)) {
            CompositionLocalProvider(LocalBubbleHandlesSelection provides selectionMode, content = content)
        }
        return
    }

    val target by rememberUpdatedState(message)
    var coordinates by remember(segmentKey) {
        mutableStateOf<LayoutCoordinates?>(null)
    }
    // 坐标对象会被复用。仅当窗口中的实际位置改变时才刷新菜单，避免布局反复触发重组。
    var bubbleBounds by remember(segmentKey) { mutableStateOf<IntRect?>(null) }
    val toolbar = remember(menuState, segmentKey) {
        object : TextContextMenuProvider {
            fun open(selection: TextContextMenuDataProvider?) =
                MessageMenu(target, { bubbleBounds?.let { coordinates } }, selection).also { menuState.current = it }

            override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                val menu = open(dataProvider)
                try {
                    awaitCancellation()
                } finally {
                    // 拖动手柄、正文变化或气泡离开列表时，系统会取消当前菜单。
                    if (menuState.current === menu) menuState.current = null
                }
            }
        }
    }

    val parentToolbar = LocalTextContextMenuToolbarProvider.current
    CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides toolbar) {
        SelectionContainer(
            modifier = modifier
                .onGloballyPositioned {
                    coordinates = it
                    bubbleBounds = it.boundsInWindow().roundToIntRect()
                }
                .semantics { onLongClick { toolbar.open(null); true } }
                .pointerInput(toolbar) {
                    // 文字长按会消费抬起事件。仅在气泡留白等未处理长按的位置补充消息菜单。
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                        up.consume()
                        toolbar.open(null)
                    }
                }
                .then(padding)
        ) {
            // 子内容打开的预览或全屏窗口继续使用系统菜单。
            CompositionLocalProvider(
                LocalTextContextMenuToolbarProvider provides parentToolbar,
                LocalBubbleHandlesSelection provides true,
                content = content
            )
        }
    }
}
