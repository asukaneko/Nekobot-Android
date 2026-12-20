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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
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
private fun thinkingModeLabel(mode:ThinkingMode)=when(mode){ThinkingMode.DEFAULT->"跟随模型默认";ThinkingMode.OFF->"不推理";else->mode.label}
/** 推理强度下拉的选中行：纸色向墨色混约 8%，暖中性，和未选中项轻轻分开。 */
private val ThinkingSelected:Color @Composable get()=lerp(Paper,Ink,.08f)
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
    var budgets by remember {mutableStateOf(ModelBudgetDraft())}
    var thinkingMode by remember {mutableStateOf(ThinkingMode.DEFAULT)}
    var streamReplies by remember { mutableStateOf(true) }
    var thinkingMenu by remember {mutableStateOf(false)}
    var thinkingCustom by remember {mutableStateOf("")}
    var customOpen by remember {mutableStateOf(false)}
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
    fun resetThinking(){thinkingMode=ThinkingMode.DEFAULT;thinkingMenu=false}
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
    fun add(embedding:Boolean=false){if(state.saving||saveForPurpose==ModelPurpose.CHAT&&embedding)return;ProcessDiagnostics.action(ProcessAction.ADD_MODEL);prefilledKey="";keyDraft.invalidate();embeddingEditor=embedding;original=null;originalRevision=null;streamReplies=true;draftId=UUID.randomUUID().toString();name="";key="";reveal=false;model="";budgets=ModelBudgetDraft().withShortContext();resetThinking();loadThinking("");customOpen=false;query="";allProviders=false;providerReturn="overview";state.clearResult();screen="providers"}
    fun sharedWithOtherPurposes(id:String)=saveForPurpose==ModelPurpose.CHAT&&state.purposes.any{(purpose,value)->purpose!=ModelPurpose.CHAT&&value==id}
    fun edit(config:ModelConfig){if(config.id.isHostModel() || sharedWithOtherPurposes(config.id))return;ProcessDiagnostics.action(ProcessAction.EDIT_MODEL);prefilledKey="";embeddingEditor=ProviderCatalog.isEmbedding(config);original=config;streamReplies=config.streamReplies;originalRevision=state.configRevisions[config.id];draftId=config.id;name=config.name;provider=config.providerId;base=config.baseUrl;model=config.modelId;budgets=ModelBudgetDraft.existing(config).withShortContext();key="";reveal=false;advanced=false;thinkingMode=ThinkingFields.mode(config.thinkingMode);thinkingMenu=false;loadThinking(config.thinkingCustom);customOpen=config.thinkingCustom.isNotBlank();state.clearResult();screen="edit"
        moreOpen = false
        keyDraft.invalidate()
        val ticket=keyDraft.ticket()
        editorScope.launch {
            val saved=state.savedKey(config)
            if(keyDraft.accepts(ticket)&&screen=="edit"&&original==config){prefilledKey=saved;key=saved}
        }
    }
    fun changed(){modelQuery="";state.clearResult()}
    fun chooseModel(id:String){if(model.trim()!=id.trim())resetThinking();model=id;budgets=budgets.forModel(provider,base,model,state.catalogEntry(provider,base,model)).withShortContext();changed()}
    fun changeBase(value: String) {
        val next = value.take(500)
        if (base.trim().trimEnd('/') != next.trim().trimEnd('/')) {
            prefilledKey = ""
            keyDraft.invalidate()
            key = ""
            reveal = false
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
                    SaveAction(!state.busy&&!sharedWithOtherPurposes(draftId)&&customIssue()==null&&(embeddingEditor||ContextSize.parse(budgets.context)!=null)){ProcessDiagnostics.action(ProcessAction.SAVE_MODEL);reveal=false;if(saveForPurpose==ModelPurpose.CHAT)state.saveChatFromCreation(savedDraft(),enteredKey(),original,originalRevision){key="";screen="overview"}else state.save(savedDraft(),enteredKey(),if(embeddingEditor)ModelPurpose.EMBEDDING else null,original,originalRevision){key="";if(returnToChatOnDone&&openedDirectlyToEdit){openedDirectlyToEdit=false;onBack()}else screen="overview"}}
                }
                else->Spacer(Modifier.width(48.dp))
            }}
        )
        if(saveForPurpose==ModelPurpose.CHAT&&!embeddingEditor)Text("这里只设置全局聊天。其他用途正在使用的配置可直接选用，但不能在这里修改或删除；可另加全局聊天配置。",Modifier.padding(horizontal=UiSpace.page,vertical=8.dp).testTag("config-chat-context"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
        if(panel=="overview"){
            if(saveForPurpose==null) SlidingPageTabs(tabs, listOf("聊天","向量","语音","画图"),
                listOf("config-tab-chat","config-tab-embedding","config-tab-voice","config-tab-image"),
                "config-tab-indicator", inactive = ConfigGreen, labelStyle = MaterialTheme.typography.labelMedium)
            if(saveForPurpose!=null){
                LazyColumn(Modifier.fillMaxSize().testTag("config-overview"),state=purposesScroll,contentPadding=PaddingValues(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp)){
                    if(state.status.isNotBlank())item("status"){Notice(state.status,state.statusError)}
                    item("purposes"){PurposeSelection(state,only=saveForPurpose)}
                    if(saveForPurpose==ModelPurpose.CHAT)item("add-chat"){
                        ModelAddRow("添加聊天服务商","config-add"){add()}
                    }
                }
            }else{
            // 四个用途各占一个 tab，每个 tab 只列这个用途的服务商；互相不看对方的列表。
            PageTabContent(tabs){panel->LazyColumn(Modifier.fillMaxSize().testTag("config-overview"),state=when(panel){0->servicesScroll;1->purposesScroll;2->voiceScroll;else->imageScroll},contentPadding=PaddingValues(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp)){
                if(state.status.isNotBlank())item("status"){Notice(state.status,state.statusError)}
                when(panel){
                0->{
                    val rows=state.configs.filter { config -> state.hostPurposes[config.id]?.let { it == "chat" } ?: !ProviderCatalog.isEmbedding(config) }
                    item("chat-label"){ModelSectionHeader("聊天模型","模型用途","config-purposes-link"){screen="purposes"}}
                    if(rows.isEmpty())item("chat-empty"){Column(Modifier.fillMaxWidth().heightIn(min=180.dp).testTag("config-services-empty"),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        ControlIcon("services",ConfigMuted,56.dp);Spacer(Modifier.height(16.dp))
                        Text("还没有聊天服务",style=MaterialTheme.typography.titleMedium,color=ConfigMuted)
                    }}
                    item("chat-list"){ModelCard {
                        rows.forEachIndexed{index,config->
                            val roles = chatPurposeLabels.mapNotNull { (purpose, label) ->
                                label.takeIf { state.purposes[purpose] == config.id &&
                                    (purpose != ModelPurpose.AUX_VISION || state.auxiliaryVision) }
                            }
                            ChatModelServiceRow(config, state.tests[config.id]?.ok == true, roles) { edit(config) }
                            if(index<rows.lastIndex)ModelCardDivider()
                        }
                        if(rows.isNotEmpty())ModelCardDivider()
                        ModelAddRow("添加聊天服务商","config-add-chat"){add()}
                    }}
                }
                1->{
                    val rows=state.configs.filter { config -> state.hostPurposes[config.id]?.let { it == "embedding" } ?: ProviderCatalog.isEmbedding(config) }
                    item("emb-list"){ModelCard {
                        rows.forEachIndexed{index,config->
                            ModelServiceRow(config,state.tests[config.id]?.ok==true,state.purposes[ModelPurpose.EMBEDDING]==config.id){if(config.id.isHostModel()) state.selectPurpose(ModelPurpose.EMBEDDING,config.id) else edit(config)}
                            if(index<rows.lastIndex)ModelCardDivider()
                        }
                        if(rows.isNotEmpty())ModelCardDivider()
                        ModelAddRow("添加向量服务商","config-add-embedding"){add(true)}
                    }}
                    item("emb-hint"){Text("用于记住和回忆，不影响聊天。",Modifier.padding(horizontal=4.dp),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)}
                }
                2->{
                    voiceGuideNotice?.let { item("guide"){ VoiceGuideBanner(it,"voice-guide-banner") } }
                    item("voice"){BreezeVoiceServiceSection { screen = "voice-studio" }}
                }
                else->{
                    item("img-list"){ModelCard {
                        ModelRowShell(icon="design", title="画图服务", value="尚未接入", tag="config-add-image"){imageNotice=true}
                    }}
                }
                }
            }}
            }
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
                if(provider!=p.id)loadThinking("")
                val old=ProviderPresets.get(provider)
                if(original==null||name.isBlank()||name==providerName(old))name=providerName(p)+(if(embeddingEditor)" · 向量" else "")
                prefilledKey="";keyDraft.invalidate();provider=p.id;base=p.base;model="";budgets=budgets.forModel(provider,base,model,state.catalogEntry(provider,base,model)).withShortContext();key="";reveal=false;advanced=p.base.isBlank();showUnknownModels=false;resetThinking();changed();screen="edit"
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
                ModelCard {
                    Row(Modifier.fillMaxWidth().clickable(enabled=!state.saving){keyDraft.invalidate();reveal=false;state.clearResult();modelQuery="";query="";providerReturn="edit";screen="providers"}.testTag("provider-picker").padding(start=16.dp,end=6.dp,top=12.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically){
                        ProviderMark(preset);Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                            Text(providerName(preset),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Medium)
                            Text(if(embeddingEditor)"文本向量接口" else modelProtocolLabel(preset),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                        }
                        Text("更换",Modifier.padding(end=10.dp),style=MaterialTheme.typography.bodyMedium,color=ConfigGreen)
                    }
                    if(!embeddingEditor){
                        if(preset.id=="opencode-go")Notice(preset.hint,false)
                        else if(preset.hint.isNotBlank())Text(preset.hint,Modifier.padding(start=16.dp,end=16.dp,bottom=12.dp),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                    }
                    if(state.status.isNotBlank()&&!state.fetching&&state.models.isEmpty())Notice(state.status,state.statusError)
                    ModelCardDivider()
                    Column(Modifier.padding(horizontal=16.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                        ConfigLabeledField(name,{name=it.take(60);changed()},"配置名称","config-name")
                        val retained=original?.baseUrl==base.trim().trimEnd('/')&&original?.providerId==provider
                        ConfigLabeledField(key,{keyDraft.invalidate();key=it.take(4096);changed()},"API 密钥","config-key",
                            placeholder=if(retained)"留空沿用已保存的密钥" else "输入你的密钥",
                            keyboard=KeyboardType.Password,
                            visualTransformation=if(reveal)VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon={SoftIconButton(onClick={reveal=!reveal},modifier=Modifier.testTag("config-key-reveal").semantics{contentDescription=if(reveal)"隐藏密钥" else "显示密钥"}){ControlIcon(if(reveal)"eye" else "eye-off")}},
                            supporting={Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                                if(original!=null&&!retained)Text("更换地址或服务商后需要重新输入密钥。",Modifier.padding(horizontal=4.dp).testTag("config-key-reentry"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                                if(reveal)Text("显示密钥时禁止系统截图。",Modifier.padding(horizontal=4.dp).testTag("config-key-secure"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                            }})
                        ConfigLabeledField(model,{chooseModel(it.take(200))},"模型 ID","config-model",
                            placeholder="选择或填写模型",
                            trailing={
                                if(preset.modelsPath!=null||preset.modelsUrl!=null)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                    if(state.fetching)SoftChip("取消","config-fetch-cancel"){state.cancelFetch()}
                                    Box(Modifier.heightIn(min=48.dp).clickable(enabled=!state.busy,role=Role.Button){ProcessDiagnostics.action(ProcessAction.FETCH_MODELS);reveal=false;modelQuery="";state.request(draft(),enteredKey(),true)}.testTag("config-fetch"),contentAlignment=Alignment.Center){
                                        Row(Modifier.clip(CircleShape).background(SelectedBackground).padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                            if(state.fetching)CircularProgressIndicator(Modifier.size(13.dp),strokeWidth=2.dp,color=ConfigMuted)
                                            Text(if(state.fetching)"正在获取模型…" else if(state.statusError)"重新获取" else "获取模型",style=MaterialTheme.typography.labelMedium,color=if(state.busy)ConfigMuted else (if(Paper.luminance()<.5f)Ink else ConfigGreen),maxLines=1)
                                        }
                                    }
                                }
                            })
                        if(preset.modelsUrl==null && preset.modelsPath==null)Text(preset.modelsHint,Modifier.testTag("config-models-unavailable"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                        if(state.models.isNotEmpty()){
                            Notice(state.status,state.statusError)
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ConfigBackground).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                if(!embeddingEditor)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("选择模型（含向量等类型）",style=MaterialTheme.typography.labelLarge);Text("点选填入，保存后生效",style=MaterialTheme.typography.bodySmall,color=ConfigMuted)}
                                val dedicatedVectorCatalog=embeddingEditor&&provider in setOf("opencode-go","openrouter")
                                fun isVectorMatch(id:String)=ProviderCatalog.modelKind(state.bindCatalog(draft().copy(modelId=id)))==ProviderModelKind.TEXT_EMBEDDING
                                val typed=when{
                                    !embeddingEditor||dedicatedVectorCatalog||showUnknownModels->state.models
                                    else->state.models.filter(::isVectorMatch)
                                }
                                val hasFiltered=embeddingEditor&&!dedicatedVectorCatalog&&state.models.any{!isVectorMatch(it)}
                                val showFilterToggle=embeddingEditor&&!dedicatedVectorCatalog&&(hasFiltered||showUnknownModels)
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    OutlinedTextField(modelQuery,{modelQuery=it.take(200)},placeholder={Text(if(embeddingEditor)"筛选模型" else "筛选已获取目录（不填入模型）",style=MaterialTheme.typography.bodyMedium)},singleLine=true,leadingIcon={ControlIcon("search")},modifier=Modifier.weight(1f).testTag("model-search"),shape=RoundedCornerShape(12.dp))
                                    if(showFilterToggle)SoftChip(if(showUnknownModels)"仅看向量" else "显示全部","model-filter-toggle"){showUnknownModels=!showUnknownModels}
                                }
                                val filtered=typed.filter{it.contains(modelQuery,ignoreCase=true)}
                                if(filtered.isEmpty())Text("没有匹配的模型，可继续手填。",Modifier.padding(12.dp).testTag("model-options-empty"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max=220.dp).testTag("model-options")){
                                    items(filtered,key={it}){id->val selected=id==model
                                        Row(Modifier.fillMaxWidth().heightIn(min=UiSpace.action).clip(RoundedCornerShape(9.dp)).background(if(selected)SelectedBackground else Paper).clickable{chooseModel(id)}.semantics{this.selected=selected}.padding(horizontal=12.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){Text(id,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=if(selected)ConfigGreen else ConfigInk);if(selected)Text("✓ 当前",Modifier.padding(start=8.dp),style=MaterialTheme.typography.bodySmall,color=ConfigGreen)}
                                    }
                                }
                            }
                        }
                        if(embeddingEditor&&model.isNotBlank()&&ProviderCatalog.modelKind(state.bindCatalog(draft()))==ProviderModelKind.OTHER_PROTOCOL)Text("该 ID 为多模态专用接口，当前仅支持文本向量。",style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                        ProviderRequestMetadata.compatibilityNotice(draft())?.let{Notice(it,true)}
                    }
                    if (!embeddingEditor) {
                        ModelCardDivider()
                        ReplyModeRow(streamReplies) { next -> if (next != streamReplies) { streamReplies = next; changed() } }
                    }
                }
                ModelCard {
                    val result=state.probe
                    val tone=when(result.phase){
                        ProbePhase.REACHABLE->ConfigSuccess
                        ProbePhase.FAILED->ConfigErrorColor
                        else->ConfigMuted
                    }
                    Row(Modifier.fillMaxWidth().padding(start=16.dp,end=8.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
                            val status=when(result.phase){
                                ProbePhase.UNTESTED->"尚未测试"
                                ProbePhase.TESTING->"测试中"
                                ProbePhase.FAILED->"未连通"
                                ProbePhase.REACHABLE -> if(embeddingEditor) result.text+(result.elapsedMs?.let{" · $it ms"}?: "") else result.elapsedMs?.let { "$it ms" } ?: "已连通"
                            }
                            Text(status,Modifier.then(if(result.phase==ProbePhase.UNTESTED || result.phase==ProbePhase.REACHABLE) Modifier.testTag("config-probe-inline") else Modifier),
                                style=MaterialTheme.typography.bodyLarge,color=if(result.phase==ProbePhase.UNTESTED)ConfigInk else tone,maxLines=1)
                        }
                        SoftChip(when {
                            result.phase==ProbePhase.TESTING->"正在测试…"
                            else->"测试连接"
                        },"config-test",enabled=!state.busy && customIssue()==null && (embeddingEditor || ContextSize.parse(budgets.context)!=null)){
                            reveal=false
                            if(embeddingEditor)state.testEmbedding(draft(),enteredKey()) else {
                                ProcessDiagnostics.action(ProcessAction.TEST_MODEL)
                                state.request(savedDraft(),enteredKey(),false)
                            }
                        }
                    }
                    if(result.phase == ProbePhase.FAILED)
                        Text(result.text, Modifier.padding(start=16.dp,end=16.dp,bottom=10.dp).testTag("config-probe-inline"),
                            style=MaterialTheme.typography.bodySmall,color=tone)
                    ModelCardDivider()
                    val summary=if(embeddingEditor) runCatching{java.net.URI(base.trim()).host}.getOrNull().takeUnless{it.isNullOrBlank()} ?: "服务地址"
                        else advancedSummary(budgets, if(ThinkingFields.effectiveMode(draft())==ThinkingMode.DEFAULT)"服务默认" else ThinkingFields.effectiveMode(draft()).label)
                    Row(Modifier.fillMaxWidth().heightIn(min=64.dp).clickable{advanced=!advanced}.testTag("config-advanced").padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        NavigationIcon(2,false)
                        Text("高级设置",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                        Text(summary,style=MaterialTheme.typography.bodySmall,color=ConfigMuted,maxLines=1,overflow=TextOverflow.Ellipsis)
                        ControlIcon(if(advanced)"up" else "chevron",ConfigMuted,18.dp)
                    }
                    AnimatedVisibility(advanced){ Column(Modifier.padding(start=16.dp,end=16.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        ConfigLabeledField(base,::changeBase,"服务地址（HTTPS）","config-url",keyboard=KeyboardType.Uri)
                        if(!embeddingEditor){
                            Text("用量上限（Token）",Modifier.padding(top=4.dp),style=MaterialTheme.typography.labelLarge,color=ConfigMuted)
                            ConfigTokenRow("上下文容量", budgets.context, {
                                if (it.length <= 16) { budgets = budgets.manual(context = it); changed() }
                            }, "config-context", KeyboardType.Ascii)
                            if (ContextSize.parse(budgets.context) == null) Text("请输入 4096 到 2000000 之间的容量，如 512K。",
                                Modifier.testTag("config-context-error"), style = MaterialTheme.typography.bodySmall, color = ConfigErrorColor)
                            ConfigTokenRow("聊天生成上限",budgets.chat,{budgets=budgets.manual(chat=it.filter(Char::isDigit).take(6));changed()},"config-output")
                            ConfigTokenRow("记忆生成上限",budgets.memory,{budgets=budgets.manual(memory=it.filter(Char::isDigit).take(6));changed()},"config-memory-output")
                            Text("记忆填 0 时沿用聊天上限。",style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                            val known=ModelTokenPolicy.capability(provider,base,model)
                            val catalogEntry=state.catalogEntry(provider,base,model)
                            val catalogDefaults=catalogEntry?.suggestedDefaults()
                            if(known!=null||catalogDefaults!=null){
                                val knownText=if(known!=null)"已核对：上下文 ${known.context}，生成最多 ${known.maxOutput}。"+(if(known.reasoning)"当前模型默认推理，推理与正文共用额度。" else"当前模型为非推理模型。")
                                    else"目录建议：上下文 ${catalogDefaults!!.context}，生成最多 ${catalogDefaults.chat}。"
                                Text(knownText,Modifier.testTag("config-budget-known"),style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                                SoftTextButton(onClick={budgets=budgets.apply(provider,base,model,catalogEntry).withShortContext().copy(automatic=false);changed()},enabled=!state.busy,modifier=Modifier.testTag("config-budget-apply")){Text("使用模型建议（仅填入草稿）")}
                            }
                            val draftNow=draft()
                            val modes=ThinkingFields.options(draftNow)
                            val shownMode=ThinkingFields.effectiveMode(draftNow)
                            val issue=customIssue()
                            val showCustom=customOpen||(thinkingCustom.isNotBlank()&&issue!=null)
                            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                BoxWithConstraints(Modifier.fillMaxWidth()) {
                                    val pickerWidth = maxWidth
                                    val arrowAngle by animateFloatAsState(if(thinkingMenu&&modes.size>1)180f else 0f,tween(180),label="thinking-arrow")
                                    Row(Modifier.fillMaxWidth().heightIn(min=54.dp).clip(RoundedCornerShape(14.dp)).background(Paper).border(.5.dp,ConfigLine,RoundedCornerShape(14.dp)).then(if(modes.size>1)Modifier.clickable{thinkingMenu=true} else Modifier).testTag("thinking-picker").padding(horizontal=14.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                                        Text("推理强度",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=ConfigInk,maxLines=1)
                                        Text(thinkingModeLabel(shownMode),style=MaterialTheme.typography.bodySmall,color=ConfigMuted,maxLines=1)
                                        Spacer(Modifier.width(6.dp))
                                        val arrowColor=ConfigMuted
                                        val arrowStroke=1.6.dp
                                        Canvas(Modifier.size(12.dp).rotate(arrowAngle).testTag("thinking-picker-arrow")){
                                            val path=Path().apply{
                                                moveTo(size.width*.22f,size.height*.38f)
                                                lineTo(size.width*.5f,size.height*.68f)
                                                lineTo(size.width*.78f,size.height*.38f)
                                            }
                                            drawPath(path,arrowColor,style=Stroke(width=arrowStroke.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
                                        }
                                    }
                                    DropdownMenu(expanded=thinkingMenu&&modes.size>1,onDismissRequest={thinkingMenu=false},
                                        modifier=Modifier.width(pickerWidth),shape=RoundedCornerShape(14.dp),
                                        containerColor=Paper,tonalElevation=0.dp,border=BorderStroke(.5.dp,ConfigLine)){
                                        modes.forEach{mode->DropdownMenuItem(
                                            text={Column{Text(thinkingModeLabel(mode),style=MaterialTheme.typography.bodyMedium,color=ConfigInk);if(mode==ThinkingMode.DEFAULT)Text(mode.hint,style=MaterialTheme.typography.bodySmall,color=ConfigMuted)}},
                                            trailingIcon={if(shownMode==mode)Text("✓",style=MaterialTheme.typography.bodyMedium,color=ConfigInk)},
                                            onClick={thinkingMode=mode;thinkingMenu=false;changed()},
                                            modifier=Modifier.testTag("thinking-${mode.key}").background(if(shownMode==mode)ThinkingSelected else Color.Transparent)
                                        )}
                                    }
                                }
                                Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Text(ThinkingFields.describe(draftNow),Modifier.weight(1f).testTag("thinking-note"),
                                        style=MaterialTheme.typography.bodySmall,color=ConfigMuted)
                                    Row(Modifier.clip(RoundedCornerShape(50)).clickable{customOpen=!customOpen}.testTag("thinking-custom-toggle").padding(horizontal=4.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                        Text(if(showCustom)"收起自定义" else "自定义参数",style=MaterialTheme.typography.bodySmall,color=ConfigMuted,maxLines=1)
                                        val toggleColor=ConfigMuted
                                        val toggleStroke=1.4.dp
                                        Canvas(Modifier.size(10.dp).rotate(if(showCustom)180f else 0f)){
                                            val path=Path().apply{
                                                moveTo(size.width*.22f,size.height*.38f)
                                                lineTo(size.width*.5f,size.height*.68f)
                                                lineTo(size.width*.78f,size.height*.38f)
                                            }
                                            drawPath(path,toggleColor,style=Stroke(width=toggleStroke.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
                                        }
                                    }
                                }
                                AnimatedVisibility(showCustom){
                                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                        CustomThinkingEditor(thinkingCustom, thinkingPair, issue) { raw, pair ->
                                            thinkingCustom = raw
                                            thinkingPair = pair
                                            changed()
                                        }
                                    }
                                }
                            }
                        }
                    }}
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

@Composable
private fun CustomThinkingEditor(raw: String, pair: ThinkingPair?, error: String?,
                                 update: (String, ThinkingPair?) -> Unit) {
    val recovered = remember(raw) { ThinkingPair.from(raw) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("推理参数", style = MaterialTheme.typography.titleSmall)
        SoftTextButton(
            { if (pair == null) update(raw, recovered) else update(pair.editorJson(), null) },
            enabled = pair != null || recovered != null,
            modifier = Modifier.testTag("thinking-switch-format")
        ) { Text(if (pair == null) "字段填写" else "编辑 JSON") }
    }
    if (pair == null) {
        OutlinedTextField(raw, { if (it.length <= 4000 || it.length < raw.length) update(it, null) },
            Modifier.fillMaxWidth().testTag("config-thinking-custom"), minLines = 2, label = { Text("JSON") })
    } else {
        fun change(next: ThinkingPair) { update(next.encode().orEmpty(), next) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(pair.name, { if (it.length <= 4000) change(pair.copy(name = it)) },
                Modifier.weight(1.5f).testTag("thinking-field"), singleLine = true,
                shape = RoundedCornerShape(12.dp), label = { Text("字段名") })
            OutlinedTextField(pair.value, { if (it.length <= 4000) change(pair.copy(value = it)) },
                Modifier.weight(1f).testTag("thinking-value"), singleLine = true,
                shape = RoundedCornerShape(12.dp), label = { Text("值") })
        }
    }
    if (error != null) Text(error, Modifier.testTag("config-thinking-custom-note"),
        style = MaterialTheme.typography.bodySmall, color = ConfigErrorColor)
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
