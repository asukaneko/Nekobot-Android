package app.lianxu.independent

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.listSaver

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lianxu content-first memory browser. Operational metadata lives in details and maintenance. */
@Composable internal fun MemoryExperience(vm:AppState,friend:Friend,navigation:MemoryNavigation){
    val repo=vm.processing;val scope=rememberCoroutineScope()
    val summaryRoles by repo.store.memorySummary.roles.collectAsState();val summarizing=friend.id in summaryRoles
    var memories by remember(friend.id){mutableStateOf(emptyList<StoredMemory>())};var candidates by navigation.candidates
    var reviews by navigation.reviews;var budget by navigation.budget
    var task by remember(friend.id){mutableStateOf<ProcessingRepository.TaskStatus?>(null)}
    var mine by rememberSaveable(friend.id){mutableStateOf(false)}
    var clarity by remember{mutableStateOf(emptyMap<String,Double>())}
    var edges by remember(friend.id,memories){mutableStateOf(emptyList<MemoryRecall.Edge>())}
    LaunchedEffect(memories,vm.processingRevision){
        clarity=repo.memoryUiClarity(memories)
        edges=repo.read{db->visibleSkyEdges(memories,MemoryAssociations(repo).verified(db,friend.id,repo.usableMemories(db,friend.id)))}
    }
    val memoryLists=key(friend.id){listOf(rememberLazyListState(),rememberLazyListState())}

    var detailId by navigation.detailId
    var mode by navigation.mode
    var maintenanceOpen by navigation.maintenanceOpen
    LaunchedEffect(friend.id) { if (vm.maintenanceTarget == friend.id) vm.maintenanceTarget = null }
    var editorSession by rememberSaveable(friend.id){mutableStateOf<String?>(null)}
    var editorTarget by rememberSaveable(friend.id){mutableStateOf<String?>(null)}
    var editorVersion by rememberSaveable(friend.id){mutableIntStateOf(0)}
    var loaded by remember(friend.id){mutableStateOf(false)}
    var busy by remember(friend.id){mutableStateOf(false)};var error by remember(friend.id){mutableStateOf("")}
    fun openEditor(target:StoredMemory?){
        editorTarget=target?.id
        editorVersion=target?.version ?: 0
        editorSession=java.util.UUID.randomUUID().toString()
    }
    var evidence by remember(friend.id){mutableStateOf<StoredMemory?>(null)}
    var sourceRows by remember(friend.id){mutableStateOf<List<SourceDialogue>?>(null)};var sourceEdit by remember(friend.id){mutableStateOf<SourceDialogue?>(null)};var demote by remember(friend.id){mutableStateOf<StoredMemory?>(null)}
    var failure by remember(friend.id){mutableStateOf<MemoryBatchRepository.Failure?>(null)}
    LaunchedEffect(friend.id,vm.processingRevision){
        memories=repo.memories(friend.id)
        loaded=true
        candidates=repo.candidates(friend.id)
        val batches=MemoryBatchRepository(repo)
        reviews=batches.reviews(friend.id)
        budget=repo.coreBudget(friend.id)
        failure=batches.failure(friend.id)
        task=repo.memoryStatus(friend.id)
    }
    fun action(block:suspend()->Unit){if(busy)return;busy=true;error="";scope.launch{try{block();vm.refreshProcessing()}catch(e:CancellationException){throw e}catch(e:Exception){error=processingMessage((e as? ProcessingRejected)?.code?:"FORMAT")}finally{busy=false}}}
    fun back(){if(detailId!=null)detailId=null else if(mode!="browse")mode="browse" else vm.back()}
    fun closeMaintenance(){maintenanceOpen=false;if(navigation.directMaintenance)vm.back()}
    BackHandler(detailId!=null||mode!="browse"){back()}
    val detail=memories.firstOrNull{it.id==detailId}
    var deleting by remember{mutableStateOf<StoredMemory?>(null)}
    var detailMenu by remember{mutableStateOf(false)}
    var dialogue by remember(detailId){mutableStateOf<SourceDialogue?>(null)}
    LaunchedEffect(detail,vm.processingRevision){dialogue=detail?.evidence?.firstOrNull()?.let{e->repo.sources(friend.id).let{memorySourceDialogue(it,e)}}}
    Column(Modifier.fillMaxSize().background(Chrome)){
        if(navigation.inDetail)AppTopBar(if(detailId!=null)"记忆详情" else "待确认",{back()},extra={if(detail!=null)Box{
            TextButton({detailMenu=true},modifier=Modifier.testTag("memory-detail-menu")){Text("⋮")}
            DropdownMenu(detailMenu,{detailMenu=false}){
                DropdownMenuItem({Text(if(detail.core)"改为普通记忆" else "设为核心")},{detailMenu=false;if(detail.core)demote=detail else action{repo.chooseCore(friend.id,detail.id,detail.version,true)}},enabled=!summarizing)
                DropdownMenuItem({Text(if(detail.locked)"解锁" else "锁定")},{detailMenu=false;action{repo.setLock(friend.id,detail.id,!detail.locked)}},enabled=!summarizing,modifier=Modifier.testTag("memory-lock-toggle"))
                DropdownMenuItem({Text("查看来源快照")},{detailMenu=false;evidence=detail})
            }
        }})
        if(summarizing)Text("正在总结记忆，暂不能修改。",Modifier.padding(horizontal=UiSpace.page,vertical=8.dp).testTag("memory-summary-guard"),style=MaterialTheme.typography.bodySmall,color=Muted)
        if(error.isNotEmpty()&&!maintenanceOpen)Text(error,Modifier.padding(horizontal=UiSpace.page,vertical=8.dp),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.error)
        SoftPage(mode to detail?.id,{from,to->if(to.second!=null || from.first=="browse"&&to.first!="browse")1 else -1}){panel->
        val detail=memories.firstOrNull{it.id==panel.second}
        val shownMode=panel.first
        if(detail!=null){
            Column(Modifier.fillMaxSize().padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp)){
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
                    Surface(color=Paper,shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp)){
                        Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            Text(detail.text,style=MaterialTheme.typography.titleLarge)
                            Text(if(detail.manual)"我写的" else "${friend.name}从聊天里记下的",color=Muted,style=MaterialTheme.typography.bodySmall)
                            detail.annualMonthDay?.let{Text("生日 $it",color=Muted,style=MaterialTheme.typography.bodySmall)}
                            detail.dueDate?.let{Text("到期提醒 $it",color=Muted,style=MaterialTheme.typography.bodySmall)}
                        }
                    }
                    Surface(color=Paper,shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp)){
                        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                            Text("记下的时间　"+memoryUiDate(detail.createdAt),style=MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(color=Line)
                            val value=clarity[detail.id]?:100.0
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Text("记得多清楚　● "+memoryUiClarityLabel(value),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(progress={value.toFloat()/100},modifier=Modifier.width(64.dp).background(MaterialTheme.colorScheme.surfaceVariant,androidx.compose.foundation.shape.CircleShape).padding(2.dp),color=GreenText,trackColor=MaterialTheme.colorScheme.surfaceVariant)
                            }
                        }
                    }
                    if(!detail.manual&&detail.evidence.isNotEmpty()){
                        val e=detail.evidence.first()
                        Surface(color=Paper,shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp)){
                            Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Text("来自 "+memoryUiSourceDate(e.sourceAt)+"的聊天",color=Muted,style=MaterialTheme.typography.bodySmall)
                                if(dialogue!=null){
                                    Text(dialogue!!.user.text,Modifier.align(Alignment.End).background(SelectedBackground,androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(14.dp),maxLines=3,overflow=TextOverflow.Ellipsis)
                                    dialogue!!.assistant?.let{Text(it.text,Modifier.align(Alignment.Start).background(Chrome,androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(14.dp),maxLines=3,overflow=TextOverflow.Ellipsis)}
                                }else Text(e.quote.ifBlank{e.snapshot},Modifier.background(Chrome).padding(14.dp),maxLines=3,overflow=TextOverflow.Ellipsis)
                                if(memoryChatIndex(vm.messages,e.source) != null){
                                    HorizontalDivider(color=Line,thickness=.5.dp)
                                    TextButton({scope.launch{if(!vm.jumpToMemoryChat(e.source)){error="那段聊天已经不在了"}}},modifier=Modifier.fillMaxWidth().testTag("memory-jump-chat")){
                                        Text("跳到这段聊天 ›",color=MaterialTheme.colorScheme.primary)
                                    }
                                } else Text("那段聊天已经不在了",color=Muted,style=MaterialTheme.typography.bodySmall)

                            }
                        }
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                if(detail.category.modern)Button({openEditor(detail)},enabled=!summarizing&&!busy,modifier=Modifier.weight(1f).testTag("memory-edit"),colors=ButtonDefaults.buttonColors(containerColor=SelectedBackground,contentColor=GreenText)){Text("修改")}
                    OutlinedButton({deleting=detail},enabled=!summarizing&&!busy,modifier=Modifier.weight(1f).testTag("memory-delete"),border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.error.copy(alpha=.3f)),colors=ButtonDefaults.outlinedButtonColors(containerColor=Paper,contentColor=MaterialTheme.colorScheme.error)){Text("删除")}
                }
            }
        }else if(shownMode=="candidates"){
            // Keep a removed row in composition just long enough to draw its exit.
            var shown by remember(friend.id){mutableStateOf(candidates)}
            LaunchedEffect(candidates){
                val retained=shown.map { old -> candidates.firstOrNull { it.id==old.id } ?: old }
                shown=retained+candidates.filter { fresh -> retained.none { it.id==fresh.id } }
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal=UiSpace.page),verticalArrangement=Arrangement.spacedBy(20.dp)){
                item {
                    Column(Modifier.fillMaxWidth().padding(top=8.dp).background(Paper,backupPanel).padding(16.dp)) {
                        Text("${candidates.size} 条等你确认",style=MaterialTheme.typography.titleMedium)
                        Text("确认前她不会拿这些当依据",style=MaterialTheme.typography.bodySmall,color=Muted)
                    }
                }
                items(shown,key={it.id}){c->
                    val visibility=remember(c.id){MutableTransitionState(true)}
                    val present=candidates.any{it.id==c.id}
                    visibility.targetState=present
                    LaunchedEffect(present){
                        if(!present){snapshotFlow { visibility.isIdle && !visibility.currentState }.first { it };shown=shown.filterNot{it.id==c.id}}
                    }
                    val target=memories.firstOrNull{it.id==c.targetId}
                    var source by rememberSaveable(c.id){mutableStateOf(false)}
                    fun resolve(accept:Boolean){
                        action {
                            repo.resolveCandidate(friend.id,c.id,accept,if(accept) target?.version else null)
                        }
                    }
                    AnimatedVisibility(visibility){
                        Column(Modifier.fillMaxWidth().background(Paper,backupPanel).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            val sourceTone=when { !c.valid -> MaterialTheme.colorScheme.error
                                c.proposed.evidence.isEmpty() -> Muted
                                else -> ConfigSuccess }
                            Row(Modifier.background(sourceTone.copy(alpha=.10f),backupPanel).padding(horizontal=8.dp,vertical=4.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                if(c.valid) ControlIcon("memory",sourceTone,16.dp)
                                else Canvas(Modifier.size(18.dp)) {
                                    val triangle=androidx.compose.ui.graphics.Path().apply {
                                        moveTo(size.width*.5f,size.height*.12f)
                                        lineTo(size.width*.94f,size.height*.86f)
                                        lineTo(size.width*.06f,size.height*.86f)
                                        close()
                                    }
                                    drawPath(triangle,sourceTone,style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                                    drawLine(sourceTone,center.copy(y=size.height*.36f),center.copy(y=size.height*.56f),1.5.dp.toPx())
                                    drawCircle(sourceTone,1.dp.toPx(),center.copy(y=size.height*.70f))
                                }
                                Text(when { !c.valid -> "来源对不上"; c.proposed.evidence.isEmpty() -> "未附原话"; else -> "来源可核对" },
                                    style=MaterialTheme.typography.labelMedium,color=sourceTone)
                            }
                            target?.let {
                                Text("目前记着",color=Muted,style=MaterialTheme.typography.labelMedium)
                                Text(it.text,color=Muted,textDecoration=TextDecoration.LineThrough)
                                Text("↓",color=Muted)
                            }
                            val accent=MaterialTheme.colorScheme.primary
                            Box(Modifier.fillMaxWidth().background(SelectedBackground,backupPanel)){
                                Spacer(Modifier.matchParentSize().drawBehind { drawRect(accent,size=androidx.compose.ui.geometry.Size(2.5.dp.toPx(),size.height)) })
                                Column(Modifier.padding(12.dp)){
                                    Text("建议改成",style=MaterialTheme.typography.labelMedium,color=accent)
                                    Text(c.proposed.text,style=MaterialTheme.typography.bodyLarge)
                                }
                            }
                            Text(c.reason,Modifier.testTag("candidate-state-${c.id}"),style=MaterialTheme.typography.bodySmall,color=Muted)
                            TextButton({source=!source}){Text(if(source)"收起原话来源" else "查看原话来源")}
                            AnimatedVisibility(source){Column {
                                HorizontalDivider(color=Line)
                                c.proposed.evidence.forEach{Text(it.quote,Modifier.padding(vertical=5.dp),color=Muted)}
                                TextButton({evidence=c.proposed}){Text("查看候选来源快照")}
                            }}
                            Row {
                                TextButton({resolve(false)},enabled=!summarizing&&!busy){Text("保留原内容")}
                                TextButton({resolve(true)},enabled=c.valid&&!busy&&!summarizing,modifier=Modifier.testTag("candidate-accept-${c.id}")){Text("采用并人工确认")}
                            }
                        }
                    }
                }
            }
        }else{
            Column(Modifier.fillMaxSize().padding(horizontal=UiSpace.page).testTag("memory-browser")){
                Row(Modifier.fillMaxWidth().padding(top=8.dp).background(Paper, backupPanel)
                    .padding(horizontal=16.dp, vertical=8.dp), verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("共 ${memories.size} 条关于你的事", style=MaterialTheme.typography.titleSmall)
                        Text("${candidates.size} 条提案待确认", style=MaterialTheme.typography.bodySmall, color=Muted)
                    }
                    if (candidates.isNotEmpty()) TextButton({ mode="candidates" },Modifier.testTag("memory-review-shortcut")) { Text("去确认") }
                }
                Row(Modifier.fillMaxWidth().selectableGroup().padding(vertical=10.dp).background(Line.copy(alpha=.35f),androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(4.dp)){
                    listOf(false to "她记下的",true to "我写的").forEach{(value,label)->
                        Box(Modifier.weight(1f).background(softColor(if(mine==value)Paper else androidx.compose.ui.graphics.Color.Transparent),androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).selectable(mine==value,role=androidx.compose.ui.semantics.Role.Tab){mine=value}.testTag(if(value)"memory-tab-mine"else"memory-tab-hers").padding(vertical=12.dp),contentAlignment=Alignment.Center){Text(label,color=softColor(if(mine==value)MaterialTheme.colorScheme.onSurface else Muted))}
                    }
                }
                if(failure!=null&&!summarizing)TextButton({maintenanceOpen=true},modifier=Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer.copy(alpha=.45f),RoundedCornerShape(14.dp)).testTag("memory-failure-banner")){Text("有一段聊天没总结成功　重试 ›",maxLines=1)}
                SoftPage(mine){mine->
                val shown=remember(memories,mine){memories.filter{it.manual==mine}.sortedByDescending{it.createdAt}}
                MemoryTimeline(shown,memories,edges,clarity,candidates.mapNotNull { it.targetId }.toSet(),memoryLists[if(mine)1 else 0],mine,!summarizing,
                    {openEditor(null)},{detailId=it})
                }
            }
        }
        }
    }

    if(maintenanceOpen){
        MemoryMaintenanceSheet(vm,friend.id,task,summarizing,failure,reviews,budget,busy,error,
            onDismiss=::closeMaintenance, onRules={maintenanceOpen=false;vm.open("settings-memory",friend.id)},
            onDemote={demote=it}, onSources={action{sourceRows=repo.sources(friend.id)}}, action=::action)
    }
    deleting?.let{m->AlertDialog({deleting=null},title={Text("删除这条记忆？")},text={Text("删除后，她的记忆里就不会再有这条记录（聊天原话仍会保留）。")},confirmButton={TextButton({action{repo.deleteMemory(friend.id,m.id);deleting=null;detailId=null}},enabled=!summarizing&&!busy,modifier=Modifier.testTag("memory-delete-confirm")){Text("删除",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton({deleting=null}){Text("取消")}})}
    editorSession?.let { session ->
        val target=editorTarget
        val draftTarget=target?.let { MemoryEditTarget(it,editorVersion) }
        val original=memories.firstOrNull { it.id==target }
        key(friend.id,session) {
            if(target==null || loaded){
                var writeConflict by rememberSaveable { mutableStateOf(false) }
                val conflict = when {
                    target == null -> null
                    original == null -> "这条记忆已删除。草稿已保留，可以复制需要的内容。"
                    writeConflict || original.version != editorVersion -> "这条记忆已更新。草稿已保留，可复制需要的修改，重新打开后核对。"
                    else -> null
                }
                MemoryV2Editor(original,target!=null,conflict,{if(!busy)editorSession=null},!summarizing,busy){text,c,a,t,d,l,core,lock,birthday->
                    action {
                        try {
                            repo.manualSave(friend.id,draftTarget,text,c,core,lock,a,t,d,l,birthday)
                            if(editorSession==session)editorSession=null
                        } catch (e: ProcessingRejected) {
                            if (e.code != "MEMORY_EDIT_CONFLICT") throw e
                            writeConflict = true
                        }
                    }
                }
            }
        }
    }
    demote?.let{m->AlertDialog({demote=null},title={Text("改为普通记忆？")},text={Text("只取消核心标记，保留正文、来源和锁定状态。")},confirmButton={TextButton({action{repo.chooseCore(friend.id,m.id,m.version,false);demote=null}},enabled=!summarizing,modifier=Modifier.testTag("core-demote-confirm")){Text("确认改为普通")}},dismissButton={TextButton({demote=null}){Text("取消")}})}
    evidence?.let { memory ->
        val close={evidence=null}
        BackupSheet("来源快照","已编辑或撤回的来源仅作快照。",close,footer={BackupCancel(close,label="关闭")}) {
            if(!memory.category.modern)Text("原分类：${memory.category.label}",color=Muted)
            if(memory.evidence.isEmpty())Text("人工记录，没有模型原话证据。",color=Muted)
            memory.evidence.forEach { entry ->
                SheetPanel {
                    Text(when(entry.side){"image"->"图片或视频观察（非用户原话）";"user"->"用户原话";else->"角色原话"},style=MaterialTheme.typography.titleSmall,color=Ink)
                    Text(entry.snapshot,color=Ink)
                    Text("来源 ${entry.source.turnId} · 修订 ${entry.source.version}",style=MaterialTheme.typography.labelSmall,color=Muted)
                }
            }
        }
    }
    sourceRows?.let { rows ->
        val close={sourceRows=null}
        BackupSheet("聊天原话","",close,footer={BackupCancel(close,label="关闭")}) {
            if(rows.isEmpty())Text("还没有聊天原话。",color=Muted)
            rows.forEach { dialogue ->
                SheetPanel {
                    Text("我",style=MaterialTheme.typography.labelLarge,color=GreenText)
                    Text(dialogue.user.text,color=Ink)
                    dialogue.assistant?.let {
                        HorizontalDivider(color=Line,thickness=.5.dp)
                        Text(friend.name,style=MaterialTheme.typography.labelLarge,color=GreenText)
                        Text(it.text,color=Ink)
                    }
                    OutlinedButton({sourceRows=null;sourceEdit=dialogue},Modifier.align(Alignment.End),border=BorderStroke(1.dp,Line)) {Text("编辑 / 撤回原话",color=Ink)}
                }
            }
        }
    }
    sourceEdit?.let{s->SourceEditor(repo,s,{sourceEdit=null}){impact->action{SourceChanges(repo).confirm(impact);sourceEdit=null}}}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MemoryMaintenanceSheet(
    vm: AppState, role: String, task: ProcessingRepository.TaskStatus?, summarizing: Boolean,
    failure: MemoryBatchRepository.Failure?, reviews: List<MemoryBatchRepository.Review>,
    budget: CoreBudgetState?, busy: Boolean, error: String, onDismiss: () -> Unit,
    onRules: () -> Unit, onDemote: (StoredMemory) -> Unit, onSources: () -> Unit,
    action: (suspend () -> Unit) -> Unit
) {
    val repo = vm.processing
    val rules by produceState<MemoryRules?>(null, repo, vm.processingRevision) { value = repo.memoryRules().first }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var goalDraft by rememberSaveable { mutableStateOf<String?>(null) }
    val goal = goalDraft ?: budget?.goal?.toString().orEmpty()
    val policy = ProcessingPolicy(coreGoal = goal.toIntOrNull() ?: 0)
    // A double tap on Retry must not cancel the same job when this button switches to Stop.
    var starting by remember { mutableStateOf(false) }
    val doubleTapTimeout = LocalViewConfiguration.current.doubleTapTimeoutMillis
    LaunchedEffect(starting) { if (starting) { delay(doubleTapTimeout); starting = false } }
    val running = summarizing || task?.state == "RUNNING" || task?.state == "WAITING"
    val needsReview = reviews.any { !it.acknowledged }
    val retry = failure != null || task?.state == "FAILED"
    val status = when {
        task?.state == "WAITING" -> "等待重试"
        running -> "正在总结…"
        needsReview -> "待核对"
        failure != null -> "待重试"
        task?.error == "CANCELLED" -> "已停止"
        retry -> "待重试"
        task == null -> "读取中…"
        task.state == "ARCHIVED" -> "已归档"
        task.state == "PENDING" || task.state == "PREPARED" -> "待总结"
        else -> taskDescription(task)
    }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    fun tone(light: Long, night: Long) = Color(if (dark) night else light)
    val paper = tone(0xFFFBF8F2, 0xFF231F1B)
    val ink = tone(0xFF2D261F, 0xFFEFE7DC)
    val muted = tone(0xFF6E6355, 0xFFA19586)
    val line = tone(0xFFE4DACB, 0xFF342E28)
    val handle = tone(0xFF8D8071, 0xFF827668)
    val green = tone(0xFF3F6B4E, 0xFF7DAC8B)
    val greenSoft = tone(0xFFE5F0E7, 0xFF283A2E)
    val red = tone(0xFFB04439, 0xFFE2867B)
    val redSoft = tone(0xFFF7E4E1, 0xFF3D2825)
    val (badgeInk, badgePaper) = when {
        running -> tone(0xFF8E5B28, 0xFFE2B17A) to tone(0xFFF5EADA, 0xFF3B2E21)
        needsReview || retry -> red to redSoft
        else -> green to greenSoft
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = paper, contentColor = ink, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        scrimColor = tone(0x611C1611, 0x8F060504),
        dragHandle = { Spacer(Modifier.padding(top = 10.dp, bottom = 14.dp).size(36.dp, 4.dp)
            .background(handle, RoundedCornerShape(2.dp))) }
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("总结与维护", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(status, Modifier.testTag("memory-task-status").background(badgePaper, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 3.dp), color = badgeInk, style = MaterialTheme.typography.labelMedium)
            }
            if (failure != null && !summarizing) {
                Text(memoryFailureText(failure), Modifier.fillMaxWidth().testTag("memory-batch-failure")
                    .background(redSoft, RoundedCornerShape(12.dp)).padding(12.dp), color = red, style = MaterialTheme.typography.bodySmall)
            }
            val detail = when {
                !running && task?.state == "FAILED" -> taskDescription(task)
                task?.state == "WAITING" -> taskDescription(task)
                else -> ""
            }
            if (detail.isNotEmpty()) Text(detail, Modifier.testTag("memory-task-detail"), color = muted, style = MaterialTheme.typography.bodySmall)
            val actionError = error.ifEmpty { vm.error }
            if (actionError.isNotEmpty() && actionError != detail) Text(actionError, color = red, style = MaterialTheme.typography.bodySmall)
            reviews.forEach { review ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("这条内容在总结记忆后被改动", style = MaterialTheme.typography.titleSmall)
                    Text(review.current.text)
                    Text("保留当前版本，不跳过来源检查或完整回执。", color = muted, style = MaterialTheme.typography.bodySmall)
                    if (review.acknowledged) Text("已确认，重试后补齐回执。", color = green) else TextButton(
                        onClick = { action { MemoryBatchRepository(repo).keepCurrent(role, review.batchId, review.current.id, review.current.version) } },
                        enabled = !running && !busy, modifier = Modifier.testTag("batch-keep-${review.current.id}")
                    ) { Text("保留当前版本，允许本批继续", color = green) }
                }
            }
            Button(
                onClick = {
                    if (running) vm.cancelProcessing(role) else {
                        starting = true
                        vm.retryMemory(role)
                    }
                },
                enabled = !starting && (running || (task != null && !busy && !needsReview)),
                modifier = Modifier.fillMaxWidth().testTag(if (running) "memory-stop" else "memory-retry"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (running) redSoft else green,
                    contentColor = if (running) red else tone(0xFFFFFFFF, 0xFF162219))
            ) { Text(if (running) "停止任务" else if (retry) "重新总结" else "立即总结记忆") }
            if (budget?.overGoal == true) {
                Text("核心超过维护目标。人工、锁定及进行中的批次保留，请核对后选择；没有静默截断。",
                    Modifier.testTag("core-budget-warning"), color = muted, style = MaterialTheme.typography.bodySmall)
                budget.entries.forEach { entry ->
                    Column {
                        Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                        TextButton({ onDemote(entry) }, enabled = !running && !busy,
                            modifier = Modifier.testTag("core-demote-${entry.id}")) { Text("改为普通记忆", color = green) }
                    }
                }
            }
            Surface(shape = RoundedCornerShape(15.dp), color = tone(0xFFF4EFE6, 0xFF1B1815),
                contentColor = ink, border = BorderStroke(0.5.dp, line)) {
                Column {
                    MaintenanceRow("记忆规则", rules?.let { "${it.recentRounds} / ${it.summaryRounds} ›" } ?: "…", muted,
                        Modifier.testTag("memory-rules-open"), onClick = onRules)
                    HorizontalDivider(thickness = 0.5.dp, color = line)
                    MaintenanceRow("高级维护", budget?.let { "核心 ${it.used}/${it.goal} ${if (advanced) "⌄" else "›"}" } ?: "…",
                        muted, Modifier.testTag("core-budget-status")) { advanced = !advanced }
                    if (advanced) {
                        val focus = LocalFocusManager.current
                        HorizontalDivider(thickness = 0.5.dp, color = line)
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(goal, { goalDraft = it.take(5) }, Modifier.weight(1f).testTag("memory-core-goal"),
                                    label = { Text("核心记忆维护目标（Token）", style = MaterialTheme.typography.bodySmall) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                                    shape = RoundedCornerShape(11.dp), enabled = budget != null && !running)
                                Button({
                                    focus.clearFocus()
                                    action {
                                        repo.savePolicy(role, repo.policy(role).first.copy(coreGoal = policy.coreGoal))
                                        repo.maintainCore(role)
                                    }
                                },
                                    enabled = policy.valid() && budget != null && !busy && !running,
                                    shape = RoundedCornerShape(11.dp), colors = ButtonDefaults.buttonColors(containerColor = greenSoft, contentColor = green)
                                ) { Text("保存") }
                            }
                            if (budget != null && !policy.valid()) Text("请输入 100 到 10000 之间的整数。", color = red, style = MaterialTheme.typography.bodySmall)
                            TextButton(onSources, enabled = !busy, modifier = Modifier.testTag("processing-sources")) {
                                Text("查看原始聊天来源记录 ›", color = muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun MaintenanceRow(label: String, value: String, muted: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, color = muted, style = MaterialTheme.typography.bodySmall)
    }
}

internal fun lifeLabel(life:MemoryLife)=when(life){MemoryLife.ACTIVE->"进行中";MemoryLife.COMPLETED->"已完成";MemoryLife.CANCELLED->"已取消";MemoryLife.RETRACTED->"已撤回"}
@Composable private fun MemoryV2Editor(old:StoredMemory?,editing:Boolean,conflict:String?,dismiss:()->Unit,editable:Boolean,saving:Boolean,save:(String,MemoryCategory,MemoryAbout,List<String>,String,MemoryLife,Boolean,Boolean,String?)->Unit){
    var text by rememberSaveable{mutableStateOf(old?.text.orEmpty())};var category by rememberSaveable{mutableStateOf(old?.category?:MemoryCategory.STATE_FACT)};var about by rememberSaveable{mutableStateOf(old?.about?:MemoryAbout.USER)}
    var tags by rememberSaveable(stateSaver=listSaver<List<String>,String>(save={it},restore={it.toList()})){
        mutableStateOf(old?.tags.orEmpty().toList())
    }
    var draft by rememberSaveable(stateSaver=TextFieldValue.Saver){mutableStateOf(TextFieldValue())}
    fun consume(next:TextFieldValue, finish:Boolean=false) {
        draft=next
        if(next.composition!=null)return
        val split=if(finish)next.text.length else next.text.indexOfLast { it in ",，;；\n" }
        if(split<0)return
        try {
            tags=MemoryFacets.parseTags((tags+next.text.substring(0,split)).joinToString("，"))
            draft=TextFieldValue(if(finish)"" else next.text.substring(split+1),selection=androidx.compose.ui.text.TextRange(if(finish)0 else (next.selection.end-split-1).coerceIn(0,next.text.length-split-1)))
        } catch(_:IllegalArgumentException){ /* Keep invalid text editable; Save reports the rule. */ }
    };var due by rememberSaveable{mutableStateOf(old?.dueDate.orEmpty())};var life by rememberSaveable{mutableStateOf(old?.life?:MemoryLife.ACTIVE)}
    var birthday by rememberSaveable{mutableStateOf(old?.annualMonthDay.orEmpty())}
    var core by rememberSaveable{mutableStateOf(old?.core?:false)};var lock by rememberSaveable{mutableStateOf(old?.locked?:true)};var menu by remember{mutableStateOf(false)};var lifeMenu by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")}
    val savedText = if (conflict != null && old != null) "当前保存的正文\n${old.text}" else ""
    BackupSheet(if(editing)"编辑记忆" else "记下一件小事",savedText,dismiss,footer={
        if (conflict != null) Text(conflict, color=MaterialTheme.colorScheme.error, style=MaterialTheme.typography.bodySmall)
        BackupActions(dismiss,"保存","memory-save",enabled=editable&&!saving&&conflict==null&&text.isNotBlank()){
            val parsed=try { MemoryFacets.parseTags((tags+draft.text).joinToString("，")) }
            catch(_:IllegalArgumentException){error="主题标签最多 12 项，每项最多 24 个字符。";return@BackupActions}
            try { MemoryFacets.dueDate(due) }
            catch(_:java.time.DateTimeException){error="到期提醒请输入有效日期，格式为 YYYY-MM-DD。";return@BackupActions}
            try { if(birthday.isNotBlank())MemoryDates.monthDay(birthday) }
            catch(_:IllegalArgumentException){error="年度生日请输入有效月日，格式为 MM-DD。";return@BackupActions}
            catch(_:java.time.DateTimeException){error="年度生日请输入有效月日，格式为 MM-DD。";return@BackupActions}
            error=""
            save(text,category,about,parsed,due,life,core,lock,birthday.takeUnless{it==old?.annualMonthDay.orEmpty()})
        }
    }) {
        SheetPanel { AppField(text,{text=it.take(8000)},"记忆内容","memory-text",minLines=4) }
        Column(Modifier.fillMaxWidth().background(Chrome,backupPanel)) {
            Box {
                SheetSettingRow("分类："+category.label,Modifier.testTag("memory-category-picker")){menu=true}
                DropdownMenu(menu,{menu=false}) { MemoryCategory.entries.filter{it.modern}.forEach { c ->
                    DropdownMenuItem({Text(c.label)},{category=c;menu=false},modifier=Modifier.testTag("category-option-${c.name}"))
                } }
            }
            HorizontalDivider(color=Line,thickness=.5.dp)
            Box {
                SheetSettingRow("状态："+lifeLabel(life)){lifeMenu=true}
                DropdownMenu(lifeMenu,{lifeMenu=false}) { MemoryLife.entries.forEach { l ->
                    DropdownMenuItem({Text(lifeLabel(l))},{life=l;lifeMenu=false},modifier=Modifier.testTag("life-${l.name}"))
                } }
            }
        }
        Text("关于谁",style=MaterialTheme.typography.labelLarge);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MemoryAbout.entries.forEach{a->MemoryChoice(about==a,{about=a},{Text(a.label)},modifier=Modifier.testTag("about-${a.name}").heightIn(min=48.dp))}}
        SheetPanel {
            Text("主题标签",style=MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                tags.forEach{tag->InputChip(selected=true,onClick={tags=tags-tag},label={Text(tag)},trailingIcon={Text("×")})}
            }
            OutlinedTextField(draft,{consume(it)},Modifier.fillMaxWidth().testTag("memory-tags"),placeholder={Text("输入标签，回车添加")},
                singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={consume(draft.copy(composition=null),true)}))
        }
        AppField(birthday,{birthday=it.take(5)},"年度生日 MM-DD（可空，不猜年份）","memory-birthday",true)
        AppField(due,{due=it.take(10)},"到期提醒 YYYY-MM-DD（可空）","memory-due",true)
        Text("到期只提醒，不会自动完成。双方也只属于当前AI。",style=MaterialTheme.typography.bodySmall,color=Muted)
        SheetPanel {
            MemoryEditorSwitch("核心记忆","memory-core",core){core=it}
            HorizontalDivider(color=Line,thickness=.5.dp)
            MemoryEditorSwitch("锁定","memory-lock",lock){lock=it}
        }
        if(!editable)Text("正在总结记忆，结束或停止后可保存；草稿保留。",style=MaterialTheme.typography.bodySmall,color=Muted)
        if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun MemoryEditorSwitch(label:String,tag:String,checked:Boolean,change:(Boolean)->Unit){
    val ink=remember { InkAction() }
    Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Switch){ink.change(it,change)}.testTag(tag),
        verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f))
        LianxuInkSwitch(checked,null,action=ink)
    }
}

@Composable private fun MemoryChoice(selected:Boolean,onClick:()->Unit,label:@Composable ()->Unit,modifier:Modifier=Modifier){
    FilterChip(selected,onClick,label,modifier=modifier.padding(vertical=2.dp),shape=androidx.compose.foundation.shape.RoundedCornerShape(20.dp),border=BorderStroke(.5.dp,if(selected)GreenText.copy(alpha=.3f) else Line),colors=FilterChipDefaults.filterChipColors(selectedContainerColor=SelectedBackground,selectedLabelColor=GreenText))
}


@Composable
private fun MemoryClarityDot(level:Int,size:Int){
    val shape=androidx.compose.foundation.shape.CircleShape
    val fill=GreenText.copy(alpha=listOf(1f,.7f,.4f,.12f)[level])
    Box(Modifier.size(size.dp).background(fill,shape).then(if(level==3) Modifier.border(1.dp,GreenText.copy(alpha=.4f),shape) else Modifier))
}
