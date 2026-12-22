package app.lianxu.independent

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.listSaver

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class MemoryNavigation(
    val detailId: MutableState<String?>,
    val mode: MutableState<String>,
    val vectorsReturn: MutableState<String?>,
    val starMapReturn: MutableState<String>,
    val directMaintenance: Boolean
) {
    val atRoot get() = detailId.value == null && (mode.value == "browse" || (mode.value == "vectors" && vectorsReturn.value == null))
    val inDetail get() = !atRoot
    val candidates = mutableStateOf(emptyList<ProcessingRepository.Candidate>())
    val reviews = mutableStateOf(emptyList<MemoryBatchRepository.Review>())
    val budget = mutableStateOf<CoreBudgetState?>(null)
}

@Composable private fun rememberMemoryNavigation(role: String, openMaintenance: Boolean, initialMode: String? = null): MemoryNavigation {
    val direct = rememberSaveable(role) { openMaintenance }
    val detail = rememberSaveable(role) { mutableStateOf<String?>(null) }
    val initialVectorsReturn = if (initialMode == "vectors-from-manage") "manage" else null
    val initialResolvedMode = when {
        initialMode == "vectors-from-manage" -> "vectors"
        initialMode != null -> initialMode
        direct -> "manage"
        else -> "browse"
    }
    val mode = rememberSaveable(role) { mutableStateOf(initialResolvedMode) }
    val vectorsReturn = rememberSaveable(role) { mutableStateOf<String?>(initialVectorsReturn) }
    val starMapReturn = rememberSaveable(role) { mutableStateOf("browse") }
    return remember(role) { MemoryNavigation(detail, mode, vectorsReturn, starMapReturn, direct) }
}

/** Standalone top-level Memory & Vector hub for a character. */
@Composable internal fun MemoryHubScreen(vm: AppState, roleId: String) {
    val friend = vm.friends.firstOrNull { it.id == roleId } ?: return
    val requestedMemoryMode = remember(friend.id) { vm.takeMemoryEntryMode() }
    val navigation = rememberMemoryNavigation(friend.id, vm.maintenanceTarget == friend.id, requestedMemoryMode)
    MemoryExperience(vm, friend, navigation, active = true)
}

@Composable private fun MemoryHubTabs(
    mode: String,
    onSelectList: () -> Unit,
    onSelectStarMap: () -> Unit,
    onSelectVectors: () -> Unit
) {
    Column(Modifier.fillMaxWidth().background(Chrome)) {
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            val listActive = mode == "browse"
            val vectorsActive = mode == "vectors"
            listOf(
                Triple("记忆", "memory-hub-tab-list", listActive to onSelectList),
                Triple("✦ 星图", "memory-hub-tab-starmap", false to onSelectStarMap),
                Triple("向量", "memory-hub-tab-vectors", vectorsActive to onSelectVectors)
            ).forEach { (label, tag, pair) ->
                val (active, onClick) = pair
                Column(
                    Modifier.weight(1f)
                        .selectable(active, role = Role.Tab, onClick = onClick)
                        .testTag(tag)
                        .heightIn(min = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        label,
                        color = softColor(if (active) Ink else if (tag == "memory-hub-tab-starmap") GreenText else Muted),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.size(24.dp, 2.dp)
                            .background(if (active) GreenText else Color.Transparent, CircleShape)
                    )
                }
            }
        }
        HorizontalDivider(thickness = .5.dp, color = Line.copy(alpha = .55f))
    }
}

/** Lianxu content-first memory browser. Operational metadata lives in details and maintenance. */
@Composable internal fun MemoryExperience(vm:AppState,friend:Friend,navigation:MemoryNavigation,active:Boolean=true){
    val repo=vm.processing;val scope=rememberCoroutineScope()
    val summaryRoles by repo.store.memorySummary.roles.collectAsState();val summarizing=friend.id in summaryRoles
    val summaryProgress by repo.store.memorySummary.progress.collectAsState()
    val vectorStates by vm.vectorBackfillStates.collectAsState()
    val starMapState by vm.starMapState.collectAsState()
    val vectorState=vectorStates[friend.id]
    val vectorAvailable=vectorState?.let{it.configured&&it.indexed>0}==true
    var memories by remember(friend.id){mutableStateOf(emptyList<StoredMemory>())};var candidates by navigation.candidates
    var reviews by navigation.reviews;var budget by navigation.budget
    var task by remember(friend.id){mutableStateOf<ProcessingRepository.TaskStatus?>(null)}
    var clarity by remember{mutableStateOf(emptyMap<String,Double>())}
    var edges by remember(friend.id,memories){mutableStateOf(emptyList<MemoryRecall.Edge>())}
    LaunchedEffect(memories,vm.processingRevision){
        clarity=repo.memoryUiClarity(memories)
        edges=repo.read{db->visibleSkyEdges(memories,MemoryAssociations(repo).verified(db,friend.id,repo.usableMemories(db,friend.id)))}
    }
    val memoryLists=key(friend.id){listOf(rememberLazyListState(),rememberLazyListState(),rememberLazyListState(),rememberLazyListState())}
    var memoryFilter by rememberSaveable(friend.id){mutableIntStateOf(0)}
    var query by rememberSaveable(friend.id){mutableStateOf("")}
    var candidatesReturn by rememberSaveable(friend.id){mutableStateOf("browse")}
    var candidateIndex by rememberSaveable(friend.id){mutableIntStateOf(0)}
    var semanticMode by rememberSaveable(friend.id){mutableStateOf(false)}
    var semanticQuery by remember(friend.id){mutableStateOf("")}
    var semanticScores by remember(friend.id){mutableStateOf<Map<String,Double>?>(null)}
    var semanticJob by remember(friend.id){mutableStateOf<Job?>(null)}
    var semanticRunning by remember(friend.id){mutableStateOf(false)}
    val semanticCache=remember(friend.id){QueryEmbeddingCache()}
    DisposableEffect(friend.id){onDispose{semanticJob?.cancel()}}
    LaunchedEffect(friend.id,vm.processingRevision,active){
        if(active)vm.refreshVectorStatus(friend.id)
    }
    LaunchedEffect(active,friend.id){
        if(!active){
            semanticJob?.cancel();semanticJob=null;semanticScores=null;semanticQuery="";semanticRunning=false
        }
    }
    fun cancelSemanticSearch(){
        semanticJob?.cancel();semanticJob=null;semanticScores=null;semanticQuery="";semanticRunning=false
    }
    fun triggerSemanticSearch(){
        val q=query.trim()
        if(q.isEmpty()||!vectorAvailable)return
        semanticJob?.cancel()
        semanticRunning=true
        val job=scope.launch{
            try{
                val scores=vm.vectorIndex().searchScores(friend.id,q,semanticCache)
                if(query.trim()==q){semanticScores=scores;semanticQuery=q}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(query.trim()==q){semanticScores=emptyMap();semanticQuery=q}}
            finally{
                if(semanticJob===kotlinx.coroutines.currentCoroutineContext()[Job]){semanticJob=null;semanticRunning=false}
            }
        }
        semanticJob=job
    }

    var detailId by navigation.detailId
    var mode by navigation.mode
    var vectorsReturn by navigation.vectorsReturn
    var starMapReturn by navigation.starMapReturn
    var similarAnchorId by rememberSaveable(friend.id){mutableStateOf<String?>(null)}
    var detailStack by rememberSaveable(friend.id,stateSaver=listSaver<List<String>,String>(save={it},restore={it.toList()})){mutableStateOf(emptyList<String>())}
    var starMapPageIndex by rememberSaveable(friend.id){mutableIntStateOf(0)}
    var starMapSelectedId by rememberSaveable(friend.id){mutableStateOf<String?>(null)}
    var starMapDirectoryOpen by rememberSaveable(friend.id){mutableStateOf(false)}
    LaunchedEffect(friend.id,mode,detailId,vm.processingRevision,vectorState?.configured,vectorState?.indexed,vectorState?.indexable,starMapState.epoch){
        if(mode=="starmap"&&detailId==null)vm.ensureStarMap(friend.id)
    }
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
    fun restoreStackEntry(entry:String){
        if(entry.startsWith("S|")){detailId=null;mode="similar";similarAnchorId=entry.removePrefix("S|")}
        else if(entry.startsWith("D|")){
            val rest=entry.removePrefix("D|");val sep=rest.indexOf('|')
            mode=if(sep>=0)rest.substring(0,sep) else "browse"
            detailId=if(sep>=0)rest.substring(sep+1) else rest
        }else detailId=null
    }
    fun back(){
        when{
            detailId!=null->{
                val top=detailStack.lastOrNull()
                if(top!=null){
                    detailStack=detailStack.dropLast(1)
                    restoreStackEntry(top)
                }else{
                    detailId=null
                    if(mode=="similar"){mode="browse";similarAnchorId=null}
                }
            }
            mode=="similar"->{
                val top=detailStack.lastOrNull()
                if(top!=null){
                    detailStack=detailStack.dropLast(1)
                    restoreStackEntry(top)
                }else{
                    val anchor=similarAnchorId
                    similarAnchorId=null;detailId=anchor;mode="browse"
                }
            }
            mode=="candidates"->mode=candidatesReturn.ifBlank{"browse"}
            mode=="starmap"->{
                if(starMapDirectoryOpen)starMapDirectoryOpen=false
                else{starMapDirectoryOpen=false;starMapSelectedId=null;mode=starMapReturn.ifBlank{"browse"}}
            }
            mode=="vectors"->{
                val ret=vectorsReturn
                if(ret!=null){vectorsReturn=null;mode=ret}
                else vm.back()
            }
            mode=="manage"->{vectorsReturn=null;mode="browse";if(navigation.directMaintenance)vm.back()}
            mode!="browse"->mode="browse"
            else->vm.back()
        }
    }
    BackHandler(navigation.inDetail){back()}
    val detail=memories.firstOrNull{it.id==detailId}
    val safeCandidateIdx=if(candidates.isEmpty())0 else candidateIndex.coerceIn(0,candidates.lastIndex)
    var deleting by remember{mutableStateOf<StoredMemory?>(null)}
    var detailMenu by remember{mutableStateOf(false)}
    var dialogue by remember(detailId){mutableStateOf<SourceDialogue?>(null)}
    LaunchedEffect(detail,vm.processingRevision){dialogue=detail?.evidence?.firstOrNull()?.let{e->repo.sources(friend.id).let{memorySourceDialogue(it,e)}}}
    val cosmicHost=mode=="starmap"
    Column(Modifier.fillMaxSize().background(if(cosmicHost)Color(0xFF030610) else Chrome)){
        val topTitle=when{detail!=null->"记忆详情";mode=="manage"->"记忆管理";mode=="candidates"->"待确认";mode=="vectors"->"向量建档";mode=="starmap"->"记忆星图";mode=="similar"->"意思相近的回忆";else->"记忆与向量"}
        if(navigation.atRoot){
            val attention=reviews.any{!it.acknowledged}||budget?.overGoal==true||candidates.isNotEmpty()
            Column(Modifier.testTag("memory-hub-header")){
                AppTopBar("${friend.name} · 记忆",{vm.back()}){
                    SoftTextButton(onClick={mode="manage"},modifier=Modifier.testTag("memory-maintenance")){
                        Text(if(attention)"管理 •" else "管理")
                    }
                }
                MemoryHubTabs(
                    mode=mode,
                    onSelectList={vectorsReturn=null;mode="browse"},
                    onSelectStarMap={starMapReturn=if(mode=="vectors")"vectors" else "browse";starMapDirectoryOpen=false;starMapSelectedId=null;mode="starmap"},
                    onSelectVectors={vectorsReturn=null;mode="vectors"}
                )
            }
        }else if(!cosmicHost)AppTopBar(topTitle,{back()},extra={
            when{
                detail!=null->Box{
                    SoftTextButton({detailMenu=true},modifier=Modifier.testTag("memory-detail-menu")){Text("⋮")}
                    DropdownMenu(detailMenu,{detailMenu=false}){
                        DropdownMenuItem({Text(if(detail.core)"改为普通记忆" else "设为核心")},{detailMenu=false;if(detail.core)demote=detail else action{repo.chooseCore(friend.id,detail.id,detail.version,true)}},enabled=!summarizing)
                        DropdownMenuItem({Text(if(detail.locked)"解锁" else "锁定")},{detailMenu=false;action{repo.setLock(friend.id,detail.id,!detail.locked)}},enabled=!summarizing,modifier=Modifier.testTag("memory-lock-toggle"))
                        DropdownMenuItem({Text("查看来源快照")},{detailMenu=false;evidence=detail})
                    }
                }
                mode=="candidates"&&candidates.isNotEmpty()->Text(
                    "${safeCandidateIdx+1} / ${candidates.size}",
                    Modifier.padding(end=12.dp),
                    color=Muted,
                    style=MaterialTheme.typography.labelMedium
                )
            }
        })
        if(summarizing)Text("正在总结记忆，暂不能修改。",Modifier.padding(horizontal=UiSpace.page,vertical=8.dp).testTag("memory-summary-guard"),style=MaterialTheme.typography.bodySmall,color=if(cosmicHost)Color(0xFFB8CAE8) else Muted)
        if(error.isNotEmpty()&&mode!="manage")Text(error,Modifier.padding(horizontal=UiSpace.page,vertical=8.dp),style=MaterialTheme.typography.bodyMedium,color=if(cosmicHost)Color(0xFFF0A29A) else MaterialTheme.colorScheme.error)
        SoftPage(mode to detail?.id,{from,to->if(to.second!=null || from.first=="browse"&&to.first!="browse" || from.first=="manage"&&to.first=="vectors" || from.first=="vectors"&&to.first=="starmap")1 else -1}){panel->
        val detail=memories.firstOrNull{it.id==panel.second}
        val shownMode=panel.first
        if(detail!=null && shownMode=="starmap"){
            val similarHits by produceState<List<SimilarMemoryHit>?>(null,detail.id,detail.version,detail.text,vectorState?.configured,vectorState?.indexed){
                value=null
                value=runCatching{withContext(Dispatchers.Default){vm.vectorIndex().similarMemories(friend.id,detail,limit=5)}}.getOrDefault(emptyList())
            }
            val firstEv=detail.evidence.firstOrNull()
            StarMapCosmicDetailScreen(
                memory=detail,
                clarityValue=clarity[detail.id]?:100.0,
                dialogue=dialogue,
                canJumpChat=firstEv!=null&&memoryChatIndex(vm.messages,firstEv.source)!=null,
                similarHits=similarHits,
                editable=!summarizing,
                busy=busy,
                onBack={back()},
                onToggleCore={if(detail.core)demote=detail else action{repo.chooseCore(friend.id,detail.id,detail.version,true)}},
                onToggleLock={action{repo.setLock(friend.id,detail.id,!detail.locked)}},
                onOpenSnapshot={evidence=detail},
                onJumpChat={src->scope.launch{if(!vm.jumpToMemoryChat(src)){error="那段聊天已经不在了"}}},
                onOpenCompanion={target->
                    detailStack=detailStack+("D|starmap|${detail.id}")
                    detailId=target.id
                },
                onEdit={openEditor(detail)},
                onDelete={deleting=detail}
            )
        }else if(detail!=null){
            MemoryDetailPanel(
                vm=vm,
                friend=friend,
                detail=detail,
                clarity=clarity,
                dialogue=dialogue,
                vectorState=vectorState,
                summarizing=summarizing,
                busy=busy,
                scope=scope,
                onOpenSimilar={
                    detailStack=detailStack+("D|$mode|${detail.id}")
                    similarAnchorId=detail.id
                    mode="similar"
                    detailId=null
                },
                onEdit={openEditor(detail)},
                onDelete={deleting=detail},
                onMessage={error=it},
            )
        }else if(shownMode=="candidates"){
            MemoryCandidatesPanel(
                role=friend.id,
                candidates=candidates,
                memories=memories,
                safeCandidateIdx=safeCandidateIdx,
                summarizing=summarizing,
                busy=busy,
                repo=repo,
                action=::action,
                onCandidateIndex={candidateIndex=it},
                onEvidence={evidence=it},
            )
        }else if(shownMode=="manage"){
            MemoryManageScreen(vm,friend.id,task,summarizing,failure,reviews,budget,busy,error,summaryProgress[friend.id],candidates,
                vectorState=vectorState,
                onVectors={vectorsReturn="manage";mode="vectors"},
                onRules={vm.openMemoryRules(friend.id,navigation.directMaintenance)},
                onCandidates={candidatesReturn="manage";mode="candidates"},
                onSources={action{sourceRows=repo.sources(friend.id)}},
                onGotoCore={memoryFilter=1;query="";vectorsReturn=null;mode="browse"},
                action=::action)
        }else if(shownMode=="vectors"){
            VectorBackfillPage(vm,friend.id,vectorState,onGotoConfig={vm.openVectorModelConfig(friend.id,navigation.directMaintenance,vectorsReturn=="manage")},
                onStarMap={starMapReturn="vectors";starMapDirectoryOpen=false;starMapSelectedId=null;mode="starmap"})
        }else if(shownMode=="starmap"){
            MemoryStarMapScreen(
                vm=vm,friend=friend,memories=memories,state=starMapState,
                pageIndex=starMapPageIndex,
                onPageChange={index->
                    val count=starMapState.book?.pages?.size?:0
                    if(count>0){starMapPageIndex=index.coerceIn(0,count-1);starMapSelectedId=null;starMapDirectoryOpen=false}
                },
                onLocatePage={index->
                    val count=starMapState.book?.pages?.size?:0
                    if(count>0)starMapPageIndex=index.coerceIn(0,count-1)
                },
                selectedId=starMapSelectedId,onSelectedIdChange={starMapSelectedId=it},
                directoryOpen=starMapDirectoryOpen,onDirectoryOpenChange={starMapDirectoryOpen=it},
                onOpenDetail={memory->detailId=memory.id},
                onGotoVectors={starMapDirectoryOpen=false;starMapSelectedId=null;mode="vectors"},
                onGotoConfig={vm.openVectorModelConfig(friend.id,navigation.directMaintenance,vectorsReturn=="manage")},
                onBack={back()}
            )
        }else if(shownMode=="similar"){
            MemorySimilarPanel(
                vm=vm,
                role=friend.id,
                memories=memories,
                similarAnchorId=similarAnchorId,
                vectorState=vectorState,
                onOpenHit={hitId->
                    detailStack=detailStack+("S|${similarAnchorId.orEmpty()}")
                    detailId=hitId
                },
            )
        }else{
            MemoryBrowsePanel(
                memories=memories,
                candidates=candidates,
                edges=edges,
                clarity=clarity,
                memoryLists=memoryLists,
                memoryFilter=memoryFilter,
                onMemoryFilterChange={memoryFilter=it},
                query=query,
                onQueryChange={query=it},
                semanticMode=semanticMode,
                onSemanticModeChange={semanticMode=it},
                semanticQuery=semanticQuery,
                semanticScores=semanticScores,
                semanticRunning=semanticRunning,
                vectorAvailable=vectorAvailable,
                summarizing=summarizing,
                busy=busy,
                budget=budget,
                failure=failure,
                onCancelSemanticSearch={cancelSemanticSearch()},
                onTriggerSemanticSearch={triggerSemanticSearch()},
                onAddMemory={openEditor(null)},
                onOpenCandidates={candidatesReturn="browse";mode="candidates"},
                onOpenManage={mode="manage"},
                onOpenMemory={id->detailStack=emptyList();similarAnchorId=null;detailId=id},
                onDemote={demote=it},
            )
        }
        }
    }

    deleting?.let{m->AlertDialog({deleting=null},title={Text("删除这条记忆？")},text={Text("删除后，她的记忆里就不会再有这条记录（聊天原话仍会保留）。")},confirmButton={SoftTextButton({action{repo.deleteMemory(friend.id,m.id);deleting=null;detailId=null;detailStack=emptyList()}},enabled=!summarizing&&!busy,modifier=Modifier.testTag("memory-delete-confirm")){Text("删除",color=MaterialTheme.colorScheme.error)}},dismissButton={SoftTextButton({deleting=null}){Text("取消")}})}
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
    demote?.let{m->AlertDialog({demote=null},title={Text("改为普通记忆？")},text={Text("只取消核心标记，保留正文、来源和锁定状态。")},confirmButton={SoftTextButton({action{repo.chooseCore(friend.id,m.id,m.version,false);demote=null}},enabled=!summarizing,modifier=Modifier.testTag("core-demote-confirm")){Text("确认改为普通")}},dismissButton={SoftTextButton({demote=null}){Text("取消")}})}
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
                    SoftOutlinedButton({sourceRows=null;sourceEdit=dialogue},Modifier.align(Alignment.End),border=BorderStroke(1.dp,Line)) {Text("编辑 / 撤回原话",color=Ink)}
                }
            }
        }
    }
    sourceEdit?.let{s->SourceEditor(repo,s,{sourceEdit=null}){impact->action{SourceChanges(repo).confirm(impact);sourceEdit=null}}}
}
@Composable
private fun MemoryDetailPanel(
    vm: AppState,
    friend: Friend,
    detail: StoredMemory,
    clarity: Map<String, Double>,
    dialogue: SourceDialogue?,
    vectorState: VectorBackfillState?,
    summarizing: Boolean,
    busy: Boolean,
    scope: CoroutineScope,
    onOpenSimilar: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val similarHits by produceState<List<SimilarMemoryHit>>(emptyList(),detail.id,detail.version,detail.text,vectorState?.configured,vectorState?.indexed){
        value=runCatching{withContext(Dispatchers.Default){vm.vectorIndex().similarMemories(friend.id,detail)}}.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp)){
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Surface(color=Paper,shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp)){
                Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text(detail.text,style=MaterialTheme.typography.titleLarge)
                    Text(when{
                        detail.manual&&detail.evidence.isEmpty()->"我亲手写的"
                        detail.evidence.isNotEmpty()&&detail.manual->"${friend.name}从聊天里记下的 · 已人工确认保护"
                        else->"${friend.name}从聊天里记下的"
                    },color=Muted,style=MaterialTheme.typography.bodySmall)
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
            if(detail.evidence.isNotEmpty()){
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
                            SoftTextButton({scope.launch{if(!vm.jumpToMemoryChat(e.source)){onMessage("那段聊天已经不在了")}}},modifier=Modifier.fillMaxWidth().testTag("memory-jump-chat")){
                                Text("跳到这段聊天 ›",color=MaterialTheme.colorScheme.primary)
                            }
                        } else Text("那段聊天已经不在了",color=Muted,style=MaterialTheme.typography.bodySmall)

                    }
                }
            }
            if(similarHits.isNotEmpty()){
                Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),color=Paper,
                    modifier=Modifier.fillMaxWidth().clickable(role=Role.Button){onOpenSimilar()}.testTag("memory-similar-entry")){
                    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically){
                        Text("意思相近的回忆 · ${similarHits.size} 条 ›",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=Ink)
                    }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        if(detail.category.modern)SoftButton({onEdit()},enabled=!summarizing&&!busy,modifier=Modifier.weight(1f).testTag("memory-edit"),colors=ButtonDefaults.buttonColors(containerColor=SelectedBackground,contentColor=GreenText)){Text("修改")}
            SoftOutlinedButton({onDelete()},enabled=!summarizing&&!busy,modifier=Modifier.weight(1f).testTag("memory-delete"),border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.error.copy(alpha=.3f)),colors=ButtonDefaults.outlinedButtonColors(containerColor=Paper,contentColor=MaterialTheme.colorScheme.error)){Text("删除")}
        }
    }
}

@Composable
private fun MemoryCandidatesPanel(
    role: String,
    candidates: List<ProcessingRepository.Candidate>,
    memories: List<StoredMemory>,
    safeCandidateIdx: Int,
    summarizing: Boolean,
    busy: Boolean,
    repo: ProcessingRepository,
    action: (suspend () -> Unit) -> Unit,
    onCandidateIndex: (Int) -> Unit,
    onEvidence: (StoredMemory) -> Unit,
) {
    val dark=MaterialTheme.colorScheme.surface.luminance()<0.5f
    val oldInk=if(dark)Color(0xFF938A7E) else Color(0xFF9B9184)
    val arrowColor=if(dark)Color(0xFF7D7366) else Color(0xFFB5AA9B)
    val underlineColor=if(dark)Color(0xFF453D35) else Color(0xFFD7CEC0)
    val keepBorder=if(dark)Color(0xFF3E3730) else Color(0xFFDFD6C8)
    val useBg=if(dark)Color(0xFF24362B) else Color(0xFFE4EFE6)
    val useBorder=if(dark)Color(0xFF375240) else Color(0xFFC6DCCB)
    val useInk=if(dark)Color(0xFF9CD0AB) else Color(0xFF2F5B3E)
    if(candidates.isEmpty()){
        Box(Modifier.fillMaxSize().padding(28.dp),contentAlignment=Alignment.Center){
            Text("已全部确认完",color=Muted,style=MaterialTheme.typography.bodyMedium)
        }
    }else{
        val idx=safeCandidateIdx
        val c=candidates[idx]
        val target=memories.firstOrNull{it.id==c.targetId}
        var source by rememberSaveable(c.id){mutableStateOf(false)}
        val isRetract=c.proposed.life==MemoryLife.RETRACTED
        val keepLabel=if(target!=null)"保留原样" else "忽略"
        val acceptLabel=when{
            isRetract->"确认撤回"
            target!=null->"采用新版"
            else->"记下这条"
        }
        fun resolve(accept:Boolean){
            action {
                repo.resolveCandidate(role,c.id,accept,if(accept) target?.version else null)
            }
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal=22.dp,vertical=16.dp).testTag("memory-candidates-page"),
            verticalArrangement=Arrangement.SpaceBetween
        ){
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(0.dp)
            ){
                Spacer(Modifier.height(14.dp))
                if(target!=null){
                    Text(
                        target.text,
                        color=oldInk,
                        style=MaterialTheme.typography.bodyLarge.copy(
                            fontSize=14.5.sp,
                            lineHeight=25.sp,
                            textDecoration=TextDecoration.LineThrough
                        )
                    )
                    Box(
                        Modifier.fillMaxWidth().padding(vertical=18.dp),
                        contentAlignment=Alignment.Center
                    ){
                        Canvas(Modifier.size(16.dp,22.dp)){
                            val cx=size.width*.5f
                            val stroke=Stroke(width=1.55.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
                            drawLine(arrowColor,Offset(cx,2.dp.toPx()),Offset(cx,19.dp.toPx()),strokeWidth=stroke.width,cap=StrokeCap.Round)
                            val head=Path().apply {
                                moveTo(3.5.dp.toPx(),14.5.dp.toPx())
                                lineTo(cx,19.5.dp.toPx())
                                lineTo(12.5.dp.toPx(),14.5.dp.toPx())
                            }
                            drawPath(head,arrowColor,style=stroke)
                        }
                    }
                }
                Text(
                    if(isRetract)"将撤回并移除这条记忆" else c.proposed.text,
                    color=Ink,
                    style=MaterialTheme.typography.bodyLarge.copy(fontSize=16.sp,lineHeight=28.sp)
                )
                if(!isRetract && target!=null && c.proposed.life!=target.life){
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "状态将改为：${lifeLabel(c.proposed.life)}",
                        color=Muted,
                        style=MaterialTheme.typography.bodySmall
                    )
                }
                if(!c.valid){
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "来源对不上",
                        Modifier.testTag("candidate-state-${c.id}"),
                        color=MaterialTheme.colorScheme.error,
                        style=MaterialTheme.typography.labelMedium
                    )
                }
                Spacer(Modifier.height(22.dp))
                if(c.proposed.evidence.isNotEmpty() || !c.valid){
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .clickable(role=Role.Button){source=!source}
                            .drawBehind {
                                val y=size.height-1.dp.toPx()
                                drawLine(underlineColor,Offset(0f,y),Offset(size.width,y),strokeWidth=1.dp.toPx())
                            }
                            .padding(vertical=3.dp)
                    ){
                        Text(
                            if(source)"收起原话" else "查看原话",
                            color=Muted,
                            style=MaterialTheme.typography.bodySmall.copy(fontSize=13.sp)
                        )
                    }
                    AnimatedVisibility(source){
                        Column(Modifier.padding(top=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            if(c.proposed.evidence.isEmpty()){
                                Text("未附聊天原话",color=Muted,style=MaterialTheme.typography.bodySmall)
                            }else{
                                c.proposed.evidence.forEach{ev->
                                    Text(
                                        "“${ev.quote.ifBlank{ev.snapshot}}”",
                                        color=Muted,
                                        style=MaterialTheme.typography.bodySmall.copy(lineHeight=21.sp)
                                    )
                                }
                            }
                            Text(
                                "查看来源快照",
                                Modifier.clip(RoundedCornerShape(6.dp))
                                    .clickable(role=Role.Button){onEvidence(c.proposed)}
                                    .padding(vertical=4.dp),
                                color=GreenText,
                                style=MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(candidates.size>1){
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement=Arrangement.SpaceBetween,
                        verticalAlignment=Alignment.CenterVertically
                    ){
                        Text(
                            "‹ 上一条",
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable(enabled=idx>0,role=Role.Button){onCandidateIndex((idx-1).coerceAtLeast(0))}
                                .padding(horizontal=6.dp,vertical=4.dp),
                            color=if(idx>0)Muted else Muted.copy(alpha=.3f),
                            style=MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "下一条 ›",
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable(enabled=idx<candidates.lastIndex,role=Role.Button){onCandidateIndex((idx+1).coerceAtMost(candidates.lastIndex))}
                                .padding(horizontal=6.dp,vertical=4.dp),
                            color=if(idx<candidates.lastIndex)Muted else Muted.copy(alpha=.3f),
                            style=MaterialTheme.typography.labelMedium
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    val keepEnabled=!summarizing&&!busy
                    val acceptEnabled=c.valid&&!busy&&!summarizing
                    Surface(
                        shape=RoundedCornerShape(12.dp),
                        color=Paper,
                        border=BorderStroke(1.dp,keepBorder),
                        modifier=Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable(enabled=keepEnabled,role=Role.Button){resolve(false)}
                    ){
                        Box(Modifier.fillMaxWidth().padding(vertical=12.dp),contentAlignment=Alignment.Center){
                            Text(
                                keepLabel,
                                color=if(keepEnabled)Ink.copy(alpha=.78f) else Muted.copy(alpha=.45f),
                                style=MaterialTheme.typography.labelLarge.copy(fontWeight=FontWeight.Medium)
                            )
                        }
                    }
                    Surface(
                        shape=RoundedCornerShape(12.dp),
                        color=if(acceptEnabled)useBg else Paper,
                        border=BorderStroke(1.dp,if(acceptEnabled)useBorder else keepBorder),
                        modifier=Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable(enabled=acceptEnabled,role=Role.Button){resolve(true)}
                            .testTag("candidate-accept-${c.id}")
                    ){
                        Box(Modifier.fillMaxWidth().padding(vertical=12.dp),contentAlignment=Alignment.Center){
                            Text(
                                acceptLabel,
                                color=if(acceptEnabled)useInk else Muted.copy(alpha=.42f),
                                style=MaterialTheme.typography.labelLarge.copy(fontWeight=FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemorySimilarPanel(
    vm: AppState,
    role: String,
    memories: List<StoredMemory>,
    similarAnchorId: String?,
    vectorState: VectorBackfillState?,
    onOpenHit: (String) -> Unit,
) {
    val anchor=memories.firstOrNull{it.id==similarAnchorId}
    val hits by produceState<List<SimilarMemoryHit>?>(null,anchor?.id,anchor?.version,anchor?.text,vectorState?.configured,vectorState?.indexed){
        val target=anchor
        value=null
        value=if(target==null)emptyList() else runCatching{withContext(Dispatchers.Default){vm.vectorIndex().similarMemories(role,target,limit=5)}}.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page)
        .testTag("memory-similar-page"),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),color=Paper){
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("参考这条记忆",style=MaterialTheme.typography.labelSmall,color=Muted)
                Text(anchor?.text.orEmpty(),Modifier.testTag("memory-similar-anchor"),style=MaterialTheme.typography.bodyMedium,color=Ink,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        val loadedHits=hits
        if(loadedHits==null){
            Text("正在查找意思相近的记忆…",Modifier.padding(horizontal=4.dp),color=Muted,style=MaterialTheme.typography.bodySmall)
        }else if(loadedHits.isEmpty())Text("还没有找到更多意思相近的记忆。",Modifier.padding(horizontal=4.dp),color=Muted,style=MaterialTheme.typography.bodySmall)
        else loadedHits.forEach{hit->
            val percent=(hit.score*100).let{it.toInt()+if(it-it.toInt()>=0.5)1 else 0}.coerceIn(0,100)
            Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),color=Paper,
                modifier=Modifier.fillMaxWidth().clickable(role=Role.Button){onOpenHit(hit.memory.id)}.testTag("similar-memory-${hit.memory.id}")){
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(hit.memory.text,style=MaterialTheme.typography.bodyLarge,color=Ink,maxLines=4,overflow=TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("${hit.memory.category.label} · ${memoryUiDate(hit.memory.memoryDisplayTime())}",
                            Modifier.weight(1f),color=Muted,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text("$percent% 相似 ›",color=GreenText,style=MaterialTheme.typography.labelMedium,maxLines=1)
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryBrowsePanel(
    memories: List<StoredMemory>,
    candidates: List<ProcessingRepository.Candidate>,
    edges: List<MemoryRecall.Edge>,
    clarity: Map<String, Double>,
    memoryLists: List<LazyListState>,
    memoryFilter: Int,
    onMemoryFilterChange: (Int) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    semanticMode: Boolean,
    onSemanticModeChange: (Boolean) -> Unit,
    semanticQuery: String,
    semanticScores: Map<String, Double>?,
    semanticRunning: Boolean,
    vectorAvailable: Boolean,
    summarizing: Boolean,
    busy: Boolean,
    budget: CoreBudgetState?,
    failure: MemoryBatchRepository.Failure?,
    onCancelSemanticSearch: () -> Unit,
    onTriggerSemanticSearch: () -> Unit,
    onAddMemory: () -> Unit,
    onOpenCandidates: () -> Unit,
    onOpenManage: () -> Unit,
    onOpenMemory: (String) -> Unit,
    onDemote: (StoredMemory) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal=UiSpace.page).testTag("memory-browser")){
        val focusManager=LocalFocusManager.current
        val keyboard=LocalSoftwareKeyboardController.current
        val searchFocus=remember{FocusRequester()}
        val coreDark=MaterialTheme.colorScheme.surface.luminance()<0.5f
        val coreBg=if(coreDark)Color(0xFF382D20) else Color(0xFFF6ECD9)
        val coreFg=if(coreDark)Color(0xFFDEB274) else Color(0xFFA67B3E)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.weight(1f).heightIn(min=42.dp).clip(RoundedCornerShape(50)).background(Paper)
                .border(.5.dp,Line.copy(alpha=.55f),RoundedCornerShape(50))
                .testTag("memory-search-capsule")
                .pointerInput(searchFocus){detectTapGestures(onTap={searchFocus.requestFocus();keyboard?.show()})}
                .padding(start=12.dp,end=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ControlIcon("search",Muted,16.dp)
                Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart){
                    if(query.isEmpty())Text(if(memories.isNotEmpty())"搜索 ${memories.size} 条记忆…" else "搜索记忆…",
                        color=Muted.copy(alpha=.68f),style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                    BasicTextField(query,{next->
                        val value=next.take(80)
                        if(value!=query){onQueryChange(value);if(semanticMode)onCancelSemanticSearch()}
                    },Modifier.fillMaxWidth().focusRequester(searchFocus).testTag("memory-search"),singleLine=true,
                        textStyle=MaterialTheme.typography.bodyMedium.copy(color=Ink),cursorBrush=SolidColor(GreenText),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                        keyboardActions=KeyboardActions(onSearch={if(semanticMode)onTriggerSemanticSearch();focusManager.clearFocus();keyboard?.hide()}))
                }
                if(query.isNotEmpty())Box(Modifier.size(32.dp).clip(CircleShape).clickable(role=Role.Button){onQueryChange("");onCancelSemanticSearch()}
                    .testTag("memory-search-clear").semantics{contentDescription="清除搜索"},contentAlignment=Alignment.Center){
                    Text("×",color=Muted,style=MaterialTheme.typography.titleMedium)
                }
            }
            if(vectorAvailable){
                val selected=semanticMode
                val dark=MaterialTheme.colorScheme.surface.luminance()<0.5f
                val bg=if(selected)(if(dark)Color(0xFF26352B) else Color(0xFFE5F0E7)) else Paper
                val fg=if(selected)(if(dark)Color(0xFF9ED0AC) else Color(0xFF3F6B4E)) else Muted
                Box(Modifier.heightIn(min=40.dp).clip(RoundedCornerShape(50)).background(bg)
                    .border(.5.dp,if(selected)(if(dark)Color(0xFF3B5342) else Color(0xFFBFD8C4)) else Line.copy(alpha=.55f),RoundedCornerShape(50))
                    .clickable(role=Role.Button){
                        if(semanticMode){onSemanticModeChange(false);onCancelSemanticSearch()}
                        else{onSemanticModeChange(true);if(query.trim().isNotEmpty())onTriggerSemanticSearch()}
                    }.testTag("memory-search-semantic-toggle")
                    .semantics{contentDescription="按意思搜索";stateDescription=if(selected)"已开启按意思搜索" else "当前按字面筛选"},
                    contentAlignment=Alignment.Center){
                    Text(if(selected)"按意思" else "字面",Modifier.padding(horizontal=9.dp,vertical=8.dp),color=fg,style=MaterialTheme.typography.labelSmall,maxLines=1)
                }
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled=!summarizing,role=Role.Button){onAddMemory()}
                .testTag("memory-add").semantics{contentDescription="写一条想让她记住的事"},contentAlignment=Alignment.Center){
                Box(Modifier.size(36.dp).clip(CircleShape).background(Paper).border(.5.dp,Line.copy(alpha=.55f),CircleShape),contentAlignment=Alignment.Center){
                    ControlIcon("plus",GreenText,16.dp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(top=2.dp,bottom=4.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf(0 to "全部",1 to "★ 核心",2 to "她记下的",3 to "我写的").forEach{(value,label)->
                val selected=memoryFilter==value
                val shape=RoundedCornerShape(50)
                val bg=if(selected){if(value==1)coreBg else Paper}else Color.Transparent
                val fg=if(selected){if(value==1)coreFg else Ink}else Muted
                Box(Modifier.clip(shape).background(bg,shape)
                    .then(if(selected&&value==1)Modifier else Modifier.border(.5.dp,if(selected)Line else Line.copy(alpha=.5f),shape))
                    .selectable(selected,role=Role.Tab){onMemoryFilterChange(value)}
                    .testTag(when(value){0->"memory-tab-all";1->"memory-filter-core";2->"memory-tab-hers";else->"memory-tab-mine"})
                    .heightIn(min=36.dp).padding(horizontal=14.dp),contentAlignment=Alignment.Center){
                    Text(label,color=fg,style=MaterialTheme.typography.labelMedium,maxLines=1)
                }
            }
        }
        val budgetNow=budget
        if(memoryFilter==1&&budgetNow!=null){
            val over=budgetNow.overGoal
            Row(Modifier.fillMaxWidth().padding(top=4.dp).clip(RoundedCornerShape(10.dp)).background(coreBg).padding(horizontal=10.dp,vertical=6.dp)
                .testTag("core-budget-strip"),verticalAlignment=Alignment.CenterVertically){
                if(over)Text("核心容量有点满（${budgetNow.used} / ${budgetNow.goal}）· 可直接取消核心",
                    Modifier.weight(1f).testTag("core-budget-warning"),color=coreFg,style=MaterialTheme.typography.labelSmall,maxLines=2)
                else{
                    Text("核心容量 ${budgetNow.used} / ${budgetNow.goal}",Modifier.weight(1f),color=coreFg,style=MaterialTheme.typography.labelSmall,maxLines=1)
                    Text("点卡片可管理核心",color=coreFg.copy(alpha=.78f),style=MaterialTheme.typography.labelSmall,maxLines=1)
                }
            }
        }
        if(candidates.isNotEmpty())Row(Modifier.fillMaxWidth().padding(top=4.dp).clip(RoundedCornerShape(10.dp))
            .clickable(role=Role.Button){onOpenCandidates()}.testTag("memory-review-shortcut").padding(horizontal=8.dp,vertical=6.dp),
            verticalAlignment=Alignment.CenterVertically){
            Text("${candidates.size} 条待确认 · 去确认 ›",color=GreenText,style=MaterialTheme.typography.labelMedium)
        }
        if(failure!=null&&!summarizing)Row(Modifier.fillMaxWidth().padding(top=4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha=.45f)).clickable(role=Role.Button){onOpenManage()}
            .testTag("memory-failure-banner").padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
            Text("有一段聊天没总结成功　重试 ›",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelMedium,maxLines=1)
        }
        val trimmedQuery=query.trim()
        val terms=remember(query){memorySearchTerms(query)}
        val filtered=remember(memories,memoryFilter,query){filterMemories(memories,memoryFilter,query)}
        val scoresForQuery=if(semanticMode&&trimmedQuery.isNotEmpty()&&semanticQuery==trimmedQuery)semanticScores else null
        val semanticPending=semanticMode&&trimmedQuery.isNotEmpty()&&scoresForQuery==null
        val semanticWaiting=semanticPending&&semanticRunning
        val semanticPrompt=semanticPending&&!semanticRunning
        val semanticHits=if(scoresForQuery!=null)remember(memories,memoryFilter,scoresForQuery){semanticSearchResults(memories,memoryFilter,scoresForQuery)} else emptyList()
        val displayed=when{semanticPending->emptyList();scoresForQuery!=null->semanticHits.map{it.first};else->filtered}
        val scoreMap=if(scoresForQuery!=null)semanticHits.associate{it.first.id to it.second} else null
        val semanticEmpty=scoresForQuery!=null
        val emptyText=when{
            semanticWaiting->"正在按意思查找…"
            semanticPrompt->"点键盘搜索，按意思查找「$trimmedQuery」"
            semanticEmpty->"没有找到意思相近的记忆"
            filtered.isEmpty()&&trimmedQuery.isNotEmpty()->"没有找到「$trimmedQuery」相关的记忆"
            memoryFilter==1->"还没有设为核心的记忆"
            memoryFilter==3->"写下希望记住的小事。"
            else->"还没有记下什么，多聊聊吧"
        }
        val trySemantic=!semanticMode&&trimmedQuery.isNotEmpty()&&filtered.isEmpty()&&vectorAvailable
        MemoryTimeline(displayed,memories,edges,clarity,candidates.mapNotNull{it.targetId}.toSet(),memoryLists[memoryFilter],
            memoryFilter==3,!summarizing&&!busy,{onOpenMemory(it)},query=trimmedQuery,
            searchTerms=if(semanticEmpty||semanticPending)emptyList() else terms,scoreById=scoreMap,
            emptyActionLabel=when{
                trySemantic->"试试按意思搜「$trimmedQuery」›"
                semanticPrompt&&vectorAvailable->"按意思搜「$trimmedQuery」›"
                else->null
            },
            onEmptyAction={
                if(trySemantic){onSemanticModeChange(true);onTriggerSemanticSearch()}
                else if(semanticPrompt&&vectorAvailable){focusManager.clearFocus();keyboard?.hide();onTriggerSemanticSearch()}
            },
            emptyText=emptyText,
            showCoreDemote=memoryFilter==1&&budget?.overGoal==true,onDemote=onDemote)
    }
}

@Composable private fun MemoryManageScreen(
    vm: AppState, role: String, task: ProcessingRepository.TaskStatus?, summarizing: Boolean,
    failure: MemoryBatchRepository.Failure?, reviews: List<MemoryBatchRepository.Review>,
    budget: CoreBudgetState?, busy: Boolean, error: String, progress: MemorySummaryGuard.Progress? = null,
    candidates: List<ProcessingRepository.Candidate>,
    vectorState: VectorBackfillState?,
    onVectors: () -> Unit,
    onRules: () -> Unit, onCandidates: () -> Unit, onSources: () -> Unit, onGotoCore: () -> Unit,
    action: (suspend () -> Unit) -> Unit
) {
    val repo = vm.processing
    val rules by produceState<MemoryRules?>(null, repo, vm.processingRevision) { value = repo.memoryRules().first }
    var goalDialog by rememberSaveable { mutableStateOf(false) }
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
    val green = tone(0xFF3F6B4E, 0xFF7DAC8B)
    val greenSoft = tone(0xFFE5F0E7, 0xFF283A2E)
    val red = tone(0xFFB04439, 0xFFE2867B)
    val redSoft = tone(0xFFF7E4E1, 0xFF3D2825)
    val gold = tone(0xFFA67B3E, 0xFFDEB274)
    val goldSoft = tone(0xFFF6ECD9, 0xFF382D20)
    val (badgeInk, badgePaper) = when {
        running -> tone(0xFF8E5B28, 0xFFE2B17A) to tone(0xFFF5EADA, 0xFF3B2E21)
        needsReview || retry -> red to redSoft
        else -> green to greenSoft
    }
    val detail = when {
        !running && task?.state == "FAILED" -> taskDescription(task)
        task?.state == "WAITING" -> taskDescription(task)
        else -> ""
    }
    val actionError = error.ifEmpty { vm.error }
    val vectorStatusText=when{
        vectorState==null->"…"
        vectorState.running->"补建中 ${vectorPercent(vectorState.indexed,vectorState.indexable)}% ›"
        !vectorState.configured->"未配置 ›"
        vectorState.indexed>=vectorState.indexable->"已全部建档 ›"
        else->"${vectorCount(vectorState.indexed)} / ${vectorCount(vectorState.indexable)} ›"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = UiSpace.page)
        .testTag("memory-manage"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("整理与容量", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ink)
            Row(Modifier.background(badgePaper, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).background(badgeInk, CircleShape))
                Text(status, Modifier.testTag("memory-task-status"), color = badgeInk, style = MaterialTheme.typography.labelMedium)
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = paper, contentColor = ink, border = BorderStroke(.5.dp, line)) {
            Column {
                val actionEnabled = !starting && (running || (task != null && !busy && !needsReview))
                Row(Modifier.fillMaxWidth().clickable(enabled = actionEnabled, role = Role.Button) {
                    if (running) vm.cancelProcessing(role) else {
                        starting = true
                        vm.retryMemory(role)
                    }
                }.testTag(if (running) "memory-stop" else "memory-retry").heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (running) "停止本次总结" else if (retry) "重新总结" else "立即总结记忆",
                            style = MaterialTheme.typography.bodyMedium, color = ink)
                        Text(if (running) "正在后台整理较早的对话，现在照常聊天不受影响。" else "把最近的聊天整理成长期记忆，随时可停。",
                            style = MaterialTheme.typography.labelSmall, color = muted)
                    }
                    Text(if (running) "停止" else "开始 ›", color = if (running) red else green,
                        style = MaterialTheme.typography.labelLarge)
                }
                if (running && progress != null) {
                    val doneRounds = (progress.initialPendingRounds - progress.remainingAfterBatch - progress.batchRounds).coerceAtLeast(0)
                    val fraction = (doneRounds.toFloat() / progress.initialPendingRounds.coerceAtLeast(1)).coerceIn(0.08f, 0.95f)
                    Surface(shape = RoundedCornerShape(14.dp), color = tone(0xFFFFFFFF, 0xFF2B2621), contentColor = ink,
                        border = BorderStroke(1.dp, line), modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                            .testTag("memory-summary-progress")) {
                        Column(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    if (progress.batchRounds > 0) "正在总结第 ${progress.batchIndex} 批（本批 ${progress.batchRounds} 轮）" else "正在准备第 ${progress.batchIndex} 批…",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = ink
                                )
                                if (progress.completedBatches > 0) Text(
                                    "已落库 ${progress.completedBatches} 批",
                                    Modifier.background(greenSoft, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                                    color = green, style = MaterialTheme.typography.labelSmall
                                ) else Text(
                                    "第 ${progress.batchIndex} 批",
                                    Modifier.background(badgePaper, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                                    color = badgeInk, style = MaterialTheme.typography.labelSmall
                                )
                            }
                            LinearProgressIndicator(progress = { fraction },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                color = badgeInk, trackColor = line)
                            Text(
                                when {
                                    progress.remainingAfterBatch > 0 && progress.completedBatches > 0 -> "前面 ${progress.completedBatches} 批记忆已写入列表 · 本批完成后剩余约 ${progress.remainingAfterBatch} 轮待整理"
                                    progress.remainingAfterBatch > 0 -> "本批完成后剩余约 ${progress.remainingAfterBatch} 轮待整理 · 每完 1 批立刻更新记忆列表"
                                    else -> "本批完成后即可追平近期窗口 · 完成后自动更新列表"
                                },
                                color = muted, style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                if (failure != null && !summarizing) {
                    HorizontalDivider(thickness = .5.dp, color = line)
                    Text(memoryFailureText(failure), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).testTag("memory-batch-failure")
                        .background(redSoft, RoundedCornerShape(12.dp)).padding(12.dp), color = red, style = MaterialTheme.typography.bodySmall)
                }
                if (detail.isNotEmpty()) Text(detail, Modifier.padding(horizontal = 14.dp, vertical = 6.dp).testTag("memory-task-detail"),
                    color = muted, style = MaterialTheme.typography.bodySmall)
                if (actionError.isNotEmpty() && actionError != detail) Text(actionError,
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = red, style = MaterialTheme.typography.bodySmall)
                if (reviews.isNotEmpty()) {
                    HorizontalDivider(thickness = .5.dp, color = line)
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        reviews.forEach { review ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("这条内容在总结记忆后被改动", style = MaterialTheme.typography.titleSmall, color = ink)
                                Text(review.current.text, color = ink)
                                Text("保留当前版本，不跳过来源检查或完整回执。", color = muted, style = MaterialTheme.typography.bodySmall)
                                if (review.acknowledged) Text("已确认，重试后补齐回执。", color = green)
                                else SoftTextButton(
                                    onClick = { action { MemoryBatchRepository(repo).keepCurrent(role, review.batchId, review.current.id, review.current.version) } },
                                    enabled = !running && !busy, modifier = Modifier.testTag("batch-keep-${review.current.id}")
                                ) { Text("保留当前版本，允许本批继续", color = green) }
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = .5.dp, color = line)
                MaintenanceRow("记忆总结规则", rules?.let { if (it.adaptiveContext) "自适应 ›" else "${it.recentRounds} / ${it.summaryRounds} ›" } ?: "…",
                    muted, Modifier.testTag("memory-rules-open"), onClick = onRules)
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = paper, contentColor = ink, border = BorderStroke(.5.dp, line)) {
            Column {
                Row(Modifier.fillMaxWidth().clickable(enabled = budget != null, role = Role.Button) {
                    goalDraft = null
                    goalDialog = true
                }.testTag("core-budget-status").heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("核心记忆容量上限", style = MaterialTheme.typography.bodyMedium, color = ink)
                        Text(budget?.let { "当前已用 ${it.used} / ${it.goal} Token" } ?: "当前读取中…",
                            color = if (budget?.overGoal == true) gold else muted, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("调整 ›", color = muted, style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(thickness = .5.dp, color = line)
                MaintenanceRow("向量建档", vectorStatusText, muted, Modifier.testTag("memory-vector-entry"),
                    subtitle = "把记忆存入本地向量库，支持按意思搜索与相似回忆", onClick = onVectors)
                HorizontalDivider(thickness = .5.dp, color = line)
                MaintenanceRow("原始聊天来源记录", "查看 ›", muted, Modifier.testTag("processing-sources"), onClick = onSources)
                if (candidates.isNotEmpty()) {
                    HorizontalDivider(thickness = .5.dp, color = line)
                    MaintenanceRow("待确认提案", "${candidates.size} 条 ›", muted, Modifier.testTag("memory-candidates"), onClick = onCandidates)
                }
            }
        }
        if (budget?.overGoal == true) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(goldSoft).clickable(role = Role.Button, onClick = onGotoCore)
                .testTag("manage-goto-core").padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("去「★ 核心」查看并取消部分核心 ›", color = gold, style = MaterialTheme.typography.labelMedium)
            }
        }
        Text("核心记忆不再塞在这里——回到记忆页点「★ 核心」即可直接浏览、搜索或取消核心。",
            Modifier.padding(horizontal = 4.dp), color = muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
    }
    if (goalDialog) {
        AlertDialog(onDismissRequest = { goalDialog = false }, title = { Text("核心记忆容量上限") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(goal, { goalDraft = it.take(5) }, Modifier.fillMaxWidth().testTag("memory-core-goal"),
                    label = { Text("核心记忆维护目标（Token）", style = MaterialTheme.typography.bodySmall) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    shape = RoundedCornerShape(11.dp), enabled = budget != null && !running)
                if (budget != null && !policy.valid()) Text("请输入 100 到 10000 之间的整数。", color = red, style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = {
            SoftTextButton({
                goalDialog = false
                action {
                    repo.savePolicy(role, repo.policy(role).first.copy(coreGoal = policy.coreGoal))
                    repo.maintainCore(role)
                }
            }, enabled = policy.valid() && budget != null && !busy && !running, modifier = Modifier.testTag("memory-core-save")) { Text("保存") }
        }, dismissButton = { SoftTextButton({ goalDialog = false }) { Text("取消") } })
    }
}

@Composable private fun MaintenanceRow(label: String, value: String, muted: Color, modifier: Modifier, subtitle: String? = null, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) Text(subtitle, color = muted, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(value, color = if (subtitle != null) GreenText else muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable private fun VectorBackfillPage(vm:AppState,role:String,state:VectorBackfillState?,onGotoConfig:()->Unit,onStarMap:()->Unit){
    val dark=MaterialTheme.colorScheme.surface.luminance()<0.5f
    fun tone(light:Long,night:Long)=Color(if(dark)night else light)
    val paper=tone(0xFFFBF8F2,0xFF231F1B)
    val ink=tone(0xFF2D261F,0xFFEFE7DC)
    val muted=tone(0xFF6E6355,0xFFA19586)
    val line=tone(0xFFE4DACB,0xFF342E28)
    val green=tone(0xFF3F6B4E,0xFF7DAC8B)
    val greenSoft=tone(0xFFE5F0E7,0xFF283A2E)
    val red=tone(0xFFB04439,0xFFE2867B)
    val redSoft=tone(0xFFF7E4E1,0xFF3D2825)
    val metric=tone(0xFFFFFFFF,0xFF2B2621)
    if(state==null){
        Box(Modifier.fillMaxSize().testTag("memory-vector-page"),contentAlignment=Alignment.Center){
            Text("正在读取本地向量进度…",color=muted,style=MaterialTheme.typography.bodyMedium)
        }
        return
    }
    var meteredAccepted by rememberSaveable(role){mutableStateOf(false) }
    var showMeteredDialog by rememberSaveable(role){mutableStateOf(false) }
    val complete=state.configured&&state.indexed>=state.indexable
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=UiSpace.page)
        .testTag("memory-vector-page"),verticalArrangement=Arrangement.spacedBy(16.dp)){
        Spacer(Modifier.height(4.dp))
        Surface(shape=RoundedCornerShape(24.dp),color=paper,contentColor=ink,border=BorderStroke(.5.dp,line)){
            Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("${vectorCount(state.indexed)} / ${vectorCount(state.indexable)} 条",Modifier.testTag("vector-progress-count"),
                    style=MaterialTheme.typography.headlineSmall,color=ink)
                Text(if(complete)"已全部建档" else if(!state.configured)"尚未配置向量模型" else "已存入本地向量库",
                    style=MaterialTheme.typography.labelMedium,color=muted)
                LinearProgressIndicator(progress={if(state.configured)state.fraction else 0f},
                    modifier=Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    color=if(state.configured)green else line,trackColor=line)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Surface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp),color=metric,border=BorderStroke(.5.dp,line)){
                        Column(Modifier.padding(horizontal=12.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text("本地占用",color=muted,style=MaterialTheme.typography.labelSmall)
                            Text(if(state.configured)vectorStorageLabel(state.storageBytes) else "未配置",color=ink,
                                style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    Surface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp),color=metric,border=BorderStroke(.5.dp,line)){
                        Column(Modifier.padding(horizontal=12.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text("当前模型",color=muted,style=MaterialTheme.typography.labelSmall)
                            Text(if(state.configured)state.modelLabel.ifBlank{"已配置"} else "未配置",color=ink,
                                style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
                if(state.oversized>0) Text("另有 ${vectorCount(state.oversized)} 条内容过长已自动跳过，不计入总数",
                    Modifier.testTag("vector-oversized-note"),color=muted,style=MaterialTheme.typography.labelSmall)
            }
        }
        when{
            !state.configured->{
                Surface(shape=RoundedCornerShape(20.dp),color=paper,contentColor=ink,border=BorderStroke(.5.dp,line),modifier=Modifier.testTag("vector-empty-state")){
                    Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Text("还没有配置向量模型",style=MaterialTheme.typography.titleMedium,color=ink)
                        Text("配好向量模型后，就能把记忆存进本地向量库，按意思搜索并发现相近的回忆。",style=MaterialTheme.typography.bodySmall,color=muted)
                        Spacer(Modifier.height(2.dp))
                        SoftButton(onClick=onGotoConfig,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("vector-goto-config"),
                            colors=ButtonDefaults.buttonColors(containerColor=greenSoft,contentColor=green)){
                            Text("前往配置向量模型 ›",style=MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            state.running->{
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    SoftButton(onClick={vm.stopVectorBackfill(role)},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("vector-backfill-stop"),
                        colors=ButtonDefaults.buttonColors(containerColor=redSoft,contentColor=red)){
                        Text("停止补建",style=MaterialTheme.typography.labelLarge)
                    }
                    Text("本轮已补 ${vectorCount(state.addedThisRun)} 条",Modifier.testTag("vector-added-this-run"),color=ink,style=MaterialTheme.typography.bodyMedium)
                    Text("离开本页也会继续，随时可停。",color=muted,style=MaterialTheme.typography.bodySmall)
                    if(state.error.isNotBlank())Text(state.error,color=red,style=MaterialTheme.typography.bodySmall)
                }
            }
            complete->{
                Surface(shape=RoundedCornerShape(18.dp),color=greenSoft,contentColor=green,border=BorderStroke(.5.dp,green.copy(alpha=.25f))){
                    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text("已完成 · 全部可建档记忆都已存入本地向量库",Modifier.testTag("vector-complete-state"),style=MaterialTheme.typography.bodyMedium,color=green)
                        if(state.addedThisRun>0)Text("本轮已补 ${vectorCount(state.addedThisRun)} 条",Modifier.testTag("vector-added-this-run"),color=green.copy(alpha=.85f),style=MaterialTheme.typography.labelSmall)
                    }
                }
            }
            else->{
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    SoftButton(onClick={
                        if(!meteredAccepted&&vm.isVectorNetworkMetered())showMeteredDialog=true else vm.startVectorBackfill(role)
                    },modifier=Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("vector-backfill-start")){
                        Text("开始补建剩余 ${vectorCount(state.pending)} 条",style=MaterialTheme.typography.labelLarge)
                    }
                    if(state.addedThisRun>0)Text("本轮已补 ${vectorCount(state.addedThisRun)} 条",Modifier.testTag("vector-added-this-run"),color=muted,style=MaterialTheme.typography.bodySmall)
                    if(state.error.isNotBlank())Text(state.error,Modifier.testTag("vector-backfill-error"),color=red,style=MaterialTheme.typography.bodySmall)
                }
            }
        }
        MemoryStarMapEntryCard(state,onStarMap)
        Text("向量只保存在本机，用于按意思搜索与相似回忆；不会改变原始记忆内容与数据库结构。",
            Modifier.padding(horizontal=4.dp),color=muted,style=MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(10.dp))
    }
    if(showMeteredDialog){
        AlertDialog(onDismissRequest={showMeteredDialog=false},title={Text("正在使用移动网络")},
            text={Text("补建需要把记忆正文发给你配置的向量模型。当前不是 Wi-Fi，继续可能消耗少量移动流量，随时可以停止，进度会保留。")},
            confirmButton={SoftTextButton({showMeteredDialog=false;meteredAccepted=true;vm.startVectorBackfill(role)},modifier=Modifier.testTag("vector-metered-confirm")){Text("继续补建")}},
            dismissButton={SoftTextButton({showMeteredDialog=false}){Text("先不补建")}})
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