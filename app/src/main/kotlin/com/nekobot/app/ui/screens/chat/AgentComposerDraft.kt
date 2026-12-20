package com.nekobot.app.ui.screens.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** 欢迎页和输入栏共用的草稿。暂存目录只用于附件，不能拿来查询或写入会话。 */
internal class AgentComposerDraft(
    val field: MutableState<TextFieldValue>,
    val attachments: MutableState<List<Map<String, Any>>>,
    model: MutableState<String?>
) {
    val focus = FocusRequester()
    val fileBusy = mutableStateOf(false)
    var modelId by model

    fun fill(text: String) {
        field.value = TextFieldValue(text, TextRange(text.length))
        focus.requestFocus()
    }
}

@Composable
internal fun rememberAgentComposerDraft(): AgentComposerDraft {
    val context = LocalContext.current
    val field = rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val model = rememberSaveable { mutableStateOf<String?>(null) }
    // 从工作集或表情管理返回时恢复附件，仅全新进入欢迎页时清理上次未发送的文件。
    var initialized by rememberSaveable { mutableStateOf(false) }
    return remember {
        val key = PendingAttachmentStore.DRAFT_STAGING_KEY
        if (!initialized) {
            PendingAttachmentStore.discard(context, key)
            initialized = true
        }
        AgentComposerDraft(field, mutableStateOf(PendingAttachmentStore.load(context, key)), model)
    }
}
