package app.lianxu.independent

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** One live draft and its submission receipt survive an Activity rebuild together. */
internal class ChatDraftState(text:String="",version:Long=0){
    val quote=mutableStateOf<ChatReplyQuote?>(null)
    val image=mutableStateOf<PendingChatImage?>(null)
    val importing=mutableStateOf(false)
    /** 按次「发原图」勾选：每次新选图、移除或发送后复位，不做全局常开开关。 */
    val sendOriginal=mutableStateOf(false)
    val text=mutableStateOf(text)
    val selection=mutableStateOf(androidx.compose.ui.text.TextRange(0))
    val composition=mutableStateOf<androidx.compose.ui.text.TextRange?>(null)
    val version=mutableLongStateOf(version)
    val submittedVersion=mutableLongStateOf(-1)
    val persistedVersion=mutableLongStateOf(-1)
    val submittedAt=mutableLongStateOf(0)
}

class AppState @JvmOverloads constructor(application: Application, client:TextChatClient=AppServices.createTextClient(),vaultNamespace:String=AppServices.vaultNamespace) : AndroidViewModel(application) {
    private val vaultNamespaceKey=vaultNamespace
    private var draftGenerations by mutableStateOf(emptyMap<String,String>())
    internal fun chatSlot(role:String)=draftGenerations[role]?.let{"$role:$it"}?:role
    internal val chatDrafts=mutableMapOf<String,ChatDraftState>()
    private fun clearChatDraft(role:String){
        if(imagePickerRole==role)imagePickerRole=null
        chatDrafts.remove(role)?.apply{
            text.value="";selection.value=androidx.compose.ui.text.TextRange(0);composition.value=null
            quote.value=null;image.value?.close();image.value=null;sendOriginal.value=false
            importing.value=false;version.longValue++
        }
    }
    override fun onCleared(){
        ModelVaultCache.removeListener(vaultNamespaceKey,vectorVaultListener)
        MemoryVectorIndex.removeVectorWriteListener(vectorWriteListener)
        synchronized(starMapLock){starMapGen++;starMapDirtyRole=null;starMapJob?.cancel();starMapJob=null;starMapJobRole=null;starMapCache=null}
        val jobs=synchronized(vectorBackfillLock){vectorBackfillJobs.values.toList()}
        jobs.forEach{it.cancel()}
        chatBinding.detach(this);chatDrafts.values.forEach{it.image.value?.close()};super.onCleared()
    }
    internal var imagePickerRole:String?=null
    private val store = LianxuModule.roles.store
    private val ledger=ChatLedger(store)
    private val modelVault=ModelVault(application,vaultNamespaceKey,store)
    internal var vectorEmbeddingClient:MemoryEmbeddingClient?=null
    private val vectorBackfillLock=Any()
    private val vectorBackfillJobs=mutableMapOf<String,Job>()
    private val vectorBackfillTokens=mutableMapOf<String,Long>()
    private val _vectorBackfillStates=MutableStateFlow<Map<String,VectorBackfillState>>(emptyMap())
    internal val vectorBackfillStates:StateFlow<Map<String,VectorBackfillState>> = _vectorBackfillStates.asStateFlow()
    internal var vectorNetworkMetered:()->Boolean = {
        getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered==true
    }
    internal fun isVectorNetworkMetered():Boolean=runCatching{vectorNetworkMetered()}.getOrDefault(false)
    private data class StarMapCacheEntry(val role:String,val modelStamp:String,val signature:String,val book:StarMapBook)
    private val starMapLock=Any()
    private var starMapCache:StarMapCacheEntry?=null
    private var starMapJob:Job?=null
    private var starMapJobRole:String?=null
    private var starMapGen:Long=0L
    private var starMapDirtyRole:String?=null
    private val _starMapState=MutableStateFlow(StarMapUiState())
    internal val starMapState:StateFlow<StarMapUiState> = _starMapState.asStateFlow()
    private val vectorWriteListener:(String)->Unit = { role -> invalidateStarMap(role) }
    private val vectorVaultListener:()->Unit = { cancelAllVectorBackfills("向量模型配置已变更，补建已停止");invalidateAllStarMaps() }
    init {
        ModelVaultCache.addListener(vaultNamespaceKey,vectorVaultListener)
        MemoryVectorIndex.addVectorWriteListener(vectorWriteListener)
    }
    internal fun vectorIndex(client:MemoryEmbeddingClient?=vectorEmbeddingClient)=MemoryVectorIndex(processing,modelAccess,client?:HttpsMemoryEmbeddingClient())
    private fun updateVectorState(role:String,createIfMissing:Boolean=true,transform:(VectorBackfillState)->VectorBackfillState){
        synchronized(vectorBackfillLock){
            val current=_vectorBackfillStates.value
            val old=current[role]?:if(createIfMissing)VectorBackfillState() else return
            _vectorBackfillStates.value=current+(role to transform(old))
        }
    }
    internal fun refreshVectorStatus(role:String){
        viewModelScope.launch{
            val status=runCatching{vectorIndex().status(role)}.getOrNull()?:return@launch
            updateVectorState(role){it.withStatus(status)}
        }
    }
    internal fun startVectorBackfill(role:String){
        synchronized(vectorBackfillLock){if(vectorBackfillJobs[role]?.isActive==true)return}
        updateVectorState(role){it.copy(running=true,addedThisRun=0,error="")}
        val token=VectorBackfillCoordinator.begin(role)
        synchronized(vectorBackfillLock){vectorBackfillTokens[role]=token}
        val job=viewModelScope.launch{
            var finalError:String?=null
            var finalStatus:VectorIndexStatus?=null
            try{
                val index=vectorIndex()
                val credential=modelAccess.credential(ModelPurpose.EMBEDDING)
                if(credential==null){
                    finalStatus=VectorIndexStatus(configured=false)
                }else{
                    val plan=index.planBackfill(role,credential)
                    finalStatus=plan.status
                    updateVectorState(role){it.fromStatus(plan.status).copy(running=true,addedThisRun=0,error="")}
                    finalError=index.executeBackfill(role,credential,plan){status,added->
                        finalStatus=status
                        updateVectorState(role){old->old.withStatus(status).copy(running=true,addedThisRun=added,error="")}
                    }
                    if(modelAccess.current(ModelPurpose.EMBEDDING,credential.stamp)){
                        val fresh=runCatching{index.status(role)}.getOrNull()
                        if(fresh!=null)finalStatus=fresh
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){
                val added=_vectorBackfillStates.value[role]?.addedThisRun?:0
                finalError="补建暂时中断，已保存前 $added 条，随时可继续"
            }finally{
                withContext(NonCancellable){
                    val status=finalStatus
                    updateVectorState(role,false){old->
                        val merged=if(status!=null)old.withStatus(status) else old
                        merged.copy(running=false,error=if(finalError!=null)finalError else old.error)
                    }
                }
                val tokenNow=synchronized(vectorBackfillLock){if(vectorBackfillTokens[role]==token)vectorBackfillTokens.remove(role) else null}
                if(tokenNow!=null)VectorBackfillCoordinator.end(role,token)
                val self=currentCoroutineContext().job
                synchronized(vectorBackfillLock){if(vectorBackfillJobs[role]===self)vectorBackfillJobs.remove(role)}
            }
        }
        synchronized(vectorBackfillLock){vectorBackfillJobs[role]=job}
        job.invokeOnCompletion{
            val tokenNow=synchronized(vectorBackfillLock){if(vectorBackfillTokens[role]==token)vectorBackfillTokens.remove(role) else null}
            if(tokenNow!=null)VectorBackfillCoordinator.end(role,token)
            synchronized(vectorBackfillLock){if(vectorBackfillJobs[role]===job)vectorBackfillJobs.remove(role)}
        }
    }
    private fun cancelVectorBackfill(role:String,error:String){
        val job=synchronized(vectorBackfillLock){vectorBackfillJobs.remove(role)}
        job?.cancel(CancellationException(error.ifEmpty{"补建已停止"}))
        val token=synchronized(vectorBackfillLock){vectorBackfillTokens.remove(role)}
        if(token!=null)VectorBackfillCoordinator.end(role,token)
        updateVectorState(role){it.copy(running=false,error=error)}
    }
    internal fun stopVectorBackfill(role:String){cancelVectorBackfill(role,"")}
    private fun cancelAllVectorBackfills(error:String){
        val active=synchronized(vectorBackfillLock){vectorBackfillJobs.keys.toList()}
        if(active.isEmpty())return
        active.forEach{role->cancelVectorBackfill(role,error)}
    }
    internal fun starMapCachedBook(role:String):StarMapBook?=synchronized(starMapLock){starMapCache?.takeIf{it.role==role}?.book}
    private suspend fun roleExistsInStore(role:String):Boolean=processing.read{db->
        db.rawQuery("SELECT 1 FROM friends WHERE id=?",arrayOf(role)).use{it.moveToFirst()}
    }
    internal fun invalidateStarMap(role:String){
        val cancelled=synchronized(starMapLock){
            starMapGen++
            if(starMapDirtyRole==role)starMapDirtyRole=null
            if(starMapCache?.role==role)starMapCache=null
            if(starMapJobRole==role){val job=starMapJob;starMapJob=null;starMapJobRole=null;job}else null
        }
        cancelled?.cancel()
        val current=_starMapState.value
        if(current.role==role){
            _starMapState.value=current.copy(loading=true,book=null,error="",epoch=current.epoch+1)
        }
    }
    private fun invalidateAllStarMaps(){
        val cancelled=synchronized(starMapLock){
            starMapGen++
            starMapDirtyRole=null
            starMapCache=null
            val job=starMapJob;starMapJob=null;starMapJobRole=null;job
        }
        cancelled?.cancel()
        val current=_starMapState.value
        if(current.role.isNotEmpty()){
            _starMapState.value=current.copy(loading=true,book=null,error="",epoch=current.epoch+1)
        }
    }
    /** Loads or revalidates the single in-memory star-map book; no network or disk cache is ever used. */
    internal fun ensureStarMap(role:String,force:Boolean=false){
        if(role.isBlank())return
        val cancelled=synchronized(starMapLock){
            if(!force&&starMapJobRole==role&&starMapJob?.isActive==true){
                starMapDirtyRole=role
                return
            }
            val old=starMapJob;starMapJob=null;starMapJobRole=null;old
        }
        cancelled?.cancel()
        val current=_starMapState.value
        if(current.role!=role){
            _starMapState.value=StarMapUiState(role=role,loading=true,configured=true,epoch=current.epoch)
        }else if(current.book==null&&!current.loading){
            _starMapState.value=current.copy(loading=true,error="")
        }
        var startGen=0L
        val job=viewModelScope.launch(Dispatchers.IO,start=CoroutineStart.LAZY){
            val self=currentCoroutineContext()[Job]
            try{loadStarMap(role,force,startGen,self)}
            catch(e:CancellationException){throw e}
            catch(_:Exception){
                synchronized(starMapLock){
                    if(starMapJob!==self||self?.isActive!=true||starMapGen!=startGen)return@synchronized
                    val cur=_starMapState.value
                    if(cur.role==role)_starMapState.value=cur.copy(loading=false,error="记忆星图暂时无法绘制，请返回后重试。")
                }
            }finally{
                var rerun:String?=null
                synchronized(starMapLock){
                    if(starMapJob===self){
                        starMapJob=null;starMapJobRole=null
                        if(starMapDirtyRole==role){rerun=role;starMapDirtyRole=null}
                    }
                }
                rerun?.let{ensureStarMap(it)}
            }
        }
        synchronized(starMapLock){
            startGen=starMapGen
            starMapJob=job;starMapJobRole=role;starMapDirtyRole=null
        }
        job.start()
    }
    private suspend fun loadStarMap(role:String,force:Boolean,startGen:Long,self:Job?){
        val index=vectorIndex()
        var attempts=0
        var gen=startGen
        fun stillRegistered():Boolean=synchronized(starMapLock){starMapJob===self&&self?.isActive==true}
        fun gate():Boolean=synchronized(starMapLock){
            if(starMapJob!==self||self?.isActive!=true)return@synchronized false
            var recheck=false
            if(starMapGen!=gen){gen=starMapGen;recheck=true}
            if(starMapDirtyRole==role){starMapDirtyRole=null;recheck=true}
            !recheck
        }
        fun publish(cache:StarMapCacheEntry?=null,clearRole:Boolean=false,update:(StarMapUiState)->StarMapUiState):Boolean=synchronized(starMapLock){
            if(starMapJob!==self||self?.isActive!=true||starMapGen!=gen||starMapDirtyRole==role)return@synchronized false
            if(clearRole&&starMapCache?.role==role)starMapCache=null
            if(cache!=null)starMapCache=cache
            _starMapState.value=update(_starMapState.value)
            true
        }
        while(true){
            currentCoroutineContext().ensureActive()
            if(!gate()){
                if(!stillRegistered())return
                continue
            }
            if(++attempts>8){
                val published=publish{it.copy(loading=false,error="记忆星图暂时无法绘制，请返回后重试。")}
                if(published)return
                if(!stillRegistered())return
                continue
            }
            if(!roleExistsInStore(role)){
                val published=publish(clearRole=true){it.copy(loading=false,book=null,error="")}
                if(published)return
                if(!stillRegistered())return
                continue
            }
            val info=index.starMapSignatureInfo(role)
            if(info==null){
                val published=publish(clearRole=true){StarMapUiState(role=role,loading=false,configured=false,book=null,epoch=it.epoch)}
                if(published)return
                if(!stillRegistered())return
                continue
            }
            val cached=synchronized(starMapLock){starMapCache}
            if(!force&&cached!=null&&cached.role==role&&cached.modelStamp==info.modelStamp&&cached.signature==info.signature){
                val published=publish{cur->
                    if(cur.role!=role||cur.book==null||cur.loading||!cur.configured||cur.error.isNotEmpty()){
                        StarMapUiState(role=role,loading=false,configured=true,book=cached.book,
                            indexedCount=cached.book.pages.sumOf{it.stars.size},indexableCount=info.indexableCount,epoch=cur.epoch)
                    }else cur
                }
                if(published)return
                if(!stillRegistered())return
                continue
            }
            val before=_starMapState.value
            if(before.role!=role||before.book!=null||!before.loading||!before.configured||before.error.isNotEmpty()){
                val staged=synchronized(starMapLock){
                    if(starMapJob!==self||self?.isActive!=true||starMapGen!=gen||starMapDirtyRole==role)return@synchronized false
                    val cur=_starMapState.value
                    if(cur.role!=role||cur.book!=null||!cur.loading||!cur.configured||cur.error.isNotEmpty()){
                        _starMapState.value=StarMapUiState(role=role,loading=true,configured=true,book=null,
                            indexedCount=if(cur.role==role)cur.indexedCount else 0,
                            indexableCount=if(cur.role==role)cur.indexableCount else info.indexableCount,epoch=cur.epoch)
                    }
                    true
                }
                if(!staged){
                    if(!stillRegistered())return
                    continue
                }
            }
            val result=index.buildStarMap(role)
            if(!gate()){
                if(!stillRegistered())return
                continue
            }
            val afterCredential=modelAccess.credential(ModelPurpose.EMBEDDING)
            val afterInfo=if(afterCredential==null)null else index.starMapSignatureInfo(role)
            if(!roleExistsInStore(role)){
                val published=publish(clearRole=true){it.copy(loading=false,book=null,error="")}
                if(published)return
                if(!stillRegistered())return
                continue
            }
            if(afterCredential==null||afterInfo==null){
                val published=publish(clearRole=true){StarMapUiState(role=role,loading=false,configured=false,book=null,epoch=it.epoch)}
                if(published)return
                if(!stillRegistered())return
                continue
            }
            if(result is StarMapLoadResult.Cancelled)continue
            if(result is StarMapLoadResult.NotConfigured){
                val published=publish(clearRole=true){StarMapUiState(role=role,loading=false,configured=false,book=null,epoch=it.epoch)}
                if(published)return
                if(!stillRegistered())return
                continue
            }
            if(result.modelStamp!=info.modelStamp||result.signature!=info.signature||
                afterInfo.modelStamp!=info.modelStamp||afterInfo.signature!=info.signature){
                continue
            }
            when(result){
                is StarMapLoadResult.Ready->{
                    val published=publish(cache=StarMapCacheEntry(role,afterInfo.modelStamp,afterInfo.signature,result.book)){cur->
                        StarMapUiState(role=role,loading=false,configured=true,book=result.book,
                            indexedCount=result.book.pages.sumOf{it.stars.size},indexableCount=afterInfo.indexableCount,epoch=cur.epoch)
                    }
                    if(published)return
                    if(!stillRegistered())return
                    continue
                }
                is StarMapLoadResult.Insufficient->{
                    val published=publish(clearRole=true){StarMapUiState(role=role,loading=false,configured=true,book=null,
                        indexedCount=result.indexedCount,indexableCount=result.indexableCount,epoch=it.epoch)}
                    if(published)return
                    if(!stillRegistered())return
                    continue
                }
                else->Unit
            }
        }
    }
    private val diagnosticClient=LoggedTextChatClient(client)
    internal val stickerClient:TextChatClient get()=diagnosticClient
    internal val backup=BackupRepository(store,modelVault)
    internal val modelAccess=ModelAccess(modelVault)
    internal val creationPolisher=RoleCreationPolish(viewModelScope,diagnosticClient,{modelAccess.credential(ModelPurpose.CHAT)},{modelAccess.current(ModelPurpose.CHAT,it)})
    internal val roleCardSummarizer=RoleCardSummarizer(viewModelScope,diagnosticClient,{modelAccess.credential(ModelPurpose.CHAT)},{modelAccess.current(ModelPurpose.CHAT,it)})
    internal val processing=ProcessingRepository(store)
    internal val theater=TheaterRepository(processing)
    internal val theaterModel=TheaterModel(theater,modelAccess,diagnosticClient)
    private val roleAssets=RoleAssets(processing)
    internal var roleAvatars by mutableStateOf(emptyMap<String,ByteArray>());private set
    internal var userAvatar by mutableStateOf<ByteArray?>(null);private set
    internal val companion=CompanionRepository(store){AppServices.companionClock()}
    private val companionNotifications=CompanionNotifications(application,store,companion)
    internal var companionReceipts by mutableStateOf(emptyList<CompanionReceipt>());private set
    internal var companionPolicy by mutableStateOf("disabled")
    var notificationTarget by mutableStateOf<Long?>(null);private set
    internal suspend fun contactSettings()=processing.read{db->listOf(ContactSchedule.WAKE,ContactSchedule.FOLLOW,ContactSchedule.CAP).associateWith{ContactSchedule.setting(db,it,if(it==ContactSchedule.CAP)0 else 1)}}
    internal suspend fun saveContactSetting(key:String,value:Int){
        processing.tx{db->
            require(if(key==ContactSchedule.CAP)value in setOf(0,1,2,3,5) else key in setOf(ContactSchedule.WAKE,ContactSchedule.FOLLOW)&&value in 0..1)
            db.execSQL("INSERT OR REPLACE INTO preferences VALUES(?,?)",arrayOf(key,value.toString()))
            if(value==0 && key!=ContactSchedule.CAP)db.execSQL("UPDATE companion_opportunities SET state='cancelled' WHERE kind=? AND state IN ('queued','running')",arrayOf(if(key==ContactSchedule.WAKE)"wake" else "followup"))
            if(key==ContactSchedule.WAKE && value==1)db.rawQuery("SELECT role FROM companion_state WHERE policy='enabled' AND next_due=0 AND EXISTS(SELECT 1 FROM messages WHERE friend_id=role AND mine=1)",null).use{while(it.moveToNext())ContactSchedule.anchor(db,it.getString(0),AppServices.companionClock())}
        }
        settleCompanion()
    }
    internal suspend fun wakeDue(role:String)=processing.read{db->db.rawQuery("SELECT next_due FROM companion_state WHERE role=?",arrayOf(role)).use{if(it.moveToFirst())it.getLong(0) else 0L}}
    internal suspend fun queuedContacts(role:String)=companion.queuedForRole(role)
    internal suspend fun cancelQueuedContact(role:String,id:String)=companion.cancelOpportunity(role,id).also{settleCompanion()}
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
    internal fun saveTheaterEnabled(enabled: Boolean, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = try {
                processing.store.savePreference(ToolboxPreferences.THEATER_KEY, if (enabled) "1" else "0") != -1L
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
            if (saved) {
                try { refreshProcessing() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = "开关已保存，页面刷新失败，请重新进入。" }
            }
            done(saved)
        }
    }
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
    private var memoryChatReturnRole: String? = null
    private var memoryChatReturnProcessingReturn = "home"
    internal suspend fun jumpToMemoryChat(source: SourceRef): Boolean {
        val current = processing.sources(source.characterId).firstOrNull { it.source.turnId == source.turnId } ?: return false
        reload() // Store.messages loads the complete history; there is no paging boundary.
        if (memoryChatIndex(messages, current.source) == null) return false
        val returnPage = processingReturn
        memoryChatRequest.pending = current.source
        notificationTarget = null
        open("chat", source.characterId)
        memoryChatReturnRole = source.characterId
        memoryChatReturnProcessingReturn = returnPage
        return true
    }
    internal fun notificationShown(){notificationTarget=null}
    internal val roleArchive=RoleArchiveRepository(store)
    internal suspend fun importRoleArchive(preview:RoleArchiveRepository.Preview,confirmed:Boolean,lease:ChatAttemptLease=ChatAttemptLease()):String {
        return withContext(NonCancellable){val id=Diagnostics.span("backup.legacy.import"){roleArchive.commit(preview,confirmed,lease)};LianxuModule.roles.sync();preview.target?.let(::clearChatDraft);avatarCache.reset();messagePrints=emptyMap();reload();settleCompanion();id}
    }
    internal suspend fun exportBackup(id:String?,includeKeys:Boolean,password:CharArray?=null)=Diagnostics.span("backup.export",mapOf("scope" to if(id==null)"all" else "role","include_keys" to includeKeys)) {backup.export(id,includeKeys,password)}
    internal suspend fun importBackup(plan:BackupRepository.Preview,confirmed:Boolean,lease:ChatAttemptLease,password:CharArray?=null):List<String> = withContext(NonCancellable){Diagnostics.span("backup.import",mapOf("mode" to plan.mode,"scope" to if(plan.pack.all)"all" else "role")) {
        if(plan.mode=="REPLACE"){cancelAllVectorBackfills("备份已恢复，补建已停止");invalidateAllStarMaps()}
        val ids=LianxuModule.roles.duringRestore { if(plan.mode=="REPLACE"&&plan.pack.all)diagnosticSave.withLock{
            val detailed=plan.pack.root["preferences"].asJsonObject[EXPORT_DETAIL_PREF]?.asString!="0"
            val restored=backup.commit(plan,confirmed,lease,password=password)
            diagnosticChoice++;selectDetailedExport(detailed);savedDiagnosticDetailed=detailed
            restored
        }else backup.commit(plan,confirmed,lease,password=password) }
        if(plan.mode=="REPLACE"){
            invalidateAllStarMaps()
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
    /** Chat data changed: reload it and let the notification tray drop rows that just became read. */
    internal suspend fun refreshChat(){reload();companionNotifications.reconcile()}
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
    internal fun replyShown(role:String,turn:String,attempt:Int,count:Int,ordered:Boolean)=runner.acknowledge(role,turn,attempt,count,ordered)
    fun stopReply(role:String)=runner.stop(role)
    private val generator=OriginalRoleGenerator(diagnosticClient,{modelAccess.credential(ModelPurpose.CHAT)},{modelAccess.current(ModelPurpose.CHAT,it)})
    private val gate = SearchGate()
    private var searchJob: Job? = null
    var friends by mutableStateOf(emptyList<Friend>()); private set
    internal var roleCards by mutableStateOf(emptyMap<String,RoleCard>()); private set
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
    private var memorySettingsReturnRole: String? = null
    private var memorySettingsReturnDirect = false
    private var memorySettingsReturnProcessingReturn = "home"
    private var roleVoiceReturn = "detail"
    private var vectorModelReturnRole:String?=null
    private var vectorModelReturnDirect=false
    private var vectorModelReturnProcessingReturn="home"
    private var vectorModelReturnMode="vectors"
    internal var pendingMemoryEntryMode:String?=null;private set
    internal fun takeMemoryEntryMode():String?=run{val mode=pendingMemoryEntryMode;pendingMemoryEntryMode=null;mode}
    internal val modelsVectorReturnPending get()=vectorModelReturnRole!=null
    internal fun openVectorModelConfig(role:String,directMaintenance:Boolean,returnFromManage:Boolean=false){
        val returnPage=processingReturn
        open("models")
        vectorModelReturnRole=role
        vectorModelReturnDirect=directMaintenance
        vectorModelReturnProcessingReturn=returnPage
        vectorModelReturnMode=if(returnFromManage)"vectors-from-manage" else "vectors"
    }
    internal fun openMemoryRules(role:String,directMaintenance:Boolean){
        val returnPage=processingReturn
        open("settings-memory",role)
        memorySettingsReturnRole=role
        memorySettingsReturnDirect=directMaintenance
        memorySettingsReturnProcessingReturn=returnPage
    }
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
    internal fun cancelResearch(id:String) { viewModelScope.launch {
        // 同轮查询正在主聊天那一轮里跑：先停掉那一轮的回复，再收掉查询进度。
        val tasks=ResearchTasks(store)
        if(tasks.inlineTurn(id)) tasks.one(id)?.let{ runner.stop(it.role,"user_stop") }
        ResearchRuntime.cancel(store,modelVault,id)
    } }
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
    private suspend fun reload(syncModels:Boolean=true) {val id=++reloadSerial;if(syncModels)HostModelSync.refresh(store,modelVault);val f=store.friends();val generations=store.draftGenerations();val research=ResearchTasks(store).list();val (m,prints)=loadMessages();val t=ledger.all();val receipts=companion.receipts();val pills=withContext(Dispatchers.IO){ChatMemoryPills.read(store.readableDatabase)};val cards=store.roleCards();loadAvatars(f)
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
            researchRows=research;draftGenerations=generations;summarySnapshots=summaries;friends=f;messages=m;messagePrints=prints;turns=t;companionReceipts=receipts;memoryPills=pills;roleCards=cards;roleAvatars=avatarCache.snapshot();processingRevision++}}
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
    private suspend fun loadAvatars(f:List<Friend>) {
        avatarCache.retain(f.map{it.id}.toSet())
        for(friend in f){
            if(avatarCache.cached(friend.id)!=null||avatarCache.knownMissing(friend.id))continue
            val bytes = roleAssets.avatar(friend.id)?.bytes
            if (avatarCache.cached(friend.id) == null && !avatarCache.knownMissing(friend.id)) avatarCache.put(friend.id,bytes)
        }
    }
    internal suspend fun refreshProcessing(){reload()}
    private val replyAccounting=ReplyAccounting(store,modelAccess,diagnosticClient)
    internal suspend fun reviewStatus(role:String)=replyAccounting.status(role)
    internal suspend fun reviewNow(role:String)=replyAccounting.reviewNow(role)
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
        // Re-opening the page that owns a return target must not overwrite that target
        // with itself (which turns back navigation into a loop).
        if (this.page == page && activeId == id &&
            page in setOf("detail", "role-voice", "settings-memory", "settings-memory-hub", "processing-role", "role-learning", "role-relationship")) return
        val previous = this.page
        if (this.page == "chat" && (page != "chat" || activeId != id)) leaveChat(activeId)
        if (this.page == "role-card" && page != "role-card") roleCardSummarizer.cancel()
        goingBack = false
        ProcessDiagnostics.action(if (page == "models") ProcessAction.OPEN_MODELS else ProcessAction.OPEN)
        if (page == "detail" && previous != "detail") detailReturn = if (previous == "chat") "chat" else "home"
        if (page == "settings-memory" && previous != "settings-memory") memorySettingsReturn =
            if (previous in setOf("processing-role", "role-learning", "role-relationship")) "processing-role" else "home"
        if (page == "processing-role") processingReturn = when (previous) {
            "detail" -> "detail"
            "chat" -> "chat"
            "settings-memory-hub" -> "settings-memory-hub"
            else -> "home"
        }
        if (page in setOf("role-learning", "role-relationship")) processingReturn = "detail"
        if (page == "role-voice" && previous != "role-voice") roleVoiceReturn = if (previous == "chat") "chat" else "detail"
        maintenanceTarget = null
        voiceGuideNotice = null
        modelsReturnChatId = null
        modelsTargetConfigId = null
        modelsTargetPurpose = null
        memoryChatReturnRole = null
        memoryChatReturnProcessingReturn = "home"
        memorySettingsReturnRole = null
        memorySettingsReturnDirect = false
        memorySettingsReturnProcessingReturn = "home"
        vectorModelReturnRole = null
        vectorModelReturnDirect = false
        vectorModelReturnProcessingReturn = "home"
        vectorModelReturnMode = "vectors"
        pendingMemoryEntryMode = null
        cancelSearch()
        this.page = page
        activeId = id
        error = ""
    }
    fun back() {
        if (page == "chat") leaveChat(activeId)
        goingBack = true
        if (page == "theater") { page = "chat"; return }
        if (page == "role-keepsake") { page = "detail"; error = ""; return }
        if (page == "role-card") { page = "detail"; roleCardSummarizer.cancel(); error = ""; return }
        if (page == "role-voice") {
            if (voiceGuideNotice != null || roleVoiceReturn == "chat") {
                open("chat", activeId); goingBack = true; return
            }
            page = "detail"; error = ""; return
        }
        if (page == "detail") {
            page = if (detailReturn == "chat" && activeId.isNotBlank()) "chat" else "home"
            error = ""
            return
        }
        if (page == "models" && !modelsReturnChatId.isNullOrBlank()) {
            val returnChat = modelsReturnChatId!!
            open("chat", returnChat); goingBack = true
            return
        }
        if (page == "models" && vectorModelReturnRole != null) {
            val role = vectorModelReturnRole!!
            val direct = vectorModelReturnDirect
            val returnPage = vectorModelReturnProcessingReturn
            val targetMode = vectorModelReturnMode
            open("processing-role", role)
            processingReturn = returnPage
            if (direct) maintenanceTarget = role
            pendingMemoryEntryMode = targetMode
            goingBack = true
            return
        }
        if (page == "settings-memory" && memorySettingsReturnRole != null) {
            val role = memorySettingsReturnRole!!
            val direct = memorySettingsReturnDirect
            val returnPage = memorySettingsReturnProcessingReturn
            open("processing-role", role)
            processingReturn = returnPage
            if (direct) maintenanceTarget = role
            pendingMemoryEntryMode = "manage"
            goingBack = true
            return
        }
        if (page == "toolbox-stickers" && activeId.isNotBlank()) { open("chat", activeId); goingBack = true; return }
        if (page == "toolbox-image" && activeId.isNotBlank()) { open("chat", activeId); goingBack = true; return }
        if (page == "chat" && memoryChatReturnRole != null && memoryChatReturnRole == activeId) {
            val role = activeId
            val returnPage = memoryChatReturnProcessingReturn
            memoryChatRequest.consume()
            open("processing-role", role)
            processingReturn = returnPage
            goingBack = true
            return
        }
        if (page == "processing-role" && processingReturn == "settings-memory-hub") {
            activeId = ""
            page = "settings-memory-hub"
            error = ""
            return
        }
        if (page == "settings-memory-hub") {
            page = "home"
            error = ""
            return
        }
        if (page == "search-detail") page = "search" else if (page == "settings-memory") page = memorySettingsReturn else if (page == "role-companion") page = "toolbox-contact" else if (page.startsWith("toolbox-")) page = "toolbox" else if (page == "role-prompts" || page == "role-learning" || page == "role-relationship") page = "detail" else if (page == "processing-role") page = processingReturn else { cancelSearch(); page = "home" }; error = ""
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
    internal fun sendSticker(sticker:StickerSnapshot,quote:ChatReplyQuote?=null,onPersisted:()->Unit={},onFailed:()->Unit={}):Boolean {
        if(saving||friends.none{it.id==activeId}||summaryGuard(activeId,false).sendBlocked)return false
        return runner.sendSticker(activeId,sticker,quote,onPersisted,onFailed)
    }
    internal fun retryStickerLabel(turn:ChatTurn) {
        if (turn.assistantMessageId==null && turn.friendId == activeId && !summaryGuard(activeId,false).sendBlocked) {
            runner.retry(turn, useStickerLabel=true)
        }
    }
    fun send(text:String,onPersisted:()->Unit={}):Boolean=sendImage(text,null,onPersisted=onPersisted)
    fun sendImage(text:String,image:PendingChatImage?,quote:ChatReplyQuote?=null,sendOriginal:Boolean=false,onPersisted:()->Unit={}):Boolean {
        if(saving||friends.none{it.id==activeId}||summaryGuard(activeId, false).sendBlocked)return false
        return runner.sendImage(activeId,text,image,quote,sendOriginal,onPersisted=onPersisted)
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
    internal suspend fun deleteChatMessages(plan:ChatDeletion,deleteMemories:Boolean)=withContext(NonCancellable){
        val removedSticker=SourceChanges(processing).confirmChatDeletion(plan,deleteMemories)
        if(removedSticker) withContext(Dispatchers.IO){runCatching{Stickers.collect(store)}}
        val removedStickerIds = plan.bubbles.filter { it.kind == "sticker" }.mapTo(hashSetOf()) { it.id }
        val editedNonStickerIds = plan.bubbles.filter { it.kind != "sticker" }.mapTo(hashSetOf()) { it.id }
        chatDrafts[plan.role]?.let { draft ->
            val quote = draft.quote.value
            val quoteRemoved = quote != null && (
                quote.messageId in plan.ids ||
                    (removedSticker && quote.mediaKind == "sticker" && quote.messageId in removedStickerIds) ||
                    (quote.mediaKind != "sticker" && quote.messageId in editedNonStickerIds)
                )
            if (quoteRemoved) {
                draft.quote.value = null; draft.version.longValue++
            }
        }
        if(notificationTarget in plan.ids)notificationTarget=null
        MessageNotifications.cancelMessages(store,plan.role,plan.affectedMessageIds)
        companionNotifications.reconcile()
        reload()
    }
    internal suspend fun deleteRole(plan:BackupRepository.RoleDeletion,confirmed:Boolean){
        require(confirmed){"删除角色需要再次确认"}
        withContext(NonCancellable){
            val id=plan.friendId
            store.memorySummary.requireEditable(id)
            cancelVectorBackfill(id,"")
            invalidateStarMap(id)
            LianxuModule.roles.deleteFriend(plan)
            clearChatDraft(id)
            runner.cancel(id,"role_deleted");memory.cancel(id);manualMemoryJobs[id]?.cancel()
            synchronized(vectorBackfillLock){_vectorBackfillStates.value=_vectorBackfillStates.value-id}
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
    internal fun saveRoleCard(id:String,card:RoleCard){
        save{store.saveRoleCard(id,card);reload();back()}
    }
    fun saveCharacter(id:String,name:String,definition:String,expression:String,opening:String,extra:String,initialRelationship:String,thinkingPrompt:String){
        if(name.isBlank()||definition.isBlank()){error="请填写名字和角色设定。";return}
        save{store.saveConfigured(id,name){old->old.copy(characterDefinition=definition,expression=expression,opening=opening,extra=extra,initialRelationship=initialRelationship,thinkingPrompt=thinkingPrompt.ifBlank{""})};LianxuModule.roles.sync();reload();back()}
    }
    fun setRoleAvatar(id:String,mime:String,bytes:ByteArray){
        if(friends.none{it.id==id})return
        save{
            val prepared=withContext(Dispatchers.IO){prepareRoleAvatar(bytes)}
            roleAssets.put(id,RoleAssets.Asset("avatar.jpg","avatar",prepared.first,prepared.second))
            LianxuModule.roles.sync()
            avatarCache.put(id,prepared.second)
            roleAvatars=roleAvatars+(id to prepared.second)
        }
    }
    fun clearRoleAvatar(id: String) = save {
        roleAssets.clearAvatar(id)
        avatarCache.put(id, null)
        roleAvatars = roleAvatars - id
    }
    private suspend fun refreshUserAvatar(){
        userAvatar=withContext(Dispatchers.IO){runCatching{UserAvatarData.checked(store.preference(UserAvatarData.KEY,""))}.getOrNull()}
    }
    fun setUserAvatar(uri:android.net.Uri){
        saveUserAvatar {
            val resolver=getApplication<Application>().contentResolver
            requireNotNull(resolver.openInputStream(uri)).use{UserAvatarData.prepare(BackupArchive.bounded(it,AVATAR_INPUT_LIMIT))}
        }
    }
    fun setUserAvatarBytes(bytes: ByteArray) = saveUserAvatar { UserAvatarData.prepare(bytes) }
    fun clearUserAvatar() = saveUserAvatar { "" }
    private fun saveUserAvatar(prepare: () -> String) = save {
        val raw = withContext(Dispatchers.IO) { prepare() }
        LocalStep.AVATAR.observe(result = LocalResult::insert) { store.savePreference(UserAvatarData.KEY,raw) }
        refreshUserAvatar()
    }
    private fun save(block: suspend () -> Unit) { saving=true; error=""; viewModelScope.launch { try { block() } catch(e: Exception) {error="保存未完成，请重试。"} finally {saving=false} } }
}

