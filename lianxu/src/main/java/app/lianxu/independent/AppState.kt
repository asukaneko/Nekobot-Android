package app.lianxu.independent

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** One live draft and its submission receipt survive an Activity rebuild together. */
internal class ChatDraftState(text:String="",version:Long=0){
    val quote=mutableStateOf<ChatReplyQuote?>(null)
    val image=mutableStateOf<PendingChatImage?>(null)
    val importing=mutableStateOf(false)
    val text=mutableStateOf(text)
    val version=mutableLongStateOf(version)
    val submittedVersion=mutableLongStateOf(-1)
    val persistedVersion=mutableLongStateOf(-1)
    val submittedAt=mutableLongStateOf(0)
}

class AppState @JvmOverloads constructor(application: Application, client:TextChatClient=AppServices.createTextClient(),vaultNamespace:String=AppServices.vaultNamespace) : AndroidViewModel(application) {
    private var draftGenerations by mutableStateOf(emptyMap<String,String>())
    internal fun chatSlot(role:String)=draftGenerations[role]?.let{"$role:$it"}?:role
    internal val chatDrafts=mutableMapOf<String,ChatDraftState>()
    private fun clearChatDraft(role:String){
        if(imagePickerRole==role)imagePickerRole=null
        chatDrafts.remove(role)?.apply{
            text.value="";quote.value=null;image.value?.close();image.value=null
            importing.value=false;version.longValue++
        }
    }
    override fun onCleared(){chatBinding.detach(this);chatDrafts.values.forEach{it.image.value?.close()};super.onCleared()}
    internal var imagePickerRole:String?=null
    private val store = LianxuModule.roles.store
    private val ledger=ChatLedger(store)
    private val modelVault=ModelVault(application,vaultNamespace,store)
    private val diagnosticClient=LoggedTextChatClient(client)
    internal val stickerClient:TextChatClient get()=diagnosticClient
    internal val backup=BackupRepository(store,modelVault)
    internal val modelAccess=ModelAccess(modelVault)
    internal val creationPolisher=RoleCreationPolish(viewModelScope,diagnosticClient,{modelAccess.credential(ModelPurpose.CHAT)},{modelAccess.current(ModelPurpose.CHAT,it)})
    internal val processing=ProcessingRepository(store)
    private val roleAssets=RoleAssets(processing)
    internal var roleAvatars by mutableStateOf(emptyMap<String,ByteArray>());private set
    internal var userAvatar by mutableStateOf<ByteArray?>(null);private set
    internal val companion=CompanionRepository(store){AppServices.companionClock()}
    private val companionNotifications=CompanionNotifications(application,store,companion)
    internal var companionReceipts by mutableStateOf(emptyList<CompanionReceipt>());private set
    internal var companionPolicy by mutableStateOf("disabled")
    var notificationTarget by mutableStateOf<Long?>(null);private set
    internal suspend fun dailyPlanSettings()=processing.read{DailyPlanSettings.read(it)}
    internal suspend fun saveDailyPlanSettings(value:DailyPlanSettings){
        processing.saveDailyPlanSettings(value)
        settleCompanion()
    }
    internal suspend fun queuedContacts(role:String)=companion.queuedForRole(role)
    internal suspend fun contactPlanStatus(role:String)=companion.planStatus(role)
    internal suspend fun addManualContactTime(role:String,targetAt:Long){companion.addManualOpportunity(role,targetAt);settleCompanion()}
    internal suspend fun cancelQueuedContact(role:String,id:String)=companion.cancelOpportunity(role,id).also{settleCompanion()}
    internal suspend fun replanDailyContacts(role:String):Int {
        val count=withContext(Dispatchers.IO) { CompanionRuntime.mutex(role).withLock { DailyPlanner(companion).run(role,modelAccess,diagnosticClient,forceNow=true) } }
        settleCompanion()
        return count
    }
    internal suspend fun quietHours()=QuietHours.decode(store.preference(QuietHours.KEY,QuietHours().encode()))
    internal suspend fun saveQuietHours(value:QuietHours){
        processing.saveQuietHours(value)
        settleCompanion()
    }
    internal suspend fun settleCompanion(){MessageNotifications.ensureChannel(getApplication<Application>().getSystemService(android.app.NotificationManager::class.java));companionNotifications.reconcile();CompanionScheduler.enqueue(getApplication(),companion)}
    internal suspend fun changeCompanionPermission(role:String,enabled:Boolean){
        LocalStep.COMPANION_PERMISSION.observe { companion.setPolicy(role,enabled,CompanionRuntime.owner) }
        if(!enabled)CompanionScheduler.cancel(getApplication(),role)
        if(activeId==role)companionPolicy=companion.contactPolicies()[role]?:"disabled"
        settleCompanion();reload()
    }
    internal fun setCompanionEnabled(enabled:Boolean,onEnabled:()->Unit={}){val role=activeId;viewModelScope.launch{
        try{changeCompanionPermission(role,enabled);if(activeId==role&&enabled&&companionPolicy=="enabled")onEnabled()}
        catch(e:CancellationException){throw e}catch(_:Exception){error="主动联系操作未完整完成，请核对当前开关后重试。"}
    }}
    internal fun updateCompanionPermission(role:String,enabled:Boolean,done:(Result<String>)->Unit){viewModelScope.launch{
        try{changeCompanionPermission(role,enabled);done(Result.success(requireNotNull(companion.contactPolicies()[role])))}
        catch(e:CancellationException){throw e}catch(e:Exception){done(Result.failure(e))}
    }}
    internal fun retryCompanionContact(role:String,done:(Result<Int>)->Unit){viewModelScope.launch{
        try{companion.retryFailed(role);settleCompanion();done(Result.success(companion.retryable(role)))}
        catch(e:CancellationException){throw e}catch(e:Exception){done(Result.failure(e))}
    }}
    internal fun saveToolboxOrder(order:List<String>,done:(Boolean)->Unit){viewModelScope.launch{
        try{ToolboxPreferences.saveOrder(processing.store,order);done(true)}
        catch(e:CancellationException){throw e}catch(_:Exception){done(false)}
    }}
    internal fun saveVideoMode(mode:ToolboxPreferences.VideoMode,done:(Boolean)->Unit){viewModelScope.launch{
        try{ToolboxPreferences.saveVideoMode(processing.store,mode);done(true)}
        catch(e:CancellationException){throw e}catch(_:Exception){error="保存视频方式失败，请重试。";done(false)}
    }}
    internal fun companionRead(role:String,id:Long,stillVisible:()->Boolean){viewModelScope.launch{companion.markRead(role,id){page=="chat"&&activeId==role&&stillVisible()};companionReceipts=companion.receipts();companionNotifications.reconcile()}}
    internal var chatHostLifecycle: androidx.lifecycle.Lifecycle? = null
    internal fun isReadingChat(role: String) = page == "chat" && activeId == role &&
        chatHostLifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == true

    internal fun notificationOpen(role:String,id:Long){viewModelScope.launch{
        while(!ready)delay(20)
        reload()
        if(messages.any{it.id==id&&it.friendId==role}&&friends.any{it.id==role}){
            open("chat",role);notificationTarget=id;companion.clicked(role,id)
        }
    }}
    internal val memoryChatRequest = MemoryChatRequest()
    private var memoryChatReturn = false
    internal suspend fun jumpToMemoryChat(source: SourceRef): Boolean {
        val current = processing.sources(source.characterId).firstOrNull { it.source.turnId == source.turnId } ?: return false
        reload() // Store.messages loads the complete history; there is no paging boundary.
        if (memoryChatIndex(messages, current.source) == null) return false
        memoryChatRequest.pending = current.source
        notificationTarget = null
        open("chat", source.characterId)
        memoryChatReturn = true
        return true
    }
    internal fun notificationShown(){notificationTarget=null}
    internal val roleArchive=RoleArchiveRepository(store)
    internal suspend fun importRoleArchive(preview:RoleArchiveRepository.Preview,confirmed:Boolean,lease:ChatAttemptLease=ChatAttemptLease()):String {
        return withContext(NonCancellable){val id=Diagnostics.span("backup.legacy.import"){roleArchive.commit(preview,confirmed,lease)};LianxuModule.roles.sync();preview.target?.let(::clearChatDraft);avatarCache.reset();messagePrints=emptyMap();reload();id}
    }
    internal suspend fun exportBackup(id:String?,includeKeys:Boolean,password:CharArray?=null)=Diagnostics.span("backup.export",mapOf("scope" to if(id==null)"all" else "role","include_keys" to includeKeys)) {backup.export(id,includeKeys,password)}
    internal suspend fun importBackup(plan:BackupRepository.Preview,confirmed:Boolean,lease:ChatAttemptLease,password:CharArray?=null):List<String> = withContext(NonCancellable){Diagnostics.span("backup.import",mapOf("mode" to plan.mode,"scope" to if(plan.pack.all)"all" else "role")) {
        val ids=LianxuModule.roles.duringRestore { if(plan.mode=="REPLACE"&&plan.pack.all)diagnosticSave.withLock{
            val detailed=plan.pack.root["preferences"].asJsonObject[EXPORT_DETAIL_PREF]?.asString!="0"
            val restored=backup.commit(plan,confirmed,lease,password=password)
            diagnosticChoice++;selectDetailedExport(detailed);savedDiagnosticDetailed=detailed
            restored
        }else backup.commit(plan,confirmed,lease,password=password) }
        if(plan.mode=="REPLACE"){
            val replaced=if(plan.pack.all)friends.map{it.id}else listOf(requireNotNull(plan.target))
            replaced.forEach{clearChatDraft(it);runner.cancel(it,"backup_replacement");memory.cancel(it)}
        }
        LianxuModule.roles.sync();avatarCache.reset();messagePrints=emptyMap();reload();markFailureGuidesSeen(turns);persona=store.persona();refreshUserAvatar();ids
    }}
    internal val memory:MemoryEngine get()=chatBinding.memory
    private val manualMemoryJobs=mutableStateMapOf<String,Job>()
    private data class SummarySnapshot(val rules: MemoryRules, val rounds: Int,
                                       val failure: MemoryBatchRepository.Failure?, val review: Boolean)
    private var summarySnapshots by mutableStateOf(emptyMap<String, SummarySnapshot>())

    internal fun summaryGuard(role: String, summarizing: Boolean, showRunning: Boolean = false): ChatSummaryGuard {
        val snapshot = summarySnapshots[role] ?: return ChatSummaryGuard()
        return ChatSummaryGuard.evaluate(snapshot.rules, snapshot.rounds, snapshot.failure, summarizing,
            snapshot.review, showRunning || role in manualMemoryJobs)
    }

    internal var maintenanceTarget by mutableStateOf<String?>(null)
    internal fun openMaintenance(role: String) {
        open("processing-role", role)
        maintenanceTarget = role
        processingReturn = "chat"
    }
    internal fun openMemoryModel(role: String) {
        val configId = modelVault.purposeId(ModelPurpose.MEMORY).ifBlank { modelVault.purposeId(ModelPurpose.CHAT) }
        openModelsFromChat(role, configId = configId, purpose = ModelPurpose.MEMORY)
    }
    private val chatBinding=ChatRunnerBinding.acquire(store,modelVault,diagnosticClient,processing,this)
    private val runner get()=chatBinding.runner
    internal suspend fun refreshChat(){reload()}
    internal fun chatNotice(message:String){error=message}
    var processingRevision by mutableIntStateOf(0);private set
    var turns by mutableStateOf(emptyList<ChatTurn>());private set
    internal fun isReplying(role: String) = role in runner.sending
    internal val chatReplyStarted get()=activeId in runner.replying
    internal fun composerChanged(role:String, paused:Boolean)=runner.composerChanged(role,paused)
    internal fun leaveChat(role:String)=runner.leaveChat(role)
    val chatSending get()=isReplying(activeId)
    internal val foregroundChatRequest get() = runner.foregroundRequests[activeId]
    private var notificationHintShown = false
    internal fun claimNotificationHint(): Boolean {
        if (notificationHintShown) return false
        notificationHintShown = true
        return true
    }
    private val handledFailureGuides = mutableSetOf<String>()
    internal fun markFailureGuidesSeen(list: List<ChatTurn>) {
        list.filter { it.state == TurnState.FAILED }.forEach { handledFailureGuides += "${it.id}:${it.attempt}" }
    }
    internal fun claimFailureGuide(turn: ChatTurn): Boolean {
        if (turn.state != TurnState.FAILED || !ChatFailureGuidance.shouldAutoPrompt(turn.failure)) return false
        return handledFailureGuides.add("${turn.id}:${turn.attempt}")
    }
    internal val chatPreview get()=runner.previews[activeId]
    val busy get()=saving||chatSending
    val chatInputAvailable get()=!saving
    internal fun replyShown(role:String,turn:String,attempt:Int,count:Int)=runner.acknowledge(role,turn,attempt,count)
    fun stopReply(role:String)=runner.stop(role)
    private val generator=OriginalRoleGenerator(diagnosticClient,{modelAccess.credential(ModelPurpose.CHAT)},{modelAccess.current(ModelPurpose.CHAT,it)})
    private val gate = SearchGate()
    private var searchJob: Job? = null
    var friends by mutableStateOf(emptyList<Friend>()); private set
    var messages by mutableStateOf(emptyList<Message>()); private set
    /** One row per committed memory batch; placed in the chat where that batch finished. */
    internal var memoryPills by mutableStateOf(emptyList<MemoryPill>()); private set
    var tab by mutableIntStateOf(0)
    var goingBack by mutableStateOf(false);private set
    var page by mutableStateOf("home"); private set
    var activeId by mutableStateOf(""); private set
    private var detailReturn = "home"
    private var processingReturn = "home"
    private var memorySettingsReturn = "home"
    var searching by mutableStateOf(false); private set
    var candidates by mutableStateOf(emptyList<Friend>()); private set
    var generatedRoles by mutableStateOf(emptyList<GeneratedRole>()); private set
    var searchRequirements by mutableStateOf(""); private set
    var candidateId by mutableStateOf(""); private set
    private var saving by mutableStateOf(false)
    var error by mutableStateOf(""); private set
    var persona by mutableStateOf(UserPersona());private set
    val nickname get()=persona.displayName
    var ready by mutableStateOf(false); private set
    /** Changing format invalidates a pending detailed export, even after switching back. */
    internal var detailedExportSession: Any? by mutableStateOf(Any()); private set
    internal val diagnosticDetailed get() = detailedExportSession != null
    private var savedDiagnosticDetailed=true
    private fun selectDetailedExport(value:Boolean) {
        if(value != diagnosticDetailed) detailedExportSession = if(value) Any() else null
    }
    private var diagnosticChoice=0L
    private val diagnosticSave=Mutex()
    /** Test seam: lets device tests inject a slow or failing save without touching real preferences. */
    internal var diagnosticPersist: (suspend (String)->Unit)?=null
    internal fun setDiagnosticDetailed(value:Boolean){
        val choice=++diagnosticChoice
        selectDetailedExport(value)
        viewModelScope.launch{
            // Saves are serialized and write the value current at write time, so a fast on→off cannot
            // resurrect "on" after restart; a failed save rolls the switch back to what is really stored.
            val written=withContext(Dispatchers.IO){runCatching{diagnosticSave.withLock{
                val current=diagnosticDetailed
                val raw=if(current)"1" else "0"
                LocalStep.DIAGNOSTIC_FORMAT.observe(result = LocalResult::insert) {
                    diagnosticPersist?.invoke(raw)
                    store.savePreference(EXPORT_DETAIL_PREF,raw)
                }
                current
            }}.getOrNull()}
            // The disk always reflects the newest completed write, whatever the switch shows now.
            if(written!=null)savedDiagnosticDetailed=written
            // A newer choice owns the switch now: an older save may not roll it back.
            if(choice!=diagnosticChoice)return@launch
            if(written==null){Diagnostics.event("diagnostic.preference.failed");selectDetailedExport(savedDiagnosticDetailed)}
        }
    }
    private var startupJob: Job? = null
    var startupFailed by mutableStateOf(false); private set
    init { retryStartup() }
    fun retryStartup() {
        if(ready || startupJob?.isActive==true)return
        startupFailed=false;error=""
        startupJob=viewModelScope.launch { runCatching { val savedDetailed=withContext(Dispatchers.IO){
        Diagnostics.startLocalRecording(getApplication(), modelVault.statusNamespace)
        LianxuModule.roles.sync()
        HostModelSync.refresh(store,modelVault)
        Stickers.collect(store)
        modelVault.list() // Register persisted model credentials before accepting user input.
        store.preference(EXPORT_DETAIL_PREF,"1")=="1"
    };selectDetailedExport(savedDetailed);savedDiagnosticDetailed=savedDetailed;ledger.recoverInterrupted();ResearchRuntime.recover(store,modelVault);companion.checkContinuity(CompanionRuntime.owner);runner.restoreReceived();reload(syncModels=false);markFailureGuidesSeen(turns);  persona=store.persona();refreshUserAvatar(); ready=true;settleCompanion();recoverProcessing() }.onFailure { if(it is CancellationException)throw it;startupFailed=!ready;error="本地数据读取失败，请重试。" } } }
    internal var unreadCounts by mutableStateOf(emptyMap<String, Int>())
        private set
    internal val totalUnreadCount get() = unreadCounts.values.sum()
    private var settledByRole = emptyMap<String, List<Message>>()
    private var watermarks = emptyMap<String, Long>()
    private val readingAdvances = mutableMapOf<String, Long>()

    internal fun latestSettledMessage(roleId: String) = ChatUnread.latest(settledByRole[roleId].orEmpty())

    internal fun markChatRead(roleId: String) {
        ChatReplyNotifications.cancelForRole(getApplication(), roleId)
        val latest = latestSettledMessage(roleId)
        if (latest <= (watermarks[roleId] ?: 0L)) return
        watermarks = watermarks + (roleId to latest)
        unreadCounts = unreadCounts + (roleId to 0)
        readingAdvances[roleId] = latest
        viewModelScope.launch {
            processing.tx { db ->
                db.execSQL("UPDATE preferences SET value=? WHERE key=? AND CAST(value AS INTEGER) < ? AND EXISTS(SELECT 1 FROM messages WHERE friend_id=? AND id=?)",
                    arrayOf<Any>(latest.toString(), ChatUnread.KEY_PREFIX + roleId, latest, roleId, latest))
            }
        }
    }

    internal var researchRows by mutableStateOf(emptyList<ResearchTask>())
        private set
    internal fun cancelResearch(id:String) { viewModelScope.launch { ResearchRuntime.cancel(store,modelVault,id) } }
    internal fun retryResearch(id:String) {
        val role=activeId
        viewModelScope.launch {
            val notice=ResearchRuntime.retry(store,modelVault,id)
            if(notice!=null && page=="chat" && activeId==role) chatNotice(notice)
        }
    }
    private var reloadSerial=0L
    private val avatarCache=RoleAvatarCache()
    private var messagePrints=emptyMap<String,MessageFingerprint>()
    init {viewModelScope.launch{CompanionRuntime.revision.collect{if(ready)reload()}}}
    private suspend fun reload(syncModels:Boolean=true) {val id=++reloadSerial;if(syncModels)HostModelSync.refresh(store,modelVault);val f=store.friends();val generations=store.draftGenerations();val research=ResearchTasks(store).list();val (m,prints)=loadMessages();val t=ledger.all();val receipts=companion.receipts();val pills=withContext(Dispatchers.IO){ChatMemoryPills.read(store.readableDatabase)};val avatars=loadAvatars(f)
        val rules = processing.memoryRules().first
        val batches = MemoryBatchRepository(processing)
        val turnCounts = t.groupingBy { it.friendId }.eachCount()
        val summaries = buildMap {
            for (friend in f) {
                val role = friend.id
                val failure = batches.failure(role)
                val review = batches.reviews(role).any { !it.acknowledged }
                // A role with fewer total turns than its allowance cannot have an overflow.
                // Avoid materializing the full dialogue and its media on every ordinary reload.
                val couldOverflow = !rules.adaptiveContext && turnCounts.getOrDefault(role, 0) >
                    rules.recentRounds.toLong() + rules.summaryRounds
                if (couldOverflow || failure != null || review || role in manualMemoryJobs || role in store.memorySummary.roles.value || memory.catchUpRoles.value[role] == true) {
                    put(role, SummarySnapshot(rules, processing.recentSourceCount(role), failure, review))
                }
            }
        }
        if (id != reloadSerial) return
        val settled = ChatUnread.settled(m, t.filter { it.state == TurnState.PENDING }.mapNotNull { it.assistantMessageId }.toSet()).groupBy { it.friendId }
        val unreadReceipts = receipts.filter { it.readAt == null }.map { it.messageId }.toSet()
        val saved = processing.tx { db ->
            f.associate { friend ->
                val key = ChatUnread.KEY_PREFIX + friend.id
                val stored = db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key)).use {
                    if (it.moveToFirst()) it.getString(0).toLongOrNull() else null
                }
                friend.id to (stored ?: ChatUnread.initial(settled[friend.id].orEmpty(), unreadReceipts).also {
                    db.execSQL("INSERT OR IGNORE INTO preferences(key,value) SELECT ?,? WHERE EXISTS(SELECT 1 FROM friends WHERE id=?)", arrayOf(key,it.toString(),friend.id))
                })
            }
        }
        if(id==reloadSerial){
            settledByRole = settled
            readingAdvances.entries.removeAll { (role, value) ->
                value <= (saved[role] ?: 0L) || settled[role].orEmpty().none { it.id == value }
            }
            watermarks = saved.mapValues { (role, value) -> maxOf(value,readingAdvances[role] ?: 0L) }
            unreadCounts = watermarks.mapValues { (role, value) -> ChatUnread.count(settled[role].orEmpty(), value) }
            if (isReadingChat(activeId)) markChatRead(activeId)
            researchRows=research;draftGenerations=generations;summarySnapshots=summaries;friends=f;messages=m;messagePrints=prints;turns=t;companionReceipts=receipts;memoryPills=pills;roleAvatars=avatars;processingRevision++}}
    private suspend fun loadMessages():Pair<List<Message>,Map<String,MessageFingerprint>>{
        // A discarded reload must not publish fingerprints for rows the UI never received.
        // Capture the accepted pair before suspension; publish the new pair together in reload.
        val currentMessages=messages;val previousPrints=messagePrints
        val prints=store.messageFingerprints()
        if(currentMessages.isEmpty())return store.messages(includeReasoning=false) to prints
        val stale=MessageReload.friendsToReload(previousPrints,prints)
        val reloaded=stale.associateWith{store.messagesFor(it,includeReasoning=false)}
        return MessageReload.merge(currentMessages,reloaded,prints) to prints
    }
    private suspend fun loadAvatars(f:List<Friend>):Map<String,ByteArray> = withContext(Dispatchers.IO){
        avatarCache.retain(f.map{it.id}.toSet())
        for(friend in f){
            if(avatarCache.cached(friend.id)!=null||avatarCache.knownMissing(friend.id))continue
            avatarCache.put(friend.id,roleAssets.avatar(friend.id)?.bytes)
        }
        avatarCache.snapshot()
    }
    internal suspend fun refreshProcessing(){reload()}
    private suspend fun recoverProcessing(){memory.recover();ReplyAccountingScheduler.recover(store)}
    fun foreground(){if(ready)viewModelScope.launch{runCatching{LianxuModule.roles.sync();avatarCache.reset();HostModelSync.refresh(store,modelVault);companion.checkContinuity(CompanionRuntime.owner);settleCompanion();reload(syncModels=false);recoverProcessing()}}}
    internal var modelsReturnChatId by mutableStateOf<String?>(null); private set
    internal var modelsTargetConfigId by mutableStateOf<String?>(null); private set
    internal var modelsTargetPurpose by mutableStateOf<ModelPurpose?>(null); private set
    internal fun openModelsFromChat(friendId:String,configId:String="",purpose:ModelPurpose?=null){
        open("models")
        modelsReturnChatId=friendId.ifBlank{null}
        modelsTargetConfigId=configId.ifBlank{null}
        modelsTargetPurpose=purpose
    }
    internal var voiceGuideNotice by mutableStateOf<String?>(null); private set
    internal fun guideVoice(friend: Friend, needsService: Boolean) {
        if (needsService) openModelsFromChat(friend.id) else open("role-voice", friend.id)
        voiceGuideNotice = if (needsService) "连好语音服务并准备好音色，返回聊天就能让 ${friend.name} 把消息念给你听。"
            else "语音服务已连好，先给 ${friend.name} 选一个音色，返回聊天就能听她念出来。"
    }
    internal fun clearModelsTarget(){
        modelsTargetConfigId=null
        modelsTargetPurpose=null
    }
    // A chat attempt belongs to its role, not to the currently visible page.
    fun open(page: String, id: String = "") {
        if(this.page=="chat" && (page!="chat" || activeId!=id))leaveChat(activeId)
        goingBack=false
        ProcessDiagnostics.action(if(page=="models") ProcessAction.OPEN_MODELS else ProcessAction.OPEN)
        if (page == "detail") detailReturn = this.page
        if (page == "settings-memory") memorySettingsReturn = if(this.page in setOf("processing-role","role-learning","role-relationship")) "processing-role" else "home"
        if (page in setOf("role-learning","role-relationship","processing-role")) processingReturn = if (this.page == "detail") "detail" else "home"
        maintenanceTarget = null
        voiceGuideNotice = null
        modelsReturnChatId = null
        modelsTargetConfigId = null
        modelsTargetPurpose = null
        cancelSearch()
        this.page = page
        activeId = id
        error = ""
    }
    fun back() {
        if(page=="chat")leaveChat(activeId)
        goingBack=true
        if(page=="role-voice" && voiceGuideNotice!=null){open("chat",activeId);goingBack=true;return}
        if(page=="models" && !modelsReturnChatId.isNullOrBlank()){
            val returnChat=modelsReturnChatId!!
            open("chat",returnChat);goingBack=true
            return
        }
        if(page=="toolbox-stickers" && activeId.isNotBlank()){open("chat",activeId);goingBack=true;return}
        if(page=="chat" && memoryChatReturn){memoryChatReturn=false;memoryChatRequest.consume();page="processing-role";return}
        if(page=="search-detail")page="search" else if(page=="settings-memory")page=memorySettingsReturn else if(page=="role-companion")page="toolbox-contact" else if(page.startsWith("toolbox-"))page="toolbox" else if(page=="role-voice"||page=="role-prompts"||page=="role-learning"||page=="role-relationship")page="detail" else if(page=="processing-role")page=processingReturn else if(page=="detail") page=detailReturn else { cancelSearch(); page="home" }; error=""
    }
    fun home() {if(page=="chat")leaveChat(activeId);cancelSearch(); page="home"; error="" }
    fun startSearch(){cancelSearch();page="search";error=""}
    fun updateSearchRequirements(value:String){searchRequirements=value.take(2000)}
    fun findAgain(){
        if(searching||busy)return
        val requirements=searchRequirements.trim()
        if(requirements.isBlank()){error="先说说你想认识什么样的角色。";return}
        searchJob?.cancel();val id=gate.begin();syncSearch();error=""
        searchJob=viewModelScope.launch {
            try{val result=generator.generate(requirements);if(page=="search"&&gate.complete(id,result))syncSearch()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(id==gate.generation){gate.cancel();syncSearch();error=if(e is RoleGenerationFailure)e.message.orEmpty() else "生成未完成，请重试；原候选已保留。"}}
        }
    }
    fun cancelSearch(){searchJob?.cancel();gate.cancel();syncSearch()}
    private fun syncSearch(){searching=gate.searching;generatedRoles=gate.candidates;candidates=generatedRoles.map{it.friend}}
    fun openCandidate(id:String){if(searching||generatedRoles.none{it.friend.id==id})return;candidateId=id;page="search-detail";error=""}
    fun addCandidate(){
        if(busy)return
        val role=generatedRoles.firstOrNull{it.friend.id==candidateId}?:return
        if(friends.any{it.id==role.friend.id})return
        save{store.addConfigured(role.friend,RolePrompts(characterDefinition=role.definition,expression=role.expression,opening=role.opening));LianxuModule.roles.sync();reload()}
    }
    fun create(name: String,bio: String,prompt: String) {
        if(busy) return
        if(name.isBlank() || bio.isBlank()) { error="请填写名字和角色介绍。"; return }
        val f=Friend(UUID.randomUUID().toString(),name.trim(),bio.trim(),prompt.trim())
        save { store.add(listOf(f),demoGreeting=false); LianxuModule.roles.sync();reload(); open("chat",f.id) }
    }
    internal fun sendSticker(sticker:StickerSnapshot):Boolean {
        if(saving||friends.none{it.id==activeId}||summaryGuard(activeId,false).sendBlocked)return false
        return runner.sendSticker(activeId,sticker)
    }
    internal fun retryStickerLabel(turn:ChatTurn) {
        if (turn.friendId == activeId && !summaryGuard(activeId,false).sendBlocked) {
            runner.retry(turn, useStickerLabel=true)
        }
    }
    fun send(text:String,onPersisted:()->Unit={}):Boolean=sendImage(text,null,onPersisted=onPersisted)
    fun sendImage(text:String,image:PendingChatImage?,quote:ChatReplyQuote?=null,onPersisted:()->Unit={}):Boolean {
        if(saving||friends.none{it.id==activeId}||summaryGuard(activeId, false).sendBlocked)return false
        return runner.sendImage(activeId,text,image,quote,onPersisted)
    }
    fun resendMessage(message:Message):Boolean {
        if(saving || message.friendId!=activeId ||
            friends.none{it.id==activeId} || activeId in runner.sending || summaryGuard(activeId,false).sendBlocked)return false
        val latest=turns.lastOrNull{it.friendId==activeId}
        return when(message.resendAction(latest)){
            MessageResend.RETRY -> runner.retry(requireNotNull(latest),allowEmptySuperseded=true)
            MessageResend.SEND_TEXT -> if(message.text.length>2000){error="这条原话超过 2,000 字，请缩短后再重发。";false}else send(message.text)
            null -> false
        }
    }
    fun cancelChat(friendId:String){runner.cancel(friendId)}
    fun cancelProcessing(id:String){memory.cancel(id);manualMemoryJobs[id]?.cancel()}
    fun retryMemory(id:String){
        if(id in manualMemoryJobs||id in store.memorySummary.roles.value||friends.none{it.id==id})return
        error=""
        val job=viewModelScope.launch(start=CoroutineStart.LAZY){try{val result=memory.catchUp(id,forceFirst=true,manualRetry=true);if(!result.success)error=processingMessage(result.code);reload()}finally{if(manualMemoryJobs[id]===currentCoroutineContext().job)manualMemoryJobs.remove(id)}}
        manualMemoryJobs[id]=job;job.start()
    }
    internal fun stopRoleJobs(id:String){manualMemoryJobs[id]?.cancel()}
    internal suspend fun previewRoleDeletion(id:String)=backup.previewRoleDeletion(id).copy(link=LianxuModule.roles.friendLink(id))
    internal suspend fun deleteRole(plan:BackupRepository.RoleDeletion,confirmed:Boolean){
        require(confirmed){"删除角色需要再次确认"}
        withContext(NonCancellable){
            val id=plan.friendId
            store.memorySummary.requireEditable(id)
            LianxuModule.roles.deleteFriend(plan)
            clearChatDraft(id)
            runner.cancel(id,"role_deleted");memory.cancel(id);manualMemoryJobs[id]?.cancel()
            if(activeId==id){activeId="";page="home"}
            reload()
        }
    }
    fun retryChat(turn:ChatTurn){runner.retry(turn)}
    suspend fun rolePrompts(id:String)=RolePromptStore.decode(store.preference(RolePromptStore.key(id),""))
    fun saveRolePrompts(id:String,expression:String,extra:String,initialRelationship:String=""){
        save{store.updateRolePrompts(id){old->old.copy(expression=expression,extra=extra,initialRelationship=initialRelationship)};back()}
    }
    fun saveProfile(name:String){if(name.isBlank()){error="昵称不能为空。";return};savePersona(persona.copy(name=name))}
    fun savePersona(value:UserPersona){if(!value.valid()){error="请检查名字、称呼及自我介绍的长度；名字和称呼不要换行。";return};save{store.savePersona(value);persona=store.persona()}}
    internal var savedCreationId by mutableStateOf<String?>(null);private set
    fun createCompanion(name:String,definition:String,expression:String,opening:String,extra:String="",initialRelationship:String="",creationId:String?=null){
        if(busy)return
        val id=creationId?:UUID.randomUUID().toString()
        if(savedCreationId==id){save{openSavedCompanion(id)};return}
        if(name.isBlank()||definition.isBlank()){error="请填写名字和角色设定。";return}
        if(name.trim().length>30||initialRelationship.length>4000||listOf(definition,expression,opening,extra).any{it.length>8000}){error="请检查角色资料长度。";return}
        val body=definition.trim();val summary=characterSummary(body)
        val f=Friend(id,name.trim(),summary,"")
        save{
            if(store.friends().none{it.id==f.id})store.addConfigured(f,RolePrompts(expression=expression,extra=extra,characterDefinition=body,opening=opening,initialRelationship=initialRelationship.trim()))
            savedCreationId=f.id
            openSavedCompanion(f.id)
        }
    }
    private suspend fun openSavedCompanion(id:String){
        try{LianxuModule.roles.sync();reload();check(friends.any{it.id==id});open("chat",id);savedCreationId=null}
        catch(e:CancellationException){throw e}
        catch(e:Exception){error="角色已保存，打开未完成，请重试。"}
    }
    fun saveCharacter(id:String,name:String,definition:String,expression:String,opening:String,extra:String,initialRelationship:String,thinkingPrompt:String){
        if(name.isBlank()||definition.isBlank()){error="请填写名字和角色设定。";return}
        save{store.saveConfigured(id,name){old->old.copy(characterDefinition=definition,expression=expression,opening=opening,extra=extra,initialRelationship=initialRelationship,thinkingPrompt=thinkingPrompt.ifBlank{""})};LianxuModule.roles.sync();reload();back()}
    }
    fun setRoleAvatar(id:String,mime:String,bytes:ByteArray){
        if(friends.none{it.id==id})return
        save{
            val prepared=prepareRoleAvatar(bytes)
            roleAssets.put(id,RoleAssets.Asset("avatar.jpg","avatar",prepared.first,prepared.second))
            LianxuModule.roles.sync()
            avatarCache.put(id,prepared.second)
            roleAvatars=roleAvatars+(id to prepared.second)
        }
    }
    private suspend fun refreshUserAvatar(){
        userAvatar=withContext(Dispatchers.IO){runCatching{UserAvatarData.checked(store.preference(UserAvatarData.KEY,""))}.getOrNull()}
    }
    fun setUserAvatar(uri:android.net.Uri){
        save{
            val raw=withContext(Dispatchers.IO){
                val resolver=getApplication<Application>().contentResolver
                requireNotNull(resolver.openInputStream(uri)).use{UserAvatarData.prepare(BackupArchive.bounded(it,AVATAR_INPUT_LIMIT))}
            }
            LocalStep.AVATAR.observe(result = LocalResult::insert) { store.savePreference(UserAvatarData.KEY,raw) }
            refreshUserAvatar()
        }
    }
    private fun save(block: suspend () -> Unit) { saving=true; error=""; viewModelScope.launch { try { block() } catch(e: Exception) {error="保存未完成，请重试。"} finally {saving=false} } }
}

