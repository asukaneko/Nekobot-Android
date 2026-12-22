package app.lianxu.independent

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.UUID
import kotlinx.coroutines.launch

private val ConfigBackground:Color @Composable get()=Chrome
private val ConfigInk:Color @Composable get()=Ink
private val ConfigMuted:Color @Composable get()=Muted
private val ConfigGreen:Color @Composable get()=GreenText
/** 已连接的成功状态：沿用聊天发送与回想回执已验证可读的柔和绿，按明暗主题分别取值，不改全局棕色。 */
internal val ConfigSuccess:Color @Composable get()=if(Paper.luminance()<.5f)Color(0xFFAFC9B5) else Color(0xFF4E7058)
private val ConfigLine:Color @Composable get()=Line
private val ConfigErrorColor:Color @Composable get()=MaterialTheme.colorScheme.error
internal fun providerName(p:ProviderPreset)=p.label.substringBefore(" · ")
private fun regionName(p:ProviderPreset)=p.label.substringAfter(" · ","")
private fun thinkingTrackLabel(mode:ThinkingMode)=when(mode){
    ThinkingMode.DEFAULT->"默认"
    ThinkingMode.OFF->"关闭"
    ThinkingMode.ON->"开启"
    else->mode.label
}
private val chatPurposeLabels = listOf(
    ModelPurpose.CHAT to "聊天",
    ModelPurpose.MEMORY to "记忆",
    ModelPurpose.REVIEW to "回顾",
    ModelPurpose.RESEARCH to "查资料",
    ModelPurpose.AUX_VISION to "看图"
)

@Composable fun ModelConfigScreen(
    onBack:()->Unit,
    state:ModelConfigState=viewModel(),
    saveForPurpose:ModelPurpose?=null,
    initialEditConfigId:String?=null,
    initialTab:Int=0,
    voiceGuideNotice:String?=null,
    initialPurpose:ModelPurpose?=null,
    returnToChatOnDone:Boolean=false,
    startAtPurposes:Boolean=false,
    onInitialHandled:()->Unit={},
) {
    LaunchedEffect(state.vaultVersion){state.refresh()}
    val catalogRevision=state.catalogVersion
    // The purposes page has no draft. Editor/provider routes need their transient configuration.
    var screen by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<String, String>(
        save = { if (it == "purposes") it else "overview" }, restore = { it }
    )) { mutableStateOf(if(startAtPurposes)"purposes" else "overview") }
    var openedDirectlyToEdit by remember {mutableStateOf(false)}
    var directPurposes by rememberSaveable {mutableStateOf(false)}
    SideEffect { ProcessDiagnostics.view(when(screen) {
        "purposes" -> "models-purposes"; "edit" -> "model-editor"; "providers" -> "model-providers"; "voice-studio" -> "voice-studio"; else -> "models"
    }) }
    val tabs=rememberPageTabs(4,initialTab)
    val servicesScroll=rememberLazyListState()
    val purposesScroll=rememberLazyListState()
    val voiceScroll=rememberLazyListState()
    val imageScroll=rememberLazyListState()
    var imageNotice by remember{mutableStateOf(false)}
    var embeddingEditor by remember {mutableStateOf(false)}
    var allProviders by remember {mutableStateOf(false)}
    var regionGroup by remember {mutableStateOf<ProviderGroup?>(null)}
    var showUnknownModels by remember {mutableStateOf(false)}
    var providerReturn by remember {mutableStateOf("overview")}
    var original by remember {mutableStateOf<ModelConfig?>(null)}
    var originalRevision by remember {mutableStateOf<String?>(null)}
    var draftId by remember {mutableStateOf(UUID.randomUUID().toString())}
    var name by remember {mutableStateOf("")};var provider by remember {mutableStateOf("silicon-cn")}
    var base by remember {mutableStateOf("")};var model by remember {mutableStateOf("")}
    var key by remember {mutableStateOf("")};var reveal by remember {mutableStateOf(false)}
    var prefilledKey by remember {mutableStateOf("")}
    var keyRetainAllowed by remember {mutableStateOf(true)}
    var budgets by remember {mutableStateOf(ModelBudgetDraft())}
    var thinkingMode by remember {mutableStateOf(ThinkingMode.DEFAULT)}
    var streamReplies by remember { mutableStateOf(true) }
    var thinkingCustom by remember {mutableStateOf("")}
    var thinkingPair by remember { mutableStateOf<ThinkingPair?>(ThinkingPair()) }
    fun loadThinking(raw: String) {
        thinkingCustom = raw
        thinkingPair = ThinkingPair.from(raw)
    }
    fun draft():ModelConfig{
        val raw=ModelConfig(draftId,name.trim(),provider,base.trim().trimEnd('/'),model.trim(),ContextSize.parse(budgets.context)?:0,budgets.chat.toIntOrNull()?:0,budgets.memory.toIntOrNull()?:-1,thinkingMode.key,thinkingCustom.trim(),streamReplies,stickerTextOnly=false,embedding=embeddingEditor)
        return state.bindCatalog(raw)
    }
    fun customIssue(): String? {
        val fields = thinkingPair
        if (thinkingCustom.length > 4000) return "推理参数最多 4000 字。"
        if (fields != null && fields.encode() == null) return "请填完整的字段名和值。多项或嵌套参数可在 JSON 中填写。"
        val protocol=ChatWireProtocol.of(state.bindCatalog(draft()))
        return ThinkingFields.customError(thinkingCustom, protocol==ChatWireProtocol.ANTHROPIC_MESSAGES, protocol==ChatWireProtocol.OPENAI_RESPONSES)
    }
    fun ModelBudgetDraft.withShortContext() = copy(context = ContextSize.label(context))
    var moreOpen by remember { mutableStateOf(false) }
    fun enteredKey()=if(key==prefilledKey)"" else key
    fun resetThinking(){thinkingMode=ThinkingMode.DEFAULT}
    val keyDraft=remember {ModelKeyDraft()}
    val editorScope=rememberCoroutineScope()
    var query by remember {mutableStateOf("")};var advanced by remember {mutableStateOf(false)}
    var modelQuery by remember {mutableStateOf("")}
    var deleting by remember {mutableStateOf<ModelConfig?>(null)}
    var duplicateToastId by remember { mutableStateOf<String?>(null) }
    val activity = LocalContext.current.hostActivity() ?: return
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    fun savedDraft():ModelConfig{
        val current=draft()
        val kept=if(current.thinkingCustom.isNotBlank())current else current.copy(thinkingMode=ThinkingFields.effectiveMode(current).key)
        return state.bindCatalog(kept)
    }
    fun back(){
        if(state.saving)return
        duplicateToastId = null
        moreOpen = false
        keyDraft.invalidate()
        state.clearResult()
        if(screen=="providers"){screen=providerReturn;return}
        if(screen=="purposes"){if(startAtPurposes||directPurposes)onBack() else screen="overview";return}
        key="";reveal=false
        if(screen=="edit"){
            val directReturn=returnToChatOnDone&&openedDirectlyToEdit
            openedDirectlyToEdit=false
            if(directReturn)onBack() else screen="overview"
        } else onBack()
    }
    fun add(embedding:Boolean=false){if(state.saving||saveForPurpose==ModelPurpose.CHAT&&embedding)return;ProcessDiagnostics.action(ProcessAction.ADD_MODEL);prefilledKey="";keyRetainAllowed=false;keyDraft.invalidate();embeddingEditor=embedding;original=null;originalRevision=null;streamReplies=true;draftId=UUID.randomUUID().toString();name="";key="";reveal=false;model="";budgets=ModelBudgetDraft().withShortContext();resetThinking();loadThinking("");query="";allProviders=false;providerReturn="overview";state.clearResult();screen="providers"}
    fun sharedWithOtherPurposes(id:String)=saveForPurpose==ModelPurpose.CHAT&&state.purposes.any{(purpose,value)->purpose!=ModelPurpose.CHAT&&value==id}
    fun edit(config:ModelConfig){if(config.id.isHostModel() || sharedWithOtherPurposes(config.id))return;ProcessDiagnostics.action(ProcessAction.EDIT_MODEL);prefilledKey="";keyRetainAllowed=true;embeddingEditor=ProviderCatalog.isEmbedding(config);original=config;streamReplies=config.streamReplies;originalRevision=state.configRevisions[config.id];draftId=config.id;name=config.name;provider=config.providerId;base=config.baseUrl;model=config.modelId;budgets=ModelBudgetDraft.existing(config).withShortContext();key="";reveal=false;advanced=false;thinkingMode=ThinkingFields.mode(config.thinkingMode);loadThinking(config.thinkingCustom);state.clearResult();screen="edit"
        moreOpen = false
        keyDraft.invalidate()
        val ticket=keyDraft.ticket()
        editorScope.launch {
            val saved=state.savedKey(config)
            if(keyDraft.accepts(ticket)&&keyRetainAllowed&&screen=="edit"&&original==config){prefilledKey=saved;key=saved}
        }
    }
    fun changed(){modelQuery="";state.clearResult()}
    fun chooseModel(id:String){if(model.trim()!=id.trim())resetThinking();model=id;budgets=budgets.forModel(provider,base,model,state.catalogEntry(provider,base,model)).withShortContext();changed()}
    fun changeBase(value: String) {
        val next = value.take(500)
        if (base.trim().trimEnd('/') != next.trim().trimEnd('/')) {
            resetThinking()
        }
        base = next
        budgets = budgets.forModel(provider, base, model, state.catalogEntry(provider, base, model))
        changed()
    }
    LaunchedEffect(state.loaded,initialEditConfigId,initialPurpose){
        if(!state.loaded||(initialEditConfigId==null&&initialPurpose==null))return@LaunchedEffect
        val targetId=initialEditConfigId?.takeIf{it.isNotBlank()}?:initialPurpose?.let{state.purposes[it]}
        val target=targetId?.let{id->state.configs.firstOrNull{it.id==id}}
        onInitialHandled()
        if(target!=null && !target.id.isHostModel()){
            openedDirectlyToEdit=true
            edit(target)
        } else if(initialPurpose==ModelPurpose.MEMORY) {
            directPurposes=returnToChatOnDone
            screen="purposes"
        }
    }
    val hostHadSecure = remember(activity) {
        activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    }
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP){reveal=false;duplicateToastId=null;moreOpen=false;state.clearResult()}}
        lifecycle.addObserver(observer)
        onDispose{keyDraft.invalidate();lifecycle.removeObserver(observer);state.clearResult();if(!hostHadSecure)activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)}
    }
    LaunchedEffect(screen) { if (screen != "edit") duplicateToastId = null }
    SideEffect{
        if(reveal || hostHadSecure) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    SoftPage(screen,{from,to->if(to=="overview" || from=="edit" && to=="providers")-1 else 1}){panel->
    if (panel == "voice-studio") {
        BreezeStudioScreen { screen = "overview" }
        return@SoftPage
    }
    BackHandler{back()}
    val preset=ProviderPresets.get(provider)
    Surface(Modifier.fillMaxSize(),color=ConfigBackground){Column {
        AppTopBar(
            title=when(screen){"purposes"->"模型用途";"providers"->if(embeddingEditor)"选择向量服务商" else "选择聊天服务商";"edit"->if(embeddingEditor)"向量模型配置" else if(original==null)"添加 ${providerName(preset)}" else "编辑配置";else->"大模型配置"},
            onBack={back()},backTag="config-back",enabled=!state.saving,
            extra={when(screen){
                "edit"->Row(verticalAlignment=Alignment.CenterVertically){
                    if(original!=null&&saveForPurpose==null)ModelMoreButton{moreOpen=true}
                    SaveAction(!state.busy&&!sharedWithOtherPurposes(draftId)&&customIssue()==null&&(embeddingEditor||ContextSize.parse(budgets.context)!=null)){ProcessDiagnostics.action(ProcessAction.SAVE_MODEL);reveal=false;if(saveForPurpose==ModelPurpose.CHAT)state.saveChatFromCreation(savedDraft(),enteredKey(),original,originalRevision,keyRetainAllowed){key="";screen="overview"}else state.save(savedDraft(),enteredKey(),if(embeddingEditor)ModelPurpose.EMBEDDING else null,original,originalRevision,keyRetainAllowed){key="";if(returnToChatOnDone&&openedDirectlyToEdit){openedDirectlyToEdit=false;onBack()}else screen="overview"}}
                }
                else->Spacer(Modifier.width(48.dp))
            }}
        )
        if(saveForPurpose==ModelPurpose.CHAT&&!embeddingEditor)Text("这里只设置全局聊天。其他用途正在使用的配置可直接选用，但不能在这里修改或删除；可另加全局聊天配置。",Modifier.padding(horizontal=UiSpace.page,vertical=8.dp).testTag("config-chat-context"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
        if(panel=="overview"){
            ModelOverviewPanel(
                saveForPurpose = saveForPurpose,
                tabs = tabs,
                purposesScroll = purposesScroll,
                servicesScroll = servicesScroll,
                voiceScroll = voiceScroll,
                imageScroll = imageScroll,
                state = state,
                voiceGuideNotice = voiceGuideNotice,
                onPurposes = { screen = "purposes" },
                onAdd = { add(it) },
                onEdit = { edit(it) },
                onVoiceStudio = { screen = "voice-studio" },
                onImageNotice = { imageNotice = true },
            )
        }else if(panel=="purposes"){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp)){
                if(state.status.isNotBlank())Notice(state.status,state.statusError)
                PurposeSelection(state, only = if (directPurposes) ModelPurpose.MEMORY else null)
            }
        }else if(panel=="providers"){
            OutlinedTextField(query,{query=it.take(80)},placeholder={Text("搜索服务商")},singleLine=true,leadingIcon={ControlIcon("search")},modifier=Modifier.fillMaxWidth().padding(horizontal=UiSpace.page,vertical=12.dp).testTag("provider-search"),shape=RoundedCornerShape(16.dp),colors=OutlinedTextFieldDefaults.colors(unfocusedContainerColor=Paper,focusedContainerColor=Paper,unfocusedBorderColor=Color.Transparent))
            val groups=ProviderCatalog.groups(embeddingEditor,query,allProviders)
            fun choose(p:ProviderPreset){
                if(providerReturn=="edit"&&provider==p.id){screen="edit";return}
                if(provider!=p.id){loadThinking("");keyRetainAllowed=false}
                val old=ProviderPresets.get(provider)
                if(original==null||name.isBlank()||name==providerName(old))name=providerName(p)+(if(embeddingEditor)" · 向量" else "")
                prefilledKey="";keyDraft.invalidate();provider=p.id;base=p.base;model="";budgets=budgets.forModel(provider,base,model,state.catalogEntry(provider,base,model)).withShortContext();key="";reveal=false;advanced=false;showUnknownModels=false;resetThinking();changed();screen="edit"
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=UiSpace.page),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper).testTag("provider-list").padding(vertical=4.dp)){
                    if(groups.isEmpty()){
                        Text("没有找到，可选择自定义兼容服务。",Modifier.padding(20.dp),style=MaterialTheme.typography.bodyMedium,color=ConfigMuted)
                        SoftTextButton({choose(ProviderPresets.get("custom"))},modifier=Modifier.heightIn(min=UiSpace.action)){Text("手动填写")}
                    }
                    groups.forEachIndexed{index,group->val p=group.regions.first()
                        Row(Modifier.fillMaxWidth().clickable{if(group.regions.size==1)choose(p) else regionGroup=group}.testTag("provider-${p.id}").padding(horizontal=18.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){
                            ProviderMark(p);Spacer(Modifier.width(14.dp));Column(Modifier.weight(1f)){Text(group.name,style=MaterialTheme.typography.titleSmall);val detail=if(ProviderCatalog.isManual(p))"手填地址与模型 ID" else group.regions.map{regionName(it)}.filter{it.isNotBlank()}.joinToString(" / ");if(detail.isNotBlank())Text(detail,style=MaterialTheme.typography.labelSmall,color=ConfigMuted,modifier=Modifier.padding(top=3.dp))}
                        }
                        if(index<groups.lastIndex)HorizontalDivider(Modifier.padding(start=72.dp,end=18.dp),color=ConfigLine)
                    }
                }
                if(!embeddingEditor&&!allProviders&&query.isBlank())Row(Modifier.fillMaxWidth().heightIn(min=UiSpace.action).clickable{allProviders=true}.testTag("providers-all"),verticalAlignment=Alignment.CenterVertically){Text("全部服务",style=MaterialTheme.typography.bodyMedium,color=ConfigGreen)}
                if(!embeddingEditor)Text("预设不代表已连接；请选择对应地域的密钥。",Modifier.padding(bottom=20.dp),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
            }
            regionGroup?.let{group->AlertDialog(onDismissRequest={regionGroup=null},title={Text("${group.name} · 选择地域")},text={Column{group.regions.forEach{p->SoftTextButton({regionGroup=null;choose(p)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("provider-region-${p.id}")){Text(regionName(p))}}}},confirmButton={SoftTextButton({regionGroup=null}){Text("取消")}})}
        }else{
            ModelEditorForm(toastId = duplicateToastId.takeIf { screen == "edit" && it == original?.id },
                onToastFinished = { duplicateToastId = null }) {
                // 顶部无框抬头：大号自定义配置名称置顶当主角，底线下方轻一行服务商与更换入口。
                Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConfigUnderlineTitleField(
                        value = name,
                        onChange = { name = it.take(60); changed() },
                        placeholder = "给这份配置起个名字",
                        tag = "config-name",
                    )
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !state.saving) {
                                keyDraft.invalidate(); reveal = false; state.clearResult()
                                modelQuery = ""; query = ""; providerReturn = "edit"; screen = "providers"
                            }.testTag("provider-picker").padding(horizontal = 2.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "${providerName(preset)} · ${if (embeddingEditor) "文本向量接口" else modelProtocolLabel(preset)}",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = ConfigMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "更换 ›",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = ConfigGreen,
                        )
                    }
                    if (!embeddingEditor) {
                        if (preset.id == "opencode-go") Notice(preset.hint, false)
                        else if (preset.hint.isNotBlank()) Text(
                            preset.hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = ConfigMuted,
                        )
                    }
                    if (state.status.isNotBlank() && !state.fetching && state.models.isEmpty()) {
                        Notice(state.status, state.statusError)
                    }
                }

                // 卡片 1：核心连接信息（彻底去框，满宽平铺 + 发丝分隔）
                ModelCard {
                    ConfigFlatField(
                        value = base,
                        onChange = ::changeBase,
                        label = "服务地址（HTTPS）",
                        tag = "config-url",
                        placeholder = "https://api.example.com/v1",
                        keyboard = KeyboardType.Uri,
                        monospace = true,
                    )
                    ModelCardDivider()
                    val retained = original != null && keyRetainAllowed && original?.providerId == provider
                    ConfigFlatField(
                        value = key,
                        onChange = { keyDraft.invalidate(); key = it.take(4096); changed() },
                        label = "API 密钥",
                        tag = "config-key",
                        placeholder = if (retained) "留空沿用已保存的密钥" else "输入你的密钥",
                        keyboard = KeyboardType.Password,
                        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            SoftIconButton(
                                onClick = { reveal = !reveal },
                                modifier = Modifier.size(36.dp).testTag("config-key-reveal").semantics {
                                    contentDescription = if (reveal) "隐藏密钥" else "显示密钥"
                                },
                            ) { ControlIcon(if (reveal) "eye" else "eye-off", ConfigMuted, 19.dp) }
                        },
                        supporting = {
                            if ((original != null && !retained) || reveal) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (original != null && !retained) Text(
                                        "更换服务商后需要重新输入密钥。",
                                        Modifier.testTag("config-key-reentry"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ConfigMuted,
                                    )
                                    if (reveal) Text(
                                        "显示密钥时禁止系统截图。",
                                        Modifier.testTag("config-key-secure"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ConfigMuted,
                                    )
                                }
                            }
                        },
                    )
                    ModelCardDivider()
                    ConfigFlatField(
                        value = model,
                        onChange = { chooseModel(it.take(200)) },
                        label = "模型 ID",
                        tag = "config-model",
                        placeholder = "选择或填写模型",
                        monospace = true,
                        trailing = {
                            if (preset.modelsPath != null || preset.modelsUrl != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (state.fetching) SoftChip("取消", "config-fetch-cancel") { state.cancelFetch() }
                                    Row(
                                        Modifier.clip(CircleShape)
                                            .clickable(enabled = !state.busy, role = Role.Button) {
                                                ProcessDiagnostics.action(ProcessAction.FETCH_MODELS)
                                                reveal = false; modelQuery = ""
                                                state.request(draft(), enteredKey(), true, keyRetainAllowed)
                                            }.testTag("config-fetch").padding(horizontal = 4.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (state.fetching) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.8.dp, color = ConfigMuted)
                                        Text(
                                            if (state.fetching) "获取中…" else if (state.statusError) "重新获取" else "获取模型",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (state.busy) ConfigMuted else ConfigGreen,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        },
                    )
                    if (preset.modelsUrl == null && preset.modelsPath == null) {
                        Text(
                            preset.modelsHint,
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).testTag("config-models-unavailable"),
                            style = MaterialTheme.typography.bodySmall,
                            color = ConfigMuted,
                        )
                    }
                    if (state.models.isNotEmpty()) {
                        Notice(state.status, state.statusError)
                        Column(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                                .clip(RoundedCornerShape(14.dp)).background(ConfigBackground).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!embeddingEditor) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("选择模型（含向量等类型）", style = MaterialTheme.typography.labelLarge)
                                Text("点选填入，保存后生效", style = MaterialTheme.typography.bodySmall, color = ConfigMuted)
                            }
                            val dedicatedVectorCatalog = embeddingEditor && provider in setOf("opencode-go", "openrouter")
                            fun isVectorMatch(id: String) = ProviderCatalog.modelKind(state.bindCatalog(draft().copy(modelId = id))) == ProviderModelKind.TEXT_EMBEDDING
                            val typed = when {
                                !embeddingEditor || dedicatedVectorCatalog || showUnknownModels -> state.models
                                else -> state.models.filter(::isVectorMatch)
                            }
                            val hasFiltered = embeddingEditor && !dedicatedVectorCatalog && state.models.any { !isVectorMatch(it) }
                            val showFilterToggle = embeddingEditor && !dedicatedVectorCatalog && (hasFiltered || showUnknownModels)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    modelQuery, { modelQuery = it.take(200) },
                                    placeholder = { Text(if (embeddingEditor) "筛选模型" else "筛选已获取目录（不填入模型）", style = MaterialTheme.typography.bodyMedium) },
                                    singleLine = true,
                                    leadingIcon = { ControlIcon("search") },
                                    modifier = Modifier.weight(1f).testTag("model-search"),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                if (showFilterToggle) SoftChip(if (showUnknownModels) "仅看向量" else "显示全部", "model-filter-toggle") { showUnknownModels = !showUnknownModels }
                            }
                            val filtered = typed.filter { it.contains(modelQuery, ignoreCase = true) }
                            if (filtered.isEmpty()) Text("没有匹配的模型，可继续手填。", Modifier.padding(12.dp).testTag("model-options-empty"), style = MaterialTheme.typography.bodySmall, color = ConfigMuted)
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp).testTag("model-options")) {
                                items(filtered, key = { it }) { id ->
                                    val selected = id == model
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = UiSpace.action).clip(RoundedCornerShape(9.dp))
                                            .background(if (selected) SelectedBackground else Paper)
                                            .clickable { chooseModel(id) }.semantics { this.selected = selected }
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(id, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (selected) ConfigGreen else ConfigInk)
                                        if (selected) Text("✓ 当前", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = ConfigGreen)
                                    }
                                }
                            }
                        }
                    }
                    if (embeddingEditor && model.isNotBlank() && ProviderCatalog.modelKind(state.bindCatalog(draft())) == ProviderModelKind.OTHER_PROTOCOL) {
                        Text(
                            "该 ID 为多模态专用接口，当前仅支持文本向量。",
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = ConfigMuted,
                        )
                    }
                    ProviderRequestMetadata.compatibilityNotice(draft())?.let { Notice(it, true) }
                }

                // 卡片 2：思考方式（已适配模型用温润滑轨；自定义/未适配模型直接摊开两栏 + 协议模板）+ 回复方式
                if (!embeddingEditor) {
                    val draftNow = draft()
                    val modes = ThinkingFields.options(draftNow)
                    val shownMode = ThinkingFields.effectiveMode(draftNow)
                    val issue = customIssue()
                    ThinkingConfigCard(
                        configKey = draftId,
                        draft = draftNow,
                        modes = modes,
                        shownMode = shownMode,
                        issue = issue,
                        protocol = ChatWireProtocol.of(draftNow),
                        thinkingCustom = thinkingCustom,
                        thinkingPair = thinkingPair,
                        streamReplies = streamReplies,
                        onModeChange = { thinkingMode = it; changed() },
                        onCustomChange = { raw, pair -> thinkingCustom = raw; thinkingPair = pair; changed() },
                        onStreamChange = { streamReplies = it; changed() },
                    )
                }

                // 卡片 3：测试连接 + 高级设置（仅聊天模型显示，纯 Token 上限，内部同样无框）
                ModelCard {
                    val result = state.probe
                    val tone = when (result.phase) {
                        ProbePhase.REACHABLE -> ConfigSuccess
                        ProbePhase.FAILED -> ConfigErrorColor
                        else -> ConfigMuted
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
                            val status = when (result.phase) {
                                ProbePhase.UNTESTED -> "尚未测试"
                                ProbePhase.TESTING -> "测试中"
                                ProbePhase.FAILED -> "未连通"
                                ProbePhase.REACHABLE -> if (embeddingEditor) result.text + (result.elapsedMs?.let { " · $it ms" } ?: "")
                                    else result.elapsedMs?.let { "已连通 · $it ms" } ?: "已连通"
                            }
                            Text(
                                status,
                                Modifier.then(if (result.phase == ProbePhase.UNTESTED || result.phase == ProbePhase.REACHABLE) Modifier.testTag("config-probe-inline") else Modifier),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (result.phase == ProbePhase.UNTESTED) ConfigInk else tone,
                                maxLines = 1,
                            )
                        }
                        SoftChip(
                            when {
                                result.phase == ProbePhase.TESTING -> "正在测试…"
                                else -> "测试连接"
                            },
                            "config-test",
                            enabled = !state.busy && customIssue() == null && (embeddingEditor || ContextSize.parse(budgets.context) != null),
                        ) {
                            reveal = false
                            if (embeddingEditor) state.testEmbedding(draft(), enteredKey(), keyRetainAllowed) else {
                                ProcessDiagnostics.action(ProcessAction.TEST_MODEL)
                                state.request(savedDraft(), enteredKey(), false, keyRetainAllowed)
                            }
                        }
                    }
                    if (result.phase == ProbePhase.FAILED) {
                        Text(
                            result.text,
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).testTag("config-probe-inline"),
                            style = MaterialTheme.typography.bodySmall,
                            color = tone,
                        )
                    }
                    if (!embeddingEditor) {
                        ModelCardDivider()
                        val advAngle by animateFloatAsState(if (advanced) 180f else 0f, tween(180), label = "高级设置箭头")
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(role = Role.Button) { advanced = !advanced }
                                .testTag("config-advanced").padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("高级设置", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = ConfigInk)
                            Text(
                                advancedSummary(budgets),
                                style = MaterialTheme.typography.bodySmall,
                                color = ConfigMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val chevColor = ConfigMuted
                            Canvas(Modifier.size(12.dp).rotate(advAngle)) {
                                val path = Path().apply {
                                    moveTo(size.width * .22f, size.height * .38f)
                                    lineTo(size.width * .5f, size.height * .68f)
                                    lineTo(size.width * .78f, size.height * .38f)
                                }
                                drawPath(path, chevColor, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                        AnimatedVisibility(advanced) {
                            BudgetAdvancedPanel(
                                budgets = budgets,
                                onBudgets = { budgets = it },
                                provider = provider,
                                base = base,
                                model = model,
                                catalogEntry = state.catalogEntry(provider, base, model),
                                busy = state.busy,
                                onChanged = { changed() },
                            )
                        }
                    }
                }
            }
        }
    }}}
    original?.takeUnless{ it.id.isHostModel() }?.let{ saved ->
        if(moreOpen) ModelMoreSheet(
            id=saved.id,isDefault=state.defaultId==saved.id,enabled=!state.busy,
            onDismiss={moreOpen=false},
            makeDefault={moreOpen=false;state.makeDefault(saved)},
            duplicate={moreOpen=false;state.duplicate(saved){copy->edit(copy);if(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))duplicateToastId=copy.id}},
            delete={moreOpen=false;deleting=saved}
        )
    }
    if(imageNotice)AlertDialog(onDismissRequest={imageNotice=false},title={Text("画图功能还没接入")},
        text={Text("现在还不能添加画图服务商。等画图接上以后，这里会列出可以选的服务。")},
        confirmButton={SoftTextButton({imageNotice=false}){Text("知道了")}})
    deleting?.let{config->AlertDialog(onDismissRequest={deleting=null},title={Text("删除这份配置？")},text={Text("同时清除保存的密钥。聊天记录不受影响。")},confirmButton={SoftTextButton(onClick={state.delete(config);deleting=null;key="";reveal=false;screen="overview"}){Text("确认删除")}},dismissButton={SoftTextButton(onClick={deleting=null}){Text("取消")}})}
}


@Composable
private fun ModelOverviewPanel(
    saveForPurpose: ModelPurpose?,
    tabs: PageTabs,
    purposesScroll: androidx.compose.foundation.lazy.LazyListState,
    servicesScroll: androidx.compose.foundation.lazy.LazyListState,
    voiceScroll: androidx.compose.foundation.lazy.LazyListState,
    imageScroll: androidx.compose.foundation.lazy.LazyListState,
    state: ModelConfigState,
    voiceGuideNotice: String?,
    onPurposes: () -> Unit,
    onAdd: (Boolean) -> Unit,
    onEdit: (ModelConfig) -> Unit,
    onVoiceStudio: () -> Unit,
    onImageNotice: () -> Unit,
) {
    if (saveForPurpose == null) SlidingPageTabs(tabs, listOf("聊天", "向量", "语音", "画图"),
        listOf("config-tab-chat", "config-tab-embedding", "config-tab-voice", "config-tab-image"),
        "config-tab-indicator", inactive = ConfigGreen, labelStyle = MaterialTheme.typography.labelMedium)
    if (saveForPurpose != null) {
        LazyColumn(Modifier.fillMaxSize().testTag("config-overview"), state = purposesScroll, contentPadding = PaddingValues(UiSpace.page), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.status.isNotBlank()) item("status") { Notice(state.status, state.statusError) }
            item("purposes") { PurposeSelection(state, only = saveForPurpose) }
            if (saveForPurpose == ModelPurpose.CHAT) item("add-chat") {
                ModelAddRow("添加聊天服务商", "config-add") { onAdd(false) }
            }
        }
    } else {
        // 四个用途各占一个 tab，每个 tab 只列这个用途的服务商；互相不看对方的列表。
        PageTabContent(tabs) { tab ->
            LazyColumn(Modifier.fillMaxSize().testTag("config-overview"), state = when (tab) { 0 -> servicesScroll; 1 -> purposesScroll; 2 -> voiceScroll; else -> imageScroll }, contentPadding = PaddingValues(UiSpace.page), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.status.isNotBlank()) item("status") { Notice(state.status, state.statusError) }
                when (tab) {
                    0 -> {
                        val rows = state.configs.filter { config -> state.hostPurposes[config.id]?.let { it == "chat" } ?: !ProviderCatalog.isEmbedding(config) }
                        item("chat-label") { ModelSectionHeader("聊天模型", "模型用途", "config-purposes-link") { onPurposes() } }
                        if (rows.isEmpty()) item("chat-empty") {
                            Column(Modifier.fillMaxWidth().heightIn(min = 180.dp).testTag("config-services-empty"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                ControlIcon("services", ConfigMuted, 56.dp); Spacer(Modifier.height(16.dp))
                                Text("还没有聊天服务", style = MaterialTheme.typography.titleMedium, color = ConfigMuted)
                            }
                        }
                        item("chat-list") {
                            ModelCard {
                                rows.forEachIndexed { index, config ->
                                    val roles = chatPurposeLabels.mapNotNull { (purpose, label) ->
                                        label.takeIf {
                                            state.purposes[purpose] == config.id &&
                                                (purpose != ModelPurpose.AUX_VISION || state.auxiliaryVision)
                                        }
                                    }
                                    ChatModelServiceRow(config, state.tests[config.id]?.ok == true, roles) { onEdit(config) }
                                    if (index < rows.lastIndex) ModelCardDivider()
                                }
                                if (rows.isNotEmpty()) ModelCardDivider()
                                ModelAddRow("添加聊天服务商", "config-add-chat") { onAdd(false) }
                            }
                        }
                    }
                    1 -> {
                        val rows = state.configs.filter { config -> state.hostPurposes[config.id]?.let { it == "embedding" } ?: ProviderCatalog.isEmbedding(config) }
                        item("emb-list") {
                            ModelCard {
                                rows.forEachIndexed { index, config ->
                                    ModelServiceRow(config, state.tests[config.id]?.ok == true, state.purposes[ModelPurpose.EMBEDDING] == config.id) { if (config.id.isHostModel()) state.selectPurpose(ModelPurpose.EMBEDDING, config.id) else onEdit(config) }
                                    if (index < rows.lastIndex) ModelCardDivider()
                                }
                                if (rows.isNotEmpty()) ModelCardDivider()
                                ModelAddRow("添加向量服务商", "config-add-embedding") { onAdd(true) }
                            }
                        }
                        item("emb-hint") { Text("用于记住和回忆，不影响聊天。", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = ConfigMuted) }
                    }
                    2 -> {
                        voiceGuideNotice?.let { item("guide") { VoiceGuideBanner(it, "voice-guide-banner") } }
                        item("voice") { BreezeVoiceServiceSection { onVoiceStudio() } }
                    }
                    else -> {
                        item("img-list") {
                            ModelCard {
                                ModelRowShell(icon = "design", title = "画图服务", value = "尚未接入", tag = "config-add-image") { onImageNotice() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetAdvancedPanel(
    budgets: ModelBudgetDraft,
    onBudgets: (ModelBudgetDraft) -> Unit,
    provider: String,
    base: String,
    model: String,
    catalogEntry: ModelDirectoryEntry?,
    busy: Boolean,
    onChanged: () -> Unit,
) {
    val known = ModelTokenPolicy.capability(provider, base, model)
    val recommendation = catalogEntry?.suggestedDefaults() ?: known?.let {
        ModelTokenDefaults(
            minOf(ModelTokenPolicy.DEFAULT_CONTEXT, it.context),
            minOf(ModelTokenPolicy.DEFAULT_CHAT, it.maxOutput),
            minOf(ModelTokenPolicy.DEFAULT_MEMORY, it.maxOutput),
        )
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        ModelCardDivider()
        ConfigTokenRow(
            "上下文容量",
            budgets.context,
            { if (it.length <= 16) { onBudgets(budgets.manual(context = it)); onChanged() } },
            "config-context",
            KeyboardType.Ascii,
        )
        if (ContextSize.parse(budgets.context) == null) {
            Text(
                "请输入 4096 到 2000000 之间的容量，如 512K。",
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp).testTag("config-context-error"),
                style = MaterialTheme.typography.bodySmall,
                color = ConfigErrorColor,
            )
        }
        ModelCardDivider()
        ConfigTokenRow(
            "聊天生成上限",
            budgets.chat,
            { onBudgets(budgets.manual(chat = it.filter(Char::isDigit).take(6))); onChanged() },
            "config-output",
        )
        ModelCardDivider()
        ConfigTokenRow(
            "记忆生成上限",
            budgets.memory,
            { onBudgets(budgets.manual(memory = it.filter(Char::isDigit).take(6))); onChanged() },
            "config-memory-output",
            hint = "填 0 沿用聊天上限",
        )
        if (recommendation != null) {
            ModelCardDivider()
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "推荐 ${ContextSize.label(recommendation.context.toString())} / ${recommendation.chat}",
                    Modifier.weight(1f).testTag("config-budget-known"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ConfigMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                SoftChip("一键填入", "config-budget-apply", enabled = !busy) {
                    val applied = budgets.apply(provider, base, model, catalogEntry)
                    onBudgets(applied.copy(context = ContextSize.label(applied.context)).copy(automatic = false))
                    onChanged()
                }
            }
        }
    }
}

@Composable
private fun ThinkingConfigCard(
    configKey: String,
    draft: ModelConfig,
    modes: List<ThinkingMode>,
    shownMode: ThinkingMode,
    issue: String?,
    protocol: ChatWireProtocol,
    thinkingCustom: String,
    thinkingPair: ThinkingPair?,
    streamReplies: Boolean,
    onModeChange: (ThinkingMode) -> Unit,
    onCustomChange: (String, ThinkingPair?) -> Unit,
    onStreamChange: (Boolean) -> Unit,
) {
    var customOpen by remember(configKey) { mutableStateOf(thinkingCustom.isNotBlank()) }
    var thinkingHelp by remember(configKey) { mutableStateOf(false) }
    val directCustom = modes.size <= 1
    val showCustom = directCustom || customOpen || (thinkingCustom.isNotBlank() && issue != null)
    ModelCard {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag("thinking-picker"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!directCustom) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = if (thinkingHelp) "收起说明" else "查看说明") { thinkingHelp = !thinkingHelp }
                            .testTag("thinking-info"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "思考方式",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = ConfigInk,
                        )
                        ControlIcon("info", ConfigMuted, 16.dp)
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .clickable(role = Role.Button) { customOpen = !customOpen }
                            .testTag("thinking-custom-toggle")
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (showCustom) "收起自定义" else "自定义参数",
                            style = MaterialTheme.typography.labelMedium,
                            color = ConfigGreen,
                            maxLines = 1,
                        )
                    }
                }
                AnimatedVisibility(thinkingHelp) {
                    Text(
                        ThinkingFields.describe(draft),
                        Modifier.testTag("thinking-note"),
                        style = MaterialTheme.typography.bodySmall,
                        color = ConfigMuted,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(ConfigBackground).padding(3.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    modes.forEach { mode ->
                        val selected = shownMode == mode
                        val pillBg by animateColorAsState(
                            if (selected) Paper else Color.Transparent,
                            tween(160),
                            label = "思考档位底色",
                        )
                        val pillInk by animateColorAsState(
                            if (selected) ConfigInk else ConfigMuted,
                            tween(150),
                            label = "思考档位文字",
                        )
                        Box(
                            Modifier.weight(1f).heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(pillBg)
                                .selectable(selected, role = Role.RadioButton) {
                                    onModeChange(mode)
                                }.testTag("thinking-${mode.key}")
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                thinkingTrackLabel(mode),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = pillInk,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                AnimatedVisibility(showCustom) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(ConfigBackground).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CustomThinkingEditor(
                            raw = thinkingCustom,
                            pair = thinkingPair,
                            error = issue,
                            protocol = protocol,
                            inlineMode = false,
                        ) { raw, pair -> onCustomChange(raw, pair) }
                    }
                }
            } else {
                CustomThinkingEditor(
                    raw = thinkingCustom,
                    pair = thinkingPair,
                    error = issue,
                    protocol = protocol,
                    inlineMode = true,
                    description = ThinkingFields.describe(draft),
                    helpExpanded = thinkingHelp,
                    onToggleHelp = { thinkingHelp = !thinkingHelp },
                ) { raw, pair -> onCustomChange(raw, pair) }
            }
        }
        ModelCardDivider()
        ReplyModeRow(streamReplies) { next -> if (next != streamReplies) onStreamChange(next) }
    }
}

// Keep the editor and advanced fields in separate DEX methods from the navigation branches.
@Composable
private fun ModelEditorForm(toastId: String?, onToastFinished: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(toastId) {
        if (toastId != null) {
            withFrameNanos { }
            scroll.scrollTo(scroll.maxValue)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).testTag("config-editor")
                .padding(start = UiSpace.page, end = UiSpace.page, top = 12.dp,
                    bottom = if (toastId == null) 12.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            content()
            if (toastId == null) Spacer(Modifier.height(12.dp))
        }
        if (toastId != null) {
            DuplicateSuccessToast(toastId, onToastFinished,
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp))
        }
    }
}

/** 48 dp 触控区与细轨道分开，选中底色沿同一行移动。 */
@Composable
private fun ReplyModeRow(streaming: Boolean, onChange: (Boolean) -> Unit) {
    var explain by remember { mutableStateOf(false) }
    val offset by animateFloatAsState(if (streaming) 0f else 1f, tween(210, easing = FastOutSlowInEasing), label = "回复方式")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = if (explain) "收起说明" else "查看说明") { explain = !explain }
                .testTag("reply-mode-info"), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("回复方式", style = MaterialTheme.typography.bodyMedium, color = ConfigInk)
                ControlIcon("info", ConfigMuted, 16.dp)
            }
            val width = 66.dp
            Box(Modifier.width(width * 2 + 6.dp).selectableGroup(), contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().padding(vertical = 5.dp).background(ConfigBackground, CircleShape).padding(3.dp)) {
                    Box(Modifier.offset { IntOffset((width * offset).roundToPx(), 0) }
                        .width(width).fillMaxHeight().background(Paper, CircleShape))
                }
                Row(Modifier.padding(horizontal = 3.dp).height(IntrinsicSize.Min)) {
                    listOf(true, false).forEach { stream ->
                        val selected = stream == streaming
                        val tone by animateColorAsState(if (selected) ConfigInk else ConfigMuted, tween(150), label = "回复方式文字")
                        Box(Modifier.width(width).heightIn(min = 48.dp).fillMaxHeight()
                            .selectable(selected, role = Role.RadioButton) { onChange(stream) }
                            .testTag(if (stream) "reply-mode-stream" else "reply-mode-complete")
                            .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                            Text(if (stream) "流式" else "非流式", style = MaterialTheme.typography.labelLarge, color = tone)
                        }
                    }
                }
            }
        }
        AnimatedVisibility(explain) {
            Text("流式会边生成边接收，通常能更早看到第一条消息。非流式会等完整回复生成后再接收。",
                Modifier.testTag("reply-mode-help").padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = ConfigMuted)
        }
    }
}

private data class ThinkingTemplate(val tag: String, val label: String, val field: String, val value: String)

private fun thinkingTemplatesFor(protocol: ChatWireProtocol): List<ThinkingTemplate> = when (protocol) {
    ChatWireProtocol.OPENAI_CHAT -> listOf(
        ThinkingTemplate("thinking-tpl-effort", "OpenAI 常见", "reasoning_effort", "high"),
        ThinkingTemplate("thinking-tpl-enable", "开关型", "enable_thinking", "true"),
        ThinkingTemplate("thinking-tpl-thinking", "DeepSeek / 智谱", "thinking.type", "enabled"),
    )
    ChatWireProtocol.OPENAI_RESPONSES -> listOf(
        ThinkingTemplate("thinking-tpl-effort", "OpenAI 常见", "reasoning.effort", "high"),
    )
    ChatWireProtocol.ANTHROPIC_MESSAGES -> listOf(
        ThinkingTemplate("thinking-tpl-adaptive", "自适应", "thinking.type", "adaptive"),
        ThinkingTemplate("thinking-tpl-effort", "强度", "output_config.effort", "high"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomThinkingEditor(
    raw: String,
    pair: ThinkingPair?,
    error: String?,
    protocol: ChatWireProtocol,
    inlineMode: Boolean,
    description: String = "",
    helpExpanded: Boolean = false,
    onToggleHelp: () -> Unit = {},
    update: (String, ThinkingPair?) -> Unit,
) {
    val recovered = remember(raw) { ThinkingPair.from(raw) }
    val hasContent = raw.isNotBlank() || (pair != null && (pair.name.isNotBlank() || pair.value.isNotBlank()))
    val templates = remember(protocol) { thinkingTemplatesFor(protocol) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (inlineMode) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = if (helpExpanded) "收起说明" else "查看说明") { onToggleHelp() }
                    .testTag("thinking-info"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "思考方式",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = ConfigInk,
                )
                ControlIcon("info", ConfigMuted, 16.dp)
            }
        } else {
            Text(
                "推理参数",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = ConfigInk,
            )
        }
        if (hasContent) {
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button) { update("", ThinkingPair()) }
                    .testTag("thinking-custom-clear")
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Text("清空", style = MaterialTheme.typography.labelMedium, color = ConfigMuted, maxLines = 1)
            }
        }
        val canSwitch = pair != null || recovered != null
        Box(
            Modifier.clip(RoundedCornerShape(50))
                .clickable(enabled = canSwitch, role = Role.Button) {
                    if (pair == null) update(raw, recovered) else update(pair.editorJson(), null)
                }
                .testTag("thinking-switch-format")
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Text(
                if (pair == null) "字段填写" else "编辑 JSON",
                style = MaterialTheme.typography.labelMedium,
                color = if (canSwitch) ConfigGreen else ConfigMuted.copy(alpha = .5f),
                maxLines = 1,
            )
        }
    }
    if (inlineMode) {
        AnimatedVisibility(helpExpanded) {
            Text(
                description,
                Modifier.testTag("thinking-note"),
                style = MaterialTheme.typography.bodySmall,
                color = ConfigMuted,
            )
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        templates.forEach { tpl ->
            val selected = pair != null && pair.name.trim() == tpl.field && pair.value.trim() == tpl.value
            Box(
                Modifier.clip(CircleShape)
                    .background(if (selected) SelectedBackground else if (inlineMode) ConfigBackground else Paper)
                    .border(
                        .5.dp,
                        if (selected) ConfigGreen.copy(alpha = .55f) else ConfigLine,
                        CircleShape,
                    )
                    .clickable(role = Role.Button) {
                        val next = ThinkingPair(tpl.field, tpl.value)
                        update(next.encode().orEmpty(), next)
                    }
                    .testTag(tpl.tag)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    tpl.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) ConfigGreen else ConfigInk,
                    maxLines = 1,
                )
            }
        }
    }
    if (pair == null) {
        OutlinedTextField(
            raw,
            { if (it.length <= 4000 || it.length < raw.length) update(it, null) },
            Modifier.fillMaxWidth().testTag("config-thinking-custom"),
            minLines = 2,
            shape = RoundedCornerShape(12.dp),
            label = { Text("JSON") },
        )
    } else {
        fun change(next: ThinkingPair) { update(next.encode().orEmpty(), next) }
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(13.dp)).background(ConfigBackground).testTag("thinking-pair"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ThinkingSoftField(
                label = "字段名",
                value = pair.name,
                placeholder = "留空按默认",
                tag = "thinking-field",
                modifier = Modifier.weight(1.45f),
                onChange = { if (it.length <= 4000) change(pair.copy(name = it)) },
            )
            Box(Modifier.width(1.dp).fillMaxHeight().background(ConfigLine).testTag("thinking-pair-divider"))
            ThinkingSoftField(
                label = "值",
                value = pair.value,
                placeholder = "如 high",
                tag = "thinking-value",
                modifier = Modifier.weight(0.85f),
                onChange = { if (it.length <= 4000) change(pair.copy(value = it)) },
            )
        }
    }
    if (error != null) Text(
        error,
        Modifier.testTag("config-thinking-custom-note"),
        style = MaterialTheme.typography.bodySmall,
        color = ConfigErrorColor,
    )
}

@Composable
private fun ThinkingSoftField(
    label: String,
    value: String,
    placeholder: String,
    tag: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = ConfigMuted)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                fontFamily = FontFamily.Monospace,
                color = ConfigInk,
            ),
            cursorBrush = SolidColor(ConfigGreen),
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = 24.dp)
                .testTag(tag)
                .semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodySmall,
                            color = ConfigMuted.copy(alpha = .55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/** 只有一行内容的分组行，例如画图服务。 */
@Composable private fun ModelRowShell(icon: String, title: String, value: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick)
        .testTag(tag).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        DirectoryBadge(icon)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ConfigInk)
        ModelRowValue(value)
    }
}

@Composable private fun ChatModelServiceRow(
    config: ModelConfig, testOk: Boolean, roles: List<String>, onOpen: () -> Unit
) {
    val host = config.id.isHostModel()
    Row(Modifier.fillMaxWidth().heightIn(min=68.dp).clickable(enabled=!host,role=Role.Button,onClick=onOpen)
        .testTag("config-edit-${config.id}").padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ModelRowBody(config.name,roles,if(host) "来自 NekoBot" else providerName(ProviderPresets.get(config.providerId)),config.modelId,testOk,
            Modifier.weight(1f),rolesTag="config-roles-${config.id}")
    }
}

@Composable internal fun ConnectedLight(modifier: Modifier) {
    val reduced = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val brightness = if (reduced) null else rememberInfiniteTransition(label = "连接状态").animateFloat(
        initialValue = .55f, targetValue = .9f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "亮度")
    Box(modifier.size(6.dp).graphicsLayer { alpha = brightness?.value ?: .85f }
        .background(ConfigSuccess, CircleShape).testTag("chat-connection-light"))
}

@Composable private fun ModelServiceRow(config:ModelConfig,testOk:Boolean,isDefault:Boolean,onOpen:()->Unit){
    val host = config.id.isHostModel()
    Row(Modifier.fillMaxWidth().heightIn(min=68.dp).clickable(role=Role.Button,onClick=onOpen).testTag("config-edit-${config.id}").padding(horizontal=16.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ModelRowBody(config.name, if(isDefault) listOf("默认") else emptyList(),
            if(host) "来自 NekoBot" else providerName(ProviderPresets.get(config.providerId)), config.modelId, testOk, Modifier.weight(1f))
    }
}

@Composable private fun Notice(text:String,error:Boolean){Text(text,Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp).testTag("config-status"),style=MaterialTheme.typography.bodySmall,color=if(error)ConfigErrorColor else ConfigGreen)}
@Composable private fun SaveAction(enabled:Boolean,onClick:()->Unit){CompactSaveAction(enabled,onClick)}
