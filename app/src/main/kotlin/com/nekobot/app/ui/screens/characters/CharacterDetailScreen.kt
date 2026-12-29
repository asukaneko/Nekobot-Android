package com.nekobot.app.ui.screens.characters

import com.nekobot.app.data.repository.CharacterDeleteApproval
import androidx.compose.ui.platform.LocalResources

import com.nekobot.app.ui.components.GlassAlertDialog as AlertDialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import com.nekobot.app.ui.components.CharacterAvatarPhoto
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material3.*
import com.nekobot.app.ui.components.BorderlessOutlinedTextField as OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.AppMode
import com.nekobot.app.data.local.card.CharacterExportFormat
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.GreetingProfile
import com.nekobot.app.data.model.GreetingProfileCodec
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.components.LoadingOverlay
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.UUID

/**
 * 角色详情/编辑页 ViewModel：负责加载角色、编辑各字段、保存与删除。
 * 当 characterId == "new" 时为新建模式，不加载现有数据。
 */
class CharacterViewModel(characterId: String) : com.nekobot.app.ui.BaseViewModel() {

    private val isNew = characterId == "new"
    internal val liveDraft = CharacterLiveDraft(characterId.takeUnless { isNew }, viewModelScope) {
        showToast(string(it))
    }

    private val _character = MutableStateFlow<CharacterPreset?>(null)
    val character: StateFlow<CharacterPreset?> = _character.asStateFlow()
    internal val examplePairs = MutableStateFlow<List<com.nekobot.app.data.local.ai.CompanionExample>>(emptyList())
    internal val examplesState = MutableStateFlow("disabled")
    internal val examplesVisible = MutableStateFlow(false)
    private var savedExamplePairs = emptyList<com.nekobot.app.data.local.ai.CompanionExample>()
    private var examplesSessionId: String? = null
    private var examplesJob: kotlinx.coroutines.Job? = null
    val companionRole = MutableStateFlow<Boolean?>(if (isNew) false else null)
    private var originalInitialState: com.google.gson.JsonObject? = null

    // 各编辑字段（与服务端 custom-presets 完整字段对应）
    val name = MutableStateFlow("")
    val description = MutableStateFlow("")
    val avatar = MutableStateFlow("")
    val portrait = MutableStateFlow("")
    private val _generatedPortrait = MutableStateFlow<String?>(null)
    val generatedPortrait: StateFlow<String?> = _generatedPortrait.asStateFlow()
    val basicInfo = MutableStateFlow("")
    val personality = MutableStateFlow("")
    val firstMessage = MutableStateFlow("")
    val alternateGreetings = MutableStateFlow<List<String>>(emptyList())
    /** 与 [firstMessage] + alternateGreetings 对齐的开场白绑定配置。 */
    val greetingProfiles = MutableStateFlow<List<GreetingProfile>>(listOf(GreetingProfile()))
    val scenario = MutableStateFlow("")
    val dialogExamples = MutableStateFlow("")
    val responseFormat = MutableStateFlow("")
    val rulesText = MutableStateFlow("")
    val systemPrompt = MutableStateFlow("")
    val tagsText = MutableStateFlow("")

    // 六维初始关系状态（0-100）+ 初始心情
    val affection = MutableStateFlow(50)
    val trust = MutableStateFlow(50)
    val familiarity = MutableStateFlow(30)
    val dependency = MutableStateFlow(30)
    val security = MutableStateFlow(50)
    val jealousy = MutableStateFlow(0)
    val mood = MutableStateFlow(string(R.string.character_default_mood))

    init {
        if (!isNew) load(characterId)
    }

    /** 加载现有角色并填充编辑字段 */
    fun load(id: String) {
        companionRole.value = null
        launchResult(
            block = {
                val ownedSession = if (isLocalMode) ServiceContainer.localRepository.companionSessionForCharacter(id) else null
                val companion = ownedSession != null
                examplesSessionId = ownedSession
                val examples = ownedSession?.let { ServiceContainer.localRepository.companionExamples(it) }
                examplePairs.value = examples?.let { com.nekobot.app.data.local.ai.CompanionExamplesPolicy.read(it.pairsJson) }.orEmpty()
                examplesState.value = examples?.state ?: "disabled"
                examplesVisible.value = com.nekobot.app.data.local.ai.CompanionExamplesPolicy.editorVisible(examples)
                savedExamplePairs = examplePairs.value
                examplesJob?.cancel()
                examplesJob = ownedSession?.let { sessionId -> viewModelScope.launch {
                    ServiceContainer.localRepository.observeCompanionExamples(sessionId).collect { current ->
                        val pairs = current?.let { com.nekobot.app.data.local.ai.CompanionExamplesPolicy.read(it.pairsJson) }.orEmpty()
                        if (examplePairs.value == savedExamplePairs) examplePairs.value = pairs
                        savedExamplePairs = pairs
                        examplesState.value = current?.state ?: "disabled"
                        examplesVisible.value = com.nekobot.app.data.local.ai.CompanionExamplesPolicy.editorVisible(current)
                    }
                } }
                unified.getCharacter(id).also { if (it is Resource.Success) companionRole.value = companion }
            },
            onSuccess = { c ->
                _character.value = c
                originalInitialState = c.state?.deepCopy()
                name.value = c.name.orEmpty()
                description.value = c.description.orEmpty()
                avatar.value = c.avatar.orEmpty()
                portrait.value = c.portrait.orEmpty()
                basicInfo.value = c.basicInfo.orEmpty()
                personality.value = c.personality.orEmpty()
                firstMessage.value = c.firstMessage.orEmpty()
                alternateGreetings.value = c.alternateGreetings.orEmpty()
                greetingProfiles.value = GreetingProfileCodec.options(c).map { it.profile }
                scenario.value = c.scenario.orEmpty()
                dialogExamples.value = c.exampleDialogues.orEmpty()
                responseFormat.value = c.responseFormat.orEmpty()
                rulesText.value = c.rules?.joinToString("\n").orEmpty()
                systemPrompt.value = c.systemPrompt.orEmpty()
                tagsText.value = c.tags?.joinToString(", ").orEmpty()
                // 解析六维初始状态 + 心情
                val st = c.state
                if (st != null && st.isJsonObject) {
                    val obj = st.asJsonObject
                    affection.value = obj.get("affection")?.takeIf { !it.isJsonNull }?.asInt ?: 50
                    trust.value = obj.get("trust")?.takeIf { !it.isJsonNull }?.asInt ?: 50
                    familiarity.value = obj.get("familiarity")?.takeIf { !it.isJsonNull }?.asInt ?: 30
                    dependency.value = obj.get("dependency")?.takeIf { !it.isJsonNull }?.asInt ?: 30
                    security.value = obj.get("security")?.takeIf { !it.isJsonNull }?.asInt ?: 50
                    jealousy.value = obj.get("jealousy")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                    mood.value = obj.get("mood")?.takeIf { !it.isJsonNull }?.asString ?: string(R.string.character_default_mood)
                }
            }
        )
    }

    /**
     * 保存：
     *  - POST 不传 id / systemPrompt / greeting（后端自动管理 id / created_at / systemPrompt，greeting 已合并到 firstMessage）
     *  - PUT 传部分字段做合并更新，不传 updated_at（后端管理）
     *  - state 包含六维初始关系值 + 初始心情
     */
    fun save(onSuccess: () -> Unit) {
        if (liveDraft.busy || loading.value) return
        if (companionRole.value == null) { showError(string(R.string.single_role_character_ownership_is_still_loading_reopen_this_page_before_savi)); return }
        val nameVal = name.value.trim()
        if (nameVal.isBlank()) {
            showToast(string(R.string.character_name_required))
            return
        }
        val rulesList = rulesText.value.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val tagsList = tagsText.value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val portraitToSave = generatedPortrait.value ?: portrait.value

        val payload = buildMap<String, Any?> {
            put("name", nameVal)
            description.value.trim().takeIf { it.isNotBlank() }?.let { put("description", it) }
            avatar.value.trim().takeIf { it.isNotBlank() }?.let { put("avatar", it) }
            portraitToSave.trim().takeIf { it.isNotBlank() }?.let { put("portrait", it) }
            basicInfo.value.trim().takeIf { it.isNotBlank() }?.let { put("basicInfo", it) }
            personality.value.trim().takeIf { it.isNotBlank() }?.let { put("personality", it) }
            val (cleanAlternates, alignedProfiles) = cleanAlternateEntries()
            put("firstMessage", firstMessage.value.trim())
            put("alternateGreetings", cleanAlternates)
            scenario.value.trim().takeIf { it.isNotBlank() }?.let { put("scenario", it) }
            dialogExamples.value.trim().takeIf { it.isNotBlank() }?.let { put("exampleDialogues", it) }
            responseFormat.value.trim().takeIf { it.isNotBlank() }?.let { put("responseFormat", it) }
            if (rulesList.isNotEmpty()) put("rules", rulesList)
            if (tagsList.isNotEmpty()) put("tags", tagsList)
            if (isLocalMode) put("systemPrompt", systemPrompt.value.trim())
            // 六维初始关系状态 + 心情 → state JSON 对象
            val stateObj = com.google.gson.JsonObject().apply {
                addProperty("affection", affection.value)
                addProperty("trust", trust.value)
                addProperty("familiarity", familiarity.value)
                addProperty("dependency", dependency.value)
                addProperty("security", security.value)
                addProperty("jealousy", jealousy.value)
                addProperty("mood", mood.value.trim().ifBlank { string(R.string.character_default_mood) })
            }
            val baseState = if (companionRole.value == true) originalInitialState?.deepCopy() else stateObj
            put("state", GreetingProfileCodec.mergeIntoState(baseState, alignedProfiles))
            // 显式不传：id / systemPrompt / greeting / created_at / updated_at
        }
        val json = com.nekobot.app.ServiceContainer.gson.toJsonTree(payload)
        if (isNew) {
            launchResult(
                block = { unified.createCharacter(json) },
                onSuccess = {
                    liveDraft.commit(it.id)
                    portrait.value = portraitToSave
                    _generatedPortrait.value = null
                    onSuccess()
                }
            )
        } else {
            val id = _character.value?.id ?: return
            launchResult(
                block = {
                    val result = unified.updateCharacter(id, json)
                    if (result is Resource.Success && examplesVisible.value && examplePairs.value != savedExamplePairs) examplesSessionId?.let {
                        ServiceContainer.localRepository.saveCompanionExamples(it, examplePairs.value)
                        savedExamplePairs = examplePairs.value
                    }
                    result
                },
                onSuccess = {
                    liveDraft.commit(it.id)
                    portrait.value = portraitToSave
                    _generatedPortrait.value = null
                    onSuccess()
                }
            )
        }
    }

    /** 过滤空白备用开场白，并同步裁剪对应 profile 保持下标对齐。 */
    private fun cleanAlternateEntries(): Pair<List<String>, List<GreetingProfile>> {
        val raw = alternateGreetings.value
        val profiles = greetingProfiles.value
        val texts = mutableListOf<String>()
        val cleanedProfiles = mutableListOf(profiles.getOrElse(0) { GreetingProfile() })
        raw.forEachIndexed { idx, text ->
            val trimmed = text.trim()
            if (trimmed.isNotBlank()) {
                texts.add(trimmed)
                cleanedProfiles.add(profiles.getOrElse(idx + 1) { GreetingProfile() })
            }
        }
        return texts to cleanedProfiles
    }

    private fun currentStateWithGreetings(): com.google.gson.JsonObject {
        val base = if (companionRole.value == true) {
            originalInitialState?.deepCopy()
        } else {
            com.google.gson.JsonObject().apply {
                addProperty("affection", affection.value)
                addProperty("trust", trust.value)
                addProperty("familiarity", familiarity.value)
                addProperty("dependency", dependency.value)
                addProperty("security", security.value)
                addProperty("jealousy", jealousy.value)
                addProperty("mood", mood.value.trim())
            }
        }
        return GreetingProfileCodec.mergeIntoState(base, cleanAlternateEntries().second)
    }

    /** 编辑页当前未保存字段组成的草稿角色卡（供试聊与导出直接使用）。 */
    fun currentDraftPreset(): CharacterPreset {
        val (cleanAlternates, _) = cleanAlternateEntries()
        return (_character.value ?: CharacterPreset()).copy(
            name = name.value.trim(),
            description = description.value,
            avatar = avatar.value.trim(),
            portrait = (generatedPortrait.value ?: portrait.value).trim(),
            basicInfo = basicInfo.value,
            personality = personality.value,
            firstMessage = firstMessage.value,
            alternateGreetings = cleanAlternates,
            scenario = scenario.value,
            exampleDialogues = dialogExamples.value,
            responseFormat = responseFormat.value,
            rules = rulesText.value.lines().map { it.trim() }.filter { it.isNotEmpty() },
            tags = tagsText.value.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            state = currentStateWithGreetings(),
            systemPrompt = systemPrompt.value
        )
    }

    fun updateGreetingProfile(index: Int, profile: GreetingProfile) {
        val current = greetingProfiles.value.toMutableList()
        while (current.size <= index) current.add(GreetingProfile())
        current[index] = profile
        greetingProfiles.value = current
    }

    fun updateAlternateGreeting(index: Int, text: String) {
        if (index !in alternateGreetings.value.indices) return
        alternateGreetings.value = alternateGreetings.value.toMutableList().also { it[index] = text }
    }

    fun addAlternateGreeting() {
        alternateGreetings.value = alternateGreetings.value + ""
        greetingProfiles.value = greetingProfiles.value + GreetingProfile()
    }

    fun removeAlternateGreeting(index: Int) {
        if (index !in alternateGreetings.value.indices) return
        alternateGreetings.value = alternateGreetings.value.toMutableList().also { it.removeAt(index) }
        greetingProfiles.value = greetingProfiles.value.toMutableList().also {
            val profileIndex = index + 1
            if (profileIndex < it.size) it.removeAt(profileIndex)
        }
    }

    /** 当前角色卡六维初始值，用于开场白关系覆盖预填。 */
    fun initialRelationshipDefaults(): Map<String, Int> = mapOf(
        "affection" to affection.value,
        "trust" to trust.value,
        "familiarity" to familiarity.value,
        "dependency" to dependency.value,
        "security" to security.value,
        "jealousy" to jealousy.value
    )

    private var _trialChatController: CharacterTrialChatController? = null
    val trialChatController: CharacterTrialChatController
        get() = _trialChatController ?: CharacterTrialChatController(viewModelScope, ::currentDraftPreset, unified)
            .also { _trialChatController = it }

    override fun onCleared() {
        liveDraft.dispose()
        _trialChatController?.stop()
        super.onCleared()
    }

    /** 用户手动修改立绘时，以用户选择的结果为准。 */
    fun updatePortrait(value: String) {
        portrait.value = value
        _generatedPortrait.value = null
    }

    /** 调用 AI 翻译角色卡并回填编辑字段，翻译结果由用户点击保存后持久化。 */
    fun translate(targetLanguage: String) {
        if (isNew) return
        val source = (_character.value ?: CharacterPreset()).copy(
            name = name.value,
            description = description.value,
            avatar = avatar.value,
            portrait = portrait.value,
            basicInfo = basicInfo.value,
            personality = personality.value,
            firstMessage = firstMessage.value,
            scenario = scenario.value,
            exampleDialogues = dialogExamples.value,
            responseFormat = responseFormat.value,
            rules = rulesText.value.lines().map { it.trim() }.filter { it.isNotEmpty() },
            tags = tagsText.value.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            state = if (companionRole.value == true) originalInitialState else com.google.gson.JsonObject().apply {
                addProperty("affection", affection.value)
                addProperty("trust", trust.value)
                addProperty("familiarity", familiarity.value)
                addProperty("dependency", dependency.value)
                addProperty("security", security.value)
                addProperty("jealousy", jealousy.value)
                addProperty("mood", mood.value)
            },
            systemPrompt = systemPrompt.value
        )
        launchResult(
            block = { unified.aiTranslateCharacter(source, targetLanguage) },
            onSuccess = { translated ->
                _character.value = translated
                name.value = translated.name.orEmpty()
                description.value = translated.description.orEmpty()
                basicInfo.value = translated.basicInfo.orEmpty()
                personality.value = translated.personality.orEmpty()
                firstMessage.value = translated.firstMessage.orEmpty()
                scenario.value = translated.scenario.orEmpty()
                dialogExamples.value = translated.exampleDialogues.orEmpty()
                responseFormat.value = translated.responseFormat.orEmpty()
                rulesText.value = translated.rules.orEmpty().joinToString("\n")
                tagsText.value = translated.tags.orEmpty().joinToString(", ")
                systemPrompt.value = translated.systemPrompt.orEmpty()
                showToast(string(R.string.character_translate_success))
            }
        )
    }

    /** 删除当前角色 */
    fun delete(approval:CharacterDeleteApproval, onSuccess: () -> Unit) {
        val id = _character.value?.id ?: return
        launchResult(
            block = { unified.deleteCharacter(id,approval) },
            onSuccess = { onSuccess() }
        )
    }

    /**
     * AI 生成立绘：远程模式提交异步任务并轮询直到完成；本地模式同步生成直接返回结果。
     * 成功后将 URL 写入 portrait 字段。需先填写角色名。
     */
    fun generatePortraitAI() {
        val characterName = name.value.trim()
        if (characterName.isBlank()) {
            showToast(string(R.string.character_name_empty))
            return
        }
        launchResult(
            block = {
                unified.generatePortrait(
                    characterName = characterName,
                    description = description.value.trim(),
                    basicInfo = basicInfo.value.trim(),
                    personality = personality.value.trim()
                )
            },
            onSuccess = { result ->
                val obj = result?.takeIf { it.isJsonObject }?.asJsonObject
                val success = obj?.get("success")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                if (!success) {
                    val needConfig = obj?.get("need_config")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                    val error = obj?.get("error")?.takeIf { !it.isJsonNull }?.asString
                    showToast(if (needConfig) string(R.string.character_portrait_no_model) else (error ?: string(R.string.character_portrait_generate_failed)))
                    return@launchResult
                }
                // 本地模式：同步生成直接返回 completed + portrait_url，无需轮询
                val status = obj?.get("status")?.takeIf { !it.isJsonNull }?.asString
                val portraitUrl = obj?.get("portrait_url")?.takeIf { !it.isJsonNull }?.asString
                if (status == "completed" && !portraitUrl.isNullOrBlank()) {
                    applyGeneratedPortrait(portraitUrl)
                    return@launchResult
                }
                // 远程模式：取 task_id 进入轮询
                val taskId = obj?.get("task_id")?.takeIf { !it.isJsonNull }?.asString
                if (taskId.isNullOrBlank()) {
                    showToast(string(R.string.character_portrait_submit_failed))
                    return@launchResult
                }
                showToast(string(R.string.character_portrait_generating))
                pollPortraitTask(taskId)
            }
        )
    }

    /** 保留 AI 生成结果供预览，保存角色卡时才会替换当前立绘。 */
    private fun applyGeneratedPortrait(portraitUrl: String) {
        _generatedPortrait.value = portraitUrl
        showToast(string(R.string.character_portrait_save_manually))
    }

    /** 轮询 AI 立绘生成任务状态，完成或失败时结束。 */
    private fun pollPortraitTask(taskId: String) {
        viewModelScope.launch {
            setLoading(true)
            try {
                var attempts = 0
                val maxAttempts = 60  // 最多轮询 60 次（约 2 分钟）
                var resultUrl: String? = null
                while (attempts < maxAttempts) {
                    delay(2000)
                    when (val res = unified.getPortraitGenerationStatus(taskId)) {
                        is Resource.Success -> {
                            val obj = res.data?.takeIf { it.isJsonObject }?.asJsonObject
                            when (obj?.get("status")?.takeIf { !it.isJsonNull }?.asString) {
                                "completed" -> {
                                    resultUrl = obj?.get("portrait_url")?.takeIf { !it.isJsonNull }?.asString
                                    if (!resultUrl.isNullOrBlank()) break
                                }
                                "failed" -> {
                                    val error = obj?.get("error")?.takeIf { !it.isJsonNull }?.asString ?: string(R.string.character_portrait_generate_failed)
                                    throw Exception(error)
                                }
                            }
                        }
                        is Resource.Error -> throw Exception(res.message)
                        else -> {}
                    }
                    attempts++
                }
                if (!resultUrl.isNullOrBlank()) {
                    applyGeneratedPortrait(resultUrl)
                } else {
                    showToast(string(R.string.character_portrait_timeout))
                }
            } catch (e: Exception) {
                showToast(e.message ?: string(R.string.character_portrait_generate_failed))
            } finally {
                setLoading(false)
            }
        }
    }
}

/**
 * 角色详情/编辑页：可编辑角色各字段，保存或删除。
 * characterId == "new" 表示新建模式。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterDetailScreen(
    characterId: String,
    onBack: () -> Unit
) {
    val textResources = LocalResources.current
    // 用工厂传入 characterId，key 区分不同角色实例
    val vm: CharacterViewModel = viewModel(
        key = "char_$characterId",
        factory = viewModelFactory { initializer { CharacterViewModel(characterId) } }
    )
    val loading by vm.loading.collectAsStateWithLifecycle()
    val companionRole by vm.companionRole.collectAsStateWithLifecycle()
    val name by vm.name.collectAsStateWithLifecycle()
    val description by vm.description.collectAsStateWithLifecycle()
    val avatar by vm.avatar.collectAsStateWithLifecycle()
    val portrait by vm.portrait.collectAsStateWithLifecycle()
    val generatedPortrait by vm.generatedPortrait.collectAsStateWithLifecycle()
    val basicInfo by vm.basicInfo.collectAsStateWithLifecycle()
    val personality by vm.personality.collectAsStateWithLifecycle()
    val firstMessage by vm.firstMessage.collectAsStateWithLifecycle()
    val alternateGreetings by vm.alternateGreetings.collectAsStateWithLifecycle()
    val greetingProfiles by vm.greetingProfiles.collectAsStateWithLifecycle()
    val scenario by vm.scenario.collectAsStateWithLifecycle()
    val dialogExamples by vm.dialogExamples.collectAsStateWithLifecycle()
    val examplePairs by vm.examplePairs.collectAsStateWithLifecycle()
    val examplesState by vm.examplesState.collectAsStateWithLifecycle()
    val examplesVisible by vm.examplesVisible.collectAsStateWithLifecycle()
    val responseFormat by vm.responseFormat.collectAsStateWithLifecycle()
    val rulesText by vm.rulesText.collectAsStateWithLifecycle()
    val systemPrompt by vm.systemPrompt.collectAsStateWithLifecycle()
    val tagsText by vm.tagsText.collectAsStateWithLifecycle()
    val affection by vm.affection.collectAsStateWithLifecycle()
    val trust by vm.trust.collectAsStateWithLifecycle()
    val familiarity by vm.familiarity.collectAsStateWithLifecycle()
    val dependency by vm.dependency.collectAsStateWithLifecycle()
    val security by vm.security.collectAsStateWithLifecycle()
    val jealousy by vm.jealousy.collectAsStateWithLifecycle()
    val mood by vm.mood.collectAsStateWithLifecycle()

    var showDeleteDialog by remember { mutableStateOf(false) }
    var showTranslateDialog by remember { mutableStateOf(false) }
    var selectedLanguage by remember { mutableStateOf("en") }

    val isNew = characterId == "new"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 订阅全局 appMode Flow，模式切换时自动刷新
    val appMode by ServiceContainer.appModeFlow.collectAsStateWithLifecycle()
    val isLocalMode = appMode == AppMode.LOCAL
    var modelQueueOpen by androidx.compose.runtime.saveable.rememberSaveable(characterId) { mutableStateOf(false) }
    var trialChatOpen by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf<CharacterExportFormat?>(null) }
    fun writeExportResult(uri: Uri?, format: CharacterExportFormat?) {
        pendingExportFormat = null
        if (uri == null || format == null) return
        scope.launch {
            exporting = true
            try {
                val bytes = buildCharacterExportBytes(context, vm.currentDraftPreset(), format)
                val ok = writeCharacterExportToUri(context, uri, bytes)
                vm.showToast(
                    context.getString(if (ok) R.string.character_export_success else R.string.character_export_failed)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                vm.showToast(context.getString(R.string.character_export_failed))
            } finally {
                exporting = false
            }
        }
    }
    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> writeExportResult(uri, pendingExportFormat) }
    val pngExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri -> writeExportResult(uri, pendingExportFormat) }
    if (!isNew && isLocalMode && modelQueueOpen) {
        CharacterModelQueueScreen(characterId) { modelQueueOpen = false }
        return
    }
    val toast by vm.toast.collectAsStateWithLifecycle()
    var fullscreenPortrait by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    // 立绘图片文件选择器
    val portraitLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                vm.setLoading(true)
                try {
                    val path = withContext(Dispatchers.IO) { saveImageAndGetPath(context, uri, isLocalMode, "portrait") }
                    if (path != null) vm.updatePortrait(path)
                    else vm.showToast(if (isLocalMode) context.getString(R.string.character_image_load_failed) else context.getString(R.string.character_portrait_upload_failed))
                } finally {
                    vm.setLoading(false)
                }
            }
        }
    }
    // 头像图片文件选择器
    val avatarLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                vm.setLoading(true)
                try {
                    val path = withContext(Dispatchers.IO) { saveImageAndGetPath(context, uri, isLocalMode, "avatar") }
                    if (path != null) vm.avatar.value = path
                    else vm.showToast(if (isLocalMode) context.getString(R.string.character_image_load_failed) else context.getString(R.string.character_avatar_upload_failed))
                } finally {
                    vm.setLoading(false)
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isNew) stringResource(R.string.characters_new) else stringResource(R.string.character_edit_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    if (!isNew) {
                        IconButton(onClick = { showTranslateDialog = true }) {
                            Icon(
                                Icons.Filled.Language,
                                contentDescription = stringResource(R.string.character_translate),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = { vm.save(onBack) }, enabled = !loading && !vm.liveDraft.busy) {
                        Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.common_save), tint = MaterialTheme.colorScheme.primary)
                    }
                    if (!isNew) {
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CharacterArtwork(
                    avatar = avatar,
                    name = name,
                    portrait = generatedPortrait ?: portrait,
                    onAvatar = { avatarLauncher.launch(arrayOf("image/*")) },
                    onPortrait = { portraitLauncher.launch(arrayOf("image/*")) },
                    onGenerate = vm::generatePortraitAI,
                    onPreview = { fullscreenPortrait = it }
                )
                if (generatedPortrait != null) {
                    Text(stringResource(R.string.character_portrait_save_manually),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                CharacterLiveField(vm.liveDraft, enabled = !loading)
                LabeledField(label = stringResource(R.string.character_name_label), value = name, onValueChange = { vm.name.value = it }, singleLine = true)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (!isLocalMode) vm.showToast(context.getString(R.string.rp_feature_local_only))
                            else trialChatOpen = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.character_trial_chat))
                    }
                    OutlinedButton(
                        onClick = { showExportDialog = true },
                        enabled = !exporting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.common_export))
                    }
                }
                // 描述
                LabeledField(
                    label = stringResource(R.string.character_description_field), value = description, onValueChange = { vm.description.value = it },
                    singleLine = false
                )
                EditorSection(Icons.Filled.Image, stringResource(R.string.character_image_sources)) {
                    LabeledField(stringResource(R.string.character_avatar_icon_label), avatar, { vm.avatar.value = it }, true)
                    LabeledField(stringResource(R.string.character_portrait_path_label), portrait, vm::updatePortrait, true)
                }
                if (!isNew && isLocalMode) {
                    OutlinedButton(onClick = { modelQueueOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(textResources.getString(R.string.single_role_chat_models))
                    }
                }
                EditorSection(Icons.Filled.PersonOutline, stringResource(R.string.single_role_character_profile), initiallyOpen = true) {
                    // 基础信息（多行）
                    LabeledField(
                        label = stringResource(R.string.character_basic_info_label),
                        value = basicInfo,
                        onValueChange = { vm.basicInfo.value = it },
                        singleLine = false
                    )
                    // 人格设定
                    LabeledField(
                        label = stringResource(R.string.character_personality), value = personality, onValueChange = { vm.personality.value = it },
                        singleLine = false
                    )
                    // 标签（逗号分隔）
                    LabeledField(
                        label = stringResource(R.string.character_tags_label), value = tagsText, onValueChange = { vm.tagsText.value = it },
                        singleLine = true
                    )
                }
                EditorSection(Icons.Filled.ChatBubbleOutline, stringResource(R.string.character_dialog_settings)) {
                    // 首条消息
                    LabeledField(
                        label = stringResource(R.string.character_first_message_label),
                        value = firstMessage, onValueChange = { vm.firstMessage.value = it },
                        singleLine = false
                    )
                    // 主开场白与备用开场白绑定配置
                    val defaultRelationship = vm.initialRelationshipDefaults()
                    GreetingProfileBindingEditor(
                        headerTitle = stringResource(R.string.greeting_primary_binding),
                        profile = greetingProfiles.getOrElse(0) { GreetingProfile() },
                        defaultRelationship = defaultRelationship,
                        onProfileChange = { vm.updateGreetingProfile(0, it) }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.greeting_alternates),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { vm.addAlternateGreeting() }) {
                                Text(stringResource(R.string.greeting_add))
                            }
                        }
                        alternateGreetings.forEachIndexed { index, altText ->
                            key("alt_$index") {
                                AlternateGreetingEditor(
                                    index = index,
                                    text = altText,
                                    profile = greetingProfiles.getOrElse(index + 1) { GreetingProfile() },
                                    defaultRelationship = defaultRelationship,
                                    onTextChange = { vm.updateAlternateGreeting(index, it) },
                                    onProfileChange = { vm.updateGreetingProfile(index + 1, it) },
                                    onDelete = { vm.removeAlternateGreeting(index) }
                                )
                            }
                        }
                    }
                    // 场景
                    LabeledField(
                        label = stringResource(R.string.character_scenario), value = scenario, onValueChange = { vm.scenario.value = it },
                        singleLine = false
                    )
                    // 单会话示例独立保存，普通角色保留原有自由文本。
                    if (companionRole == true) {
                        if (examplesVisible) com.nekobot.app.ui.screens.chat.CompanionExamplesEditor(name, examplePairs, examplesState) { vm.examplePairs.value = it }
                    } else LabeledField(
                        label = stringResource(R.string.character_dialog_examples_label),
                        value = dialogExamples, onValueChange = { vm.dialogExamples.value = it },
                        singleLine = false
                    )
                    // 回复格式
                    LabeledField(
                        label = stringResource(R.string.character_response_format_label),
                        value = responseFormat, onValueChange = { vm.responseFormat.value = it },
                        singleLine = false
                    )
                    // 规则（每行一条）
                    LabeledField(
                        label = stringResource(R.string.character_rules_label), value = rulesText, onValueChange = { vm.rulesText.value = it },
                        singleLine = false
                    )
                    // 系统提示词（只读展示，后端自动生成）
                    if (systemPrompt.isNotBlank()) {
                        LabeledField(
                            label = stringResource(R.string.character_system_prompt_label),
                            value = systemPrompt,
                            onValueChange = { vm.systemPrompt.value = it },
                            singleLine = false
                        )
                    }
                }
                if (companionRole == false) {
                    EditorSection(Icons.Filled.FavoriteBorder, stringResource(R.string.character_initial_state)) {
                        DimSlider(label = stringResource(R.string.character_dim_affection), value = affection, onValueChange = { vm.affection.value = it })
                        DimSlider(label = stringResource(R.string.character_dim_trust), value = trust, onValueChange = { vm.trust.value = it })
                        DimSlider(label = stringResource(R.string.character_dim_familiarity), value = familiarity, onValueChange = { vm.familiarity.value = it })
                        DimSlider(label = stringResource(R.string.character_dim_dependency), value = dependency, onValueChange = { vm.dependency.value = it })
                        DimSlider(label = stringResource(R.string.character_dim_security), value = security, onValueChange = { vm.security.value = it })
                        DimSlider(label = stringResource(R.string.character_dim_jealousy), value = jealousy, onValueChange = { vm.jealousy.value = it })
                        // 初始心情
                        LabeledField(
                            label = stringResource(R.string.character_initial_mood_label),
                            value = mood,
                            onValueChange = { vm.mood.value = it },
                            singleLine = true
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            LoadingOverlay(visible = loading)
        }
    }

    // 删除确认弹窗
    if (showDeleteDialog) {
        CharacterDeletion(characterId,onCancel={ showDeleteDialog=false }) { approval ->
            showDeleteDialog=false
            vm.delete(approval,onBack)
        }
    }

    if (showTranslateDialog) {
        val languages = listOf(
            "zh" to stringResource(R.string.character_translate_language_zh),
            "zh-TW" to stringResource(R.string.character_translate_language_zh_tw),
            "en" to stringResource(R.string.character_translate_language_en),
            "ja" to stringResource(R.string.character_translate_language_ja),
            "ko" to stringResource(R.string.character_translate_language_ko)
        )
        AlertDialog(
            onDismissRequest = { showTranslateDialog = false },
            title = { Text(stringResource(R.string.character_translate_target_language)) },
            text = {
                Column {
                    languages.forEach { (code, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedLanguage = code },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedLanguage == code,
                                onClick = { selectedLanguage = code }
                            )
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showTranslateDialog = false
                    vm.translate(selectedLanguage)
                }) {
                    Text(stringResource(R.string.character_translate_start))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTranslateDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // 全屏立绘查看
    val fsUrl = fullscreenPortrait
    if (fsUrl != null) {
        FullscreenPortraitDialog(url = fsUrl, onDismiss = { fullscreenPortrait = null })
    }

    if (trialChatOpen) {
        CharacterTrialChatDialog(
            controller = vm.trialChatController,
            characterName = name,
            onDismiss = { trialChatOpen = false }
        )
    }

    if (showExportDialog) {
        CharacterExportDialog(
            exporting = exporting,
            onDismiss = { if (!exporting) showExportDialog = false },
            onConfirm = { format ->
                showExportDialog = false
                pendingExportFormat = format
                val fileName = format.suggestedFileName(name)
                if (format.mimeType == "image/png") pngExportLauncher.launch(fileName)
                else jsonExportLauncher.launch(fileName)
            }
        )
    }
}

/** 六维滑块：标签 + 数值 + 滑块（0-100） */
@Composable
private fun DimSlider(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = 0f..100f,
            steps = 99,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 备用开场白条目：折叠显示标题或序号，展开编辑内容与初始绑定。 */
@Composable
private fun AlternateGreetingEditor(
    index: Int,
    text: String,
    profile: GreetingProfile,
    defaultRelationship: Map<String, Int>,
    onTextChange: (String) -> Unit,
    onProfileChange: (GreetingProfile) -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = profile.title.ifBlank { stringResource(R.string.greeting_alt_label, index + 1) },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.common_delete),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LabeledField(
                    label = stringResource(R.string.greeting_content),
                    value = text,
                    onValueChange = onTextChange,
                    singleLine = false
                )
                GreetingProfileBindingEditor(
                    headerTitle = stringResource(R.string.greeting_binding),
                    profile = profile,
                    defaultRelationship = defaultRelationship,
                    onProfileChange = onProfileChange
                )
            }
        }
    }
}

/** 单条开场白的可选初始绑定：标题、场景（地点/时间/天气）与六维关系覆盖。 */
@Composable
private fun GreetingProfileBindingEditor(
    headerTitle: String,
    profile: GreetingProfile,
    defaultRelationship: Map<String, Int>,
    onProfileChange: (GreetingProfile) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        if (open) {
            Column(
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LabeledField(
                    label = stringResource(R.string.greeting_title_label),
                    value = profile.title,
                    onValueChange = { onProfileChange(profile.copy(title = it)) },
                    singleLine = true
                )
                listOf(
                    "location" to R.string.scene_location,
                    "time" to R.string.scene_time,
                    "weather" to R.string.scene_weather
                ).forEach { (key, resId) ->
                    LabeledField(
                        label = stringResource(resId),
                        value = profile.scene[key].orEmpty(),
                        onValueChange = { value ->
                            val nextScene = profile.scene.toMutableMap().apply {
                                if (value.isBlank()) remove(key) else put(key, value)
                            }
                            onProfileChange(profile.copy(scene = nextScene))
                        },
                        singleLine = true
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.greeting_rel_custom),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = profile.relationship.isNotEmpty(),
                        onCheckedChange = { checked ->
                            onProfileChange(
                                profile.copy(relationship = if (checked) defaultRelationship else emptyMap())
                            )
                        }
                    )
                }
                if (profile.relationship.isNotEmpty()) {
                    listOf(
                        "affection" to R.string.character_dim_affection,
                        "trust" to R.string.character_dim_trust,
                        "familiarity" to R.string.character_dim_familiarity,
                        "dependency" to R.string.character_dim_dependency,
                        "security" to R.string.character_dim_security,
                        "jealousy" to R.string.character_dim_jealousy
                    ).forEach { (key, resId) ->
                        DimSlider(
                            label = stringResource(resId),
                            value = profile.relationship[key] ?: defaultRelationship[key] ?: 50,
                            onValueChange = { value ->
                                onProfileChange(profile.copy(relationship = profile.relationship + (key to value)))
                            }
                        )
                    }
                }
            }
        }
    }
}

/** 带标签的输入框：支持单行/多行 */
@Composable
private fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            maxLines = if (singleLine) 1 else 8,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
            ),
            keyboardOptions = if (singleLine) KeyboardOptions(keyboardType = KeyboardType.Text) else KeyboardOptions.Default
        )
    }
}

/**
 * 把 Uri 图片保存到本地（本地模式）或上传到服务器（远程模式）。
 * - 本地模式：保存到 filesDir/portraits，返回 file:// URI 字符串
 * - 远程模式：上传至 /api/personality/portrait，返回服务器相对 URL 字符串
 *   （保存时 portrait/avatar 字段直接存 URL，由后端静态服务提供图片）
 */
private suspend fun saveImageAndGetPath(
    context: Context,
    uri: Uri,
    isLocalMode: Boolean,
    prefix: String
): String? {
    return try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val ext = guessImageExt(context, uri, bytes)
        if (isLocalMode) {
            // 本地模式：保存到 filesDir/portraits，返回 file:// URI
            val dir = File(context.filesDir, "portraits")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "${prefix}_${UUID.randomUUID().toString().take(16)}.$ext")
            file.writeBytes(bytes)
            android.net.Uri.fromFile(file).toString()
        } else {
            // 远程模式：上传到服务器，返回 URL 字符串
            val fileName = "${prefix}_${UUID.randomUUID().toString().take(16)}.$ext"
            val mime = context.contentResolver.getType(uri) ?: "image/$ext"
            val mediaType = mime.toMediaTypeOrNull() ?: "image/png".toMediaTypeOrNull()
            val body = bytes.toRequestBody(mediaType)
            val part = okhttp3.MultipartBody.Part.createFormData("file", fileName, body)
            when (val res = com.nekobot.app.ServiceContainer.unified.uploadPortrait(part)) {
                is com.nekobot.app.data.repository.Resource.Success -> res.data
                is com.nekobot.app.data.repository.Resource.Error -> {
                    android.util.Log.e("CharacterDetail", "立绘上传失败: ${res.message}")
                    null
                }
                is com.nekobot.app.data.repository.Resource.Loading -> null
            }
        }
    } catch (e: Exception) {
        android.util.Log.e("CharacterDetail", "saveImageAndGetPath error", e)
        null
    }
}

/** 从 Uri、文件名和文件头推断图片扩展名，避免 WebP 被内容提供商误报成 png。 */
private fun guessImageExt(context: Context, uri: Uri, bytes: ByteArray): String {
    val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
    val displayName = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull().orEmpty().lowercase()
    val nameExt = displayName.substringAfterLast('.', "").trim()
    val isWebpHeader = bytes.size >= 12 &&
        String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
        String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
    return when {
        mime.contains("webp") || nameExt == "webp" || isWebpHeader -> "webp"
        mime.contains("png") || nameExt == "png" -> "png"
        mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
        mime.contains("gif") -> "gif"
        nameExt == "jpg" || nameExt == "jpeg" -> "jpg"
        nameExt == "gif" -> "gif"
        else -> "png"
    }
}

/** 把相对路径图片地址拼成完整 URL（兼容本地 file: 路径） */
private fun resolveImageUrl(path: String): String {
    if (path.startsWith("file:") || path.startsWith("content://")) return path
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    val base = ServiceContainer.network.baseUrl().trimEnd('/')
    return base + "/" + path.trimStart('/')
}

@Composable
private fun EditorSection(
    icon: ImageVector,
    title: String,
    initiallyOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val state = stringResource(if (open) R.string.common_collapse else R.string.common_expand)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = state) { open = !open }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        if (open) Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content
        )
    }
}

@Composable
private fun CharacterArtwork(
    avatar: String,
    name: String,
    portrait: String,
    onAvatar: () -> Unit,
    onPortrait: () -> Unit,
    onGenerate: () -> Unit,
    onPreview: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val url = remember(portrait) { portrait.takeIf { it.isNotBlank() }?.let(::resolveImageUrl) }
    val avatarLabel = stringResource(R.string.character_avatar)
    val portraitLabel = stringResource(R.string.character_portrait)
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.secondaryContainer)))
                .clickable(role = Role.Button) { if (url == null) onPortrait() else onPreview(url) },
            contentAlignment = Alignment.Center
        ) {
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = stringResource(R.string.character_portrait_preview_cd),
                    contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(0f, -0.65f),
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.AddAPhoto, null, Modifier.size(30.dp), tint = colors.onPrimaryContainer)
                    Spacer(Modifier.height(6.dp))
                    Text(portraitLabel, style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 132.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.size(80.dp).clip(CircleShape).background(colors.surface)
                .border(3.dp, colors.background, CircleShape)
                .clickable(role = Role.Button, onClickLabel = avatarLabel, onClick = onAvatar),
                contentAlignment = Alignment.Center) {
                if (name.isBlank() && avatar.isBlank()) {
                    Icon(Icons.Filled.PersonOutline, avatarLabel, Modifier.size(36.dp), tint = colors.primary)
                } else {
                    CharacterAvatarPhoto(avatar, null, name.ifBlank { avatarLabel }, Modifier.fillMaxSize())
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.primary).padding(3.dp),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.AddAPhoto, null, Modifier.size(14.dp), tint = colors.onPrimary)
                }
            }
            Spacer(Modifier.weight(1f))
            if (url != null) {
                IconButton(onClick = onPortrait, modifier = Modifier.background(colors.surface, CircleShape)) {
                    Icon(Icons.Filled.AddAPhoto, portraitLabel, tint = colors.primary)
                }
            }
            IconButton(onClick = onGenerate, modifier = Modifier.background(colors.surface, CircleShape)) {
                Icon(Icons.Filled.AutoAwesome, stringResource(R.string.character_ai_generate_portrait), tint = colors.primary)
            }
        }
    }
}

/**
 * 全屏立绘查看：支持双指缩放与拖动，单击或点击关闭按钮退出。
 */
@Composable
private fun FullscreenPortraitDialog(url: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
        ) {
            var scale by remember { mutableStateOf(1f) }
            var offsetX by remember { mutableStateOf(0f) }
            var offsetY by remember { mutableStateOf(0f) }
            AsyncImage(
                model = url,
                contentDescription = stringResource(R.string.character_portrait_large),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(0.5f, 5f)
                            offsetX += pan.x
                            offsetY += pan.y
                        }
                    }
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
                    .clickable { onDismiss() }
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { onDismiss() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.common_close),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
