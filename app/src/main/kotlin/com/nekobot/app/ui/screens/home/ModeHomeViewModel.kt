package com.nekobot.app.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.CreateSessionRequest
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.WorkspaceSet
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.BaseViewModel
import com.nekobot.app.ui.components.resolveAvatarUrl
import com.nekobot.app.ui.screens.chat.ChatAttachmentUploadResult
import com.nekobot.app.ui.screens.chat.ChatPendingPrompt
import com.nekobot.app.ui.screens.chat.uploadStagedChatAttachments
import com.nekobot.app.ui.screens.sessions.SessionListRow
import com.nekobot.app.ui.screens.sessions.buildSessionListRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 模式首页的轻量 ViewModel：只负责「会话 + 角色」快照与模式内的新建会话。
 *
 * 不复用 [com.nekobot.app.ui.screens.sessions.SessionsViewModel]：模式页不承担筛选、
 * 多选、统计等能力，保持一份干净的数据源，也方便后续给某个模式单独扩展。
 */
class ModeHomeViewModel : BaseViewModel() {

    private val _sessions = MutableStateFlow<List<Session>>(emptyList())
    private val _characters = MutableStateFlow<List<CharacterPreset>>(emptyList())
    private val _workspaceSets = MutableStateFlow<List<WorkspaceSet>>(emptyList())
    private val _creating = MutableStateFlow(false)

    val characters: StateFlow<List<CharacterPreset>> = _characters.asStateFlow()

    /** 工作集列表：新建 Agent 会话时可选，侧栏按工作集折叠时用来取名称。 */
    val workspaceSets: StateFlow<List<WorkspaceSet>> = _workspaceSets.asStateFlow()

    /** 新建会话提交中：页面据此禁用输入与按钮，避免重复创建。 */
    val creating: StateFlow<Boolean> = _creating.asStateFlow()

    /** 全部可见会话（排除归档），按最近更新排序。 */
    val rows: StateFlow<List<SessionListRow>> = combine(_sessions, _characters) { sessions, characters ->
        buildSessionListRows(
            sessions = sessions
                .filter { it.isArchive != true && it.archived != true }
                .sortedByDescending { it.updatedAt ?: it.createdAt.orEmpty() },
            characters = characters,
            portraitUrlResolver = { resolveAvatarUrl(it) }
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun load() {
        launchResult(
            block = { unified.listSessionSummaries() },
            onSuccess = { _sessions.value = it ?: emptyList() }
        )
        launchResult(
            block = { unified.listCharacters() },
            onSuccess = { _characters.value = it ?: emptyList() }
        )
        refreshWorkspaceSets()
    }

    /** 工作集有增删改后刷新（侧栏分组标题与新建会话的选择器共用）。 */
    fun refreshWorkspaceSets() {
        viewModelScope.launch {
            _workspaceSets.value = runCatching { unified.listWorkspaceSets() }.getOrDefault(emptyList())
        }
    }

    /**
     * 创建 Agent 会话，并把用户输入的第一句话交给会话页发送。
     *
     * 欢迎页本身不建会话：只有点了发送才走到这里。
     * 欢迎页选好的文件先上传到新会话的工作区，再随这句话一起交给会话页，
     * 因此 [onReady] 会带回上传失败的附件数量（0 表示全部成功）。
     *
     * @param workspaceSetId 新会话加入的工作集；null 表示不加入
     */
    fun createAgentSession(
        context: android.content.Context,
        firstText: String,
        attachments: List<Map<String, Any>>,
        workspaceSetId: String?,
        modelId: String?,
        onReady: (sessionId: String, failedAttachments: Int) -> Unit
    ) {
        if (_creating.value) return
        _creating.value = true
        val appContext = context.applicationContext
        viewModelScope.launch {
            try {
                val request = CreateSessionRequest(
                    name = string(R.string.sessions_agent_chat),
                    sessionMode = "agent",
                    systemPrompt = "",
                    firstMessage = "",
                    senderName = "Agent",
                    characterId = "",
                    userId = ServiceContainer.prefs.username.takeIf { it.isNotBlank() },
                    initialChatModelId = modelId,
                    workspaceSetId = workspaceSetId?.takeIf { it.isNotBlank() }
                )
                when (val result = unified.createSession(request)) {
                    is Resource.Success -> {
                        val sessionId = result.data?.id?.takeIf { it.isNotBlank() }
                        if (sessionId == null) {
                            showError(string(R.string.common_unknown_error))
                            return@launch
                        }
                        // 附件必须挂在真实会话下：会话创建后再上传，失败的部分仍可继续发送文字
                        val upload = if (attachments.isEmpty()) {
                            ChatAttachmentUploadResult(emptyList(), 0)
                        } else {
                            uploadStagedChatAttachments(appContext, sessionId, attachments)
                        }
                        ChatPendingPrompt.put(sessionId, firstText, upload.attachments)
                        onReady(sessionId, upload.failedCount)
                    }
                    is Resource.Error -> showError(result.message)
                    is Resource.Loading -> Unit
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showError(error.message ?: string(R.string.common_unknown_error))
            } finally {
                _creating.value = false
            }
        }
    }

    /** 为角色新建一个会话，成功后回调 sessionId。 */
    fun createSessionForCharacter(characterId: String, characterName: String, onReady: (String) -> Unit) {
        if (_creating.value) return
        _creating.value = true
        viewModelScope.launch {
            try {
                val request = CreateSessionRequest(
                    name = characterName,
                    sessionMode = "character",
                    characterId = characterId,
                    userId = ServiceContainer.prefs.username.takeIf { it.isNotBlank() }
                )
                when (val result = unified.createSession(request)) {
                    is Resource.Success -> {
                        val sessionId = result.data?.id?.takeIf { it.isNotBlank() }
                        if (sessionId == null) {
                            showError(string(R.string.common_unknown_error))
                            return@launch
                        }
                        showToast(string(R.string.sessions_created_toast))
                        onReady(sessionId)
                    }
                    is Resource.Error -> showError(result.message)
                    is Resource.Loading -> Unit
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showError(error.message ?: string(R.string.common_unknown_error))
            } finally {
                _creating.value = false
            }
        }
    }
}
