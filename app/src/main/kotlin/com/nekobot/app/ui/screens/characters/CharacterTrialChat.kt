package com.nekobot.app.ui.screens.characters

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.remote.RealtimeEvent
import com.nekobot.app.data.repository.UnifiedRepository
import com.nekobot.app.ui.components.BorderlessOutlinedTextField as OutlinedTextField
import com.nekobot.app.ui.components.MarkdownText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class CharacterTrialMessage(
    val id: String,
    val role: String,
    val content: String,
    val isStreaming: Boolean = false
)

/**
 * 角色卡试聊状态机：所有对话轮次只保存在内存，直接用当前编辑草稿生成提示词。
 * 不创建会话、不写 Room 消息表、不改角色运行时状态，因此不会污染正式会话。
 */
class CharacterTrialChatController(
    private val scope: CoroutineScope,
    private val draftProvider: () -> CharacterPreset,
    private val unified: UnifiedRepository = ServiceContainer.unified
) {
    private val _messages = MutableStateFlow<List<CharacterTrialMessage>>(emptyList())
    val messages: StateFlow<List<CharacterTrialMessage>> = _messages.asStateFlow()

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val committedTurns = mutableListOf<Pair<String, String>>()
    private var initialized = false
    private var generation = 0
    private var job: Job? = null
    private var activeRequestTag: String? = null

    private fun localizedString(resId: Int): String = ServiceContainer.getString(resId)

    fun ensureInitialized() {
        if (initialized) return
        initialized = true
        seedGreeting()
    }

    private fun seedGreeting() {
        val draft = draftProvider()
        val userName = ServiceContainer.prefs.username.trim().ifBlank { "用户" }
        val charName = draft.name.orEmpty().trim().ifBlank { "角色" }
        val greetingRaw = draft.firstMessage?.takeIf { it.isNotBlank() } ?: draft.greeting.orEmpty()
        val greeting = RoleplayGenerationPrompts.applyMacros(greetingRaw, userName, charName)
            .replace("<||>", "\n\n").trim()
        committedTurns.clear()
        if (greeting.isNotEmpty()) {
            committedTurns.add("assistant" to greeting)
            _messages.value = listOf(
                CharacterTrialMessage(id = UUID.randomUUID().toString(), role = "assistant", content = greeting)
            )
        } else {
            _messages.value = emptyList()
        }
    }

    fun reset() {
        generation++
        activeRequestTag?.let { unified.cancelStatelessRequests(it) }
        activeRequestTag = null
        job?.cancel()
        job = null
        _sending.value = false
        _error.value = null
        initialized = true
        seedGreeting()
    }

    fun stop() {
        if (!_sending.value) return
        activeRequestTag?.let { unified.cancelStatelessRequests(it) }
        _sending.value = false
        job?.cancel()
    }

    fun consumeError() {
        _error.value = null
    }

    fun send(text: String) {
        val input = text.trim()
        if (input.isEmpty() || _sending.value) return
        if (!ServiceContainer.prefs.isLocalMode) {
            _error.value = localizedString(R.string.rp_feature_local_only)
            return
        }
        ensureInitialized()
        val historyBefore = committedTurns.toList()
        val draft = draftProvider()
        val userText = RoleplayGenerationPrompts.applyMacros(
            input,
            ServiceContainer.prefs.username.trim().ifBlank { "用户" },
            draft.name.orEmpty().trim().ifBlank { "角色" }
        )

        _messages.value = _messages.value + CharacterTrialMessage(
            id = UUID.randomUUID().toString(), role = "user", content = input
        )
        committedTurns.add("user" to userText)

        val gen = ++generation
        val reqTag = "trial_" + UUID.randomUUID().toString().replace("-", "")
        activeRequestTag = reqTag
        _sending.value = true
        val streamId = UUID.randomUUID().toString()
        val buffer = StringBuilder()
        var committed = false

        fun finalizeStreamItem() {
            if (committed) return
            committed = true
            val finalText = buffer.toString().replace("<||>", "\n\n").trim()
            if (finalText.isNotEmpty()) {
                _messages.value = _messages.value.map { item ->
                    if (item.id == streamId) item.copy(content = finalText, isStreaming = false) else item
                }
                committedTurns.add("assistant" to finalText)
            } else {
                _messages.value = _messages.value.filterNot { it.id == streamId }
            }
        }

        job = scope.launch {
            try {
                val flow = unified.streamCharacterTrial(
                    draft = draft,
                    historyTurns = historyBefore,
                    userInput = userText,
                    reasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE,
                    requestTag = reqTag
                )
                if (flow == null) {
                    _error.value = localizedString(R.string.rp_feature_local_only)
                    return@launch
                }
                if (gen == generation) {
                    _messages.value = _messages.value + CharacterTrialMessage(
                        id = streamId, role = "assistant", content = "", isStreaming = true
                    )
                }
                flow.collect { event ->
                    if (gen != generation) return@collect
                    when (event) {
                        is RealtimeEvent.StreamStart -> {
                            // 故障转移到备用模型时清掉上一次未放行的残片
                            if (buffer.isNotEmpty()) {
                                buffer.setLength(0)
                                _messages.value = _messages.value.map { item ->
                                    if (item.id == streamId) item.copy(content = "") else item
                                }
                            }
                        }
                        is RealtimeEvent.StreamChunk -> {
                            buffer.append(event.chunk)
                            val partial = buffer.toString().replace("<||>", "\n\n")
                            _messages.value = _messages.value.map { item ->
                                if (item.id == streamId) item.copy(content = partial, isStreaming = true) else item
                            }
                        }
                        is RealtimeEvent.Error -> {
                            _error.value = event.message ?: localizedString(R.string.character_trial_failed)
                        }
                        is RealtimeEvent.StreamEnd -> finalizeStreamItem()
                        else -> Unit
                    }
                }
                finalizeStreamItem()
            } catch (_: CancellationException) {
                if (gen == generation) finalizeStreamItem()
            } catch (e: Exception) {
                if (gen == generation) {
                    _error.value = e.message ?: localizedString(R.string.character_trial_failed)
                }
            } finally {
                if (gen == generation) {
                    finalizeStreamItem()
                    _sending.value = false
                    activeRequestTag = null
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterTrialChatDialog(
    controller: CharacterTrialChatController,
    characterName: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val messages by controller.messages.collectAsStateWithLifecycle()
    val sending by controller.sending.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { controller.ensureInitialized() }
    LaunchedEffect(error) {
        val message = error
        if (!message.isNullOrBlank()) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            controller.consumeError()
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    Dialog(
        onDismissRequest = {
            controller.stop()
            onDismiss()
        },
        // 全屏弹窗必须自行适配系统栏和输入法；保持默认的 decorFitsSystemWindows
        // 会让系统先缩一次窗口、imePadding 再抬一次，输入栏因此高于键盘。
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.character_trial_chat) +
                                    characterName.trim().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = {
                                controller.stop()
                                onDismiss()
                            }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                            }
                        },
                        actions = {
                            IconButton(onClick = { controller.reset() }) {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.character_trial_reset)
                                )
                            }
                        }
                    )
                }
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding()
                ) {
                    Text(
                        text = stringResource(R.string.character_trial_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(messages, key = { it.id }) { item ->
                            val isUser = item.role == "user"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isUser) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.widthIn(max = 320.dp)
                                ) {
                                    Box(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                        if (item.content.isBlank() && item.isStreaming) {
                                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                        } else {
                                            MarkdownText(
                                                text = item.content,
                                                color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodyMedium,
                                                chatMode = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = { Text(stringResource(R.string.character_trial_input_hint)) },
                            maxLines = 4,
                            enabled = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        if (sending) {
                            IconButton(onClick = { controller.stop() }) {
                                Icon(
                                    Icons.Filled.Stop,
                                    contentDescription = stringResource(R.string.rp_stop),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val toSend = input
                                    input = ""
                                    controller.send(toSend)
                                },
                                enabled = input.isNotBlank()
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = stringResource(R.string.rp_send),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
