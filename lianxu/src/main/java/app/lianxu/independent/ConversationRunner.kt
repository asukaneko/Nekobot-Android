package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import java.util.UUID

/** Test-only observer for slow-playback validation threads; production leaves it null. */
internal object ChatPlaybackProbe {
    @Volatile internal var onCheck: ((Thread)->Unit)?=null
}

/** Test-only hooks for acknowledgement timing; production leaves them null. */
internal object ChatReplyTestProbe {
    @Volatile internal var beforeRecordSpoken: (suspend () -> Unit)?=null
    @Volatile internal var onHopShownMiss: (() -> Unit)?=null
    @Volatile internal var onHopShown: ((Boolean) -> Unit)?=null
}

/** Same-hop tool prose is absorbed when the final reply ends with that exact text-bubble sequence. */
internal fun sameHopAbsorbId(lead:MemoryWriteLead?,finalTextBubbles:List<String>):String? {
    if(lead==null||lead.text.isBlank()||finalTextBubbles.isEmpty())return null
    val leadBubbles=ChatBubbleSegments.split(lead.text)
    return lead.activityId.takeIf{leadBubbles.isNotEmpty()&&finalTextBubbles.size>=leadBubbles.size&&finalTextBubbles.takeLast(leadBubbles.size)==leadBubbles}
}

/** User text is durable before draft acknowledgement; only the owning attempt can append a reply. */
class ConversationRunner(private val scope:CoroutineScope,private val store:Store,private val vault:ModelVault,private val client:TextChatClient,private val processing:ProcessingRepository,private val memory:MemoryEngine,private val changed:suspend()->Unit,private val notice:(String)->Unit,private val settled:suspend()->Unit={},private val displayReplies:Boolean=false,private val ownForegroundRequests:Boolean=false,private val isReadingChat:((String)->Boolean)?=null,private val appInForeground:(()->Boolean)?=null,private val onIdle:()->Unit={},private val pacingClock:()->Long=android.os.SystemClock::elapsedRealtime) {
    private val ledger=ChatLedger(store)
    private val modelStatus=ModelStatusStore(store,vault.statusNamespace)
    private val companion=CompanionRepository(store){AppServices.companionClock()}
    private val vectors=MemoryVectorIndex(processing,ModelAccess(vault))
    var sending by mutableStateOf(emptySet<String>());private set
    internal var previews by mutableStateOf(emptyMap<String,ChatReplyPreview>());private set
    /** What the panel showed when an external cancel clears the preview before the task records it. */
    private val shownSnapshots=java.util.concurrent.ConcurrentHashMap<String,ChatReplyPreview>()
    internal val foregroundRequests = mutableStateMapOf<String, String>()
    internal var replying by mutableStateOf(emptySet<String>());private set
    private val pausedComposers=mutableSetOf<String>()
    fun composerChanged(role:String, paused:Boolean) {
        if(paused)pausedComposers.add(role) else pausedComposers.remove(role)
        attempts[role]?.wait?.pause(paused)
    }
    fun leaveChat(role:String) {
        pausedComposers.remove(role)
        attempts[role]?.wait?.release()
    }
    private val jobs=mutableMapOf<String,Job>()
    private val activeTurns=mutableMapOf<String,ChatTurn>()
    private val leases=mutableMapOf<String,ChatAttemptLease>()
    private val attempts=mutableMapOf<String,AttemptState>()
    private val inputs=ChatInputQueue<AttemptState>(scope)
    private data class Auth(val config:ModelConfig,val key:String,val configVersion:Long)
    private sealed interface AuthOutcome {
        data class Ready(val auth:Auth):AuthOutcome
        data class Failed(val failure:ChatFailure):AuthOutcome
    }
    private fun modelStampKey(turnId:String)=ReplyDelay.WAIT_PREFIX+"model:"+turnId
    private fun clearModelStamp(turnId:String){
        store.writableDatabase.delete("preferences","key=?",arrayOf(modelStampKey(turnId)))
    }
    private suspend fun auth(configId:String,boundRecordStamp:String?):AuthOutcome=withContext(Dispatchers.IO){AppMutationGate.read{
        if(boundRecordStamp!=null && vault.recordStamp(configId)!=boundRecordStamp)
            return@read AuthOutcome.Failed(ChatFailure.SOURCE_CHANGED)
        val config=vault.list().find{it.id==configId}
            ?:return@read AuthOutcome.Failed(if(configId.isNotBlank())ChatFailure.SOURCE_CHANGED else ChatFailure.MISSING_CONFIG)
        val key=vault.secret(configId)
        if(key.isBlank())AuthOutcome.Failed(ChatFailure.MISSING_CONFIG) else AuthOutcome.Ready(Auth(config,key,vault.configVersion(configId)))
    }}
    fun sendSticker(friendId:String,sticker:StickerSnapshot,quote:ChatReplyQuote?=null,onPersisted:()->Unit={},onFailed:()->Unit={}):Boolean {
        if(AppMutationGate.read{vault.purposeId(ModelPurpose.CHAT)}.isBlank()){
            notice(ChatFailure.MISSING_CONFIG.display)
            return false
        }
        stop(friendId,"new_message")
        launch(friendId,"",null,onPersisted,quote=quote,sticker=sticker,onFailed=onFailed)
        return true
    }
    fun send(friendId:String,input:String,onPersisted:()->Unit):Boolean=sendImage(friendId,input,null,onPersisted=onPersisted)
    fun sendImage(friendId:String,input:String,image:PendingChatImage?,quote:ChatReplyQuote?=null,sendOriginal:Boolean=false,onFailed:()->Unit={},onPersisted:()->Unit):Boolean {
        if((input.isBlank()&&image==null)||input.length>2000)return false
        stop(friendId,"new_message")
        launch(friendId,input,null,onPersisted,image,quote=quote,sendOriginal=sendOriginal,onFailed=onFailed);return true
    }
    fun stop(friendId:String,origin:String="user_stop"){
        attempts[friendId]?.let{it.keepSpoken=true;it.replacedByInput=origin=="new_message";it.delivery.stop()}
        cancel(friendId,origin)
    }
    internal fun acknowledge(friendId:String,turnId:String,attempt:Int,count:Int,ordered:Boolean=false){
        if(isReadingChat?.invoke(friendId)==false)return
        advance(friendId,turnId,attempt,count,ordered)
    }
    /**
     * Layout acknowledgement is a pure-memory hot path. Only a genuinely new bubble schedules
     * a serial IO write; visible/completed advance on Main only after recordSpoken succeeds.
     * Returns true when this call queued work (completion completes with the durable result).
     */
    private fun advance(friendId:String,turnId:String,attempt:Int,count:Int,ordered:Boolean,away:Boolean=false,
                        completion:CompletableDeferred<Boolean>?=null):Boolean {
        val st=attempts[friendId]?:run{completion?.complete(false);return false}
        val t=st.turn?:run{completion?.complete(false);return false}
        if(t.id!=turnId||t.attempt!=attempt||ordered!=(st.delivery.orderedParts!=null)){completion?.complete(false);return false}
        if(st.invalidated){completion?.complete(false);return false}
        val target=count.coerceAtLeast(0)
        if(!st.delivery.shouldScheduleAcknowledgement(target,ordered,st.inflightVisible))return false
        val lease=leases[friendId]?:run{completion?.complete(false);return false}
        if(leases[friendId]!==lease||!lease.isActive()){completion?.complete(false);return false}
        val preview=st.delivery.previewAcknowledgement(target,ordered)
            ?:run{completion?.complete(false);return false}
        if(!preview.changed)return false
        st.inflightVisible=target
        st.pendingAck=preview
        val previous=st.displaySave
        val job=scope.launch(NonCancellable){
            previous?.join()
            if(st.invalidated){completion?.complete(false);return@launch}
            ChatReplyTestProbe.beforeRecordSpoken?.invoke()
            val saved=try{
                withContext(Dispatchers.IO){
                    ledger.recordSpoken(t.id,t.attempt,preview.spoken,st.epoch,st.current,lease,preview.stickerShown)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                Diagnostics.failure("chat.display.save.failed",e,mapOf("turn" to t.id))
                runCatching{ledger.fail(t.id,t.attempt,ChatFailure.STORAGE,partialReasoning=st.partialReasoning)}
                withContext(Dispatchers.Main.immediate){if(attempts[friendId]===st){notice(ChatFailure.STORAGE.display);cancel(friendId)}}
                completion?.complete(false)
                return@launch
            }
            withContext(Dispatchers.Main.immediate){
                val same=attempts[friendId]===st
                val leaseActive=lease.isActive()
                if(saved){
                    if(same&&leases[friendId]===lease&&leaseActive&&!st.invalidated){
                        st.delivery.acknowledge(target,ordered)
                        if(st.delivery.orderedParts==null&&st.delivery.responseShown>0)st.hopShown=true
                        st.pendingAck=null
                        val shownAt=pacingClock()
                        st.lastShownAt=shownAt
                        previews[friendId]?.takeIf{it.turnId==t.id&&it.attempt==t.attempt}?.let{
                            previews=previews+(friendId to it.copy(visible=st.delivery.visible,lastShownAt=shownAt))
                        }
                        completion?.complete(true)
                    }else completion?.complete(false)
                }else{
                    if(same&&leaseActive&&leases[friendId]===lease){
                        st.inflightVisible=st.delivery.visible
                        st.pendingAck=null
                        st.invalidated=true
                        st.validationFailed.complete(Unit)
                    }
                    completion?.complete(false)
                }
            }
        }
        st.displaySave=job
        return true
    }
    fun retry(turn:ChatTurn,allowEmptySuperseded:Boolean=false,useStickerLabel:Boolean=false):Boolean {
        if(turn.friendId in sending)return false
        if(useStickerLabel && turn.assistantMessageId!=null)return false
        launch(turn.friendId,null,turn.id,{},allowEmptySuperseded=allowEmptySuperseded,
            labelOnlyAttempt=turn.attempt.takeIf { useStickerLabel })
        return true
    }
    fun cancel(friendId:String,origin:String="caller"){
        val lease=leases.remove(friendId)?:return;lease.cancel()
        // A cancelled transport can return late. Its revoked lease cannot publish or run tools;
        // do not make the next reply wait for that transport to acknowledge cancellation.
        val lock=CompanionRuntime.mutex(friendId)
        runCatching{if(lock.holdsLock(lease))lock.unlock(lease)}
        foregroundRequests.remove(friendId)
        val state=attempts[friendId]
        val partialReasoning=state?.partialReasoning.orEmpty()
        jobs.remove(friendId)?.cancel(ChatRequestCancellation(origin));sending=sending-friendId;replying=replying-friendId
        ChatRequestOwner.release(state?.owner)
        activeTurns.remove(friendId)?.let{turn->scope.launch(NonCancellable+Dispatchers.Main.immediate){
            state?.displaySave?.join()
            if(previews[friendId]?.let{it.turnId==turn.id&&it.attempt==turn.attempt}==true){
                // The task's own catch may run later; keep what the panel showed so it can still be logged.
                previews[friendId]?.let{shownSnapshots["${it.turnId}:${it.attempt}"]=it}
                previews=previews-friendId
            }
            val failure=serviceFailure(origin)
            if(failure!=null)ledger.fail(turn.id,turn.attempt,failure,partialReasoning=partialReasoning)
            else if(origin!="new_message"){
                if(state?.keepSpoken==true&&state.epoch==AppMutationGate.dataEpoch())interrupt(state)
                else ledger.cancel(turn.id,turn.attempt,partialReasoning)
            }
            changed()
        }}
    }
    private fun serviceFailure(origin:String)=when(origin){
        "service_timeout"->ChatFailure.TIMEOUT
        "service_rejected","service_destroyed"->ChatFailure.INTERRUPTED
        else->null
    }
    internal val hasActiveAttempts get()=attempts.isNotEmpty()
    fun cancelAll(){leases.keys.toList().forEach{cancel(it)}}
    /** A failure while settling must never strand the per-role lock, or the role stops answering. */
    private suspend fun releaseRole(friendId:String,turn:ChatTurn?,settled:Settlement,lease:ChatAttemptLease,locked:Boolean,lock:kotlinx.coroutines.sync.Mutex){
        try{
            if (turn != null && !settled.committed) withContext(NonCancellable) {
                ledger.settleActivities(turn.id, turn.attempt, lease.wasCommitted(), settled.recordAccepted, memorySaved = false)
            }
        }catch(e:Exception){
            Diagnostics.failure("chat.settle.failed",e,mapOf("character" to friendId,"turn" to turn?.id))
        }finally{
            if(turn!=null&&!settled.committed)withContext(NonCancellable){
                runCatching{
                    val hasReceipt=store.readableDatabase.rawQuery("SELECT 1 FROM received_chat_replies WHERE turn_id=? AND attempt=?",
                        arrayOf(turn.id,turn.attempt.toString())).use{it.moveToFirst()}
                    if(!hasReceipt)store.writableDatabase.delete("preferences","key=?",arrayOf(Stickers.pinKey(turn)))
                }
            }
            // Also refresh failure and cancellation receipts settled during cleanup.
            turn?.let{runCatching{clearModelStamp(it.id)}}
            withContext(NonCancellable){runCatching{changed()}}
            if(locked&&lock.holdsLock(lease))runCatching{lock.unlock(lease)}
            runCatching{CompanionRuntime.leave(friendId)}
        }
    }
    internal suspend fun restoreReceived(){
        ledger.waitingTurns().filterNot { it.friendId in sending }.forEach { turn -> launch(turn.friendId,null,null,{},waitingTurn=turn) }
        ledger.claimReceived().forEach{(turn,result)->launch(turn.friendId,null,null,{},recovered=turn to result)}
    }
    private fun launch(friendId:String,input:String?,retryId:String?,onPersisted:()->Unit,image:PendingChatImage?=null,recovered:Pair<ChatTurn,ReceivedChatReply>?=null,quote:ChatReplyQuote?=null,allowEmptySuperseded:Boolean=false,sticker:StickerSnapshot?=null,waitingTurn:ChatTurn?=null,labelOnlyAttempt:Int?=null,sendOriginal:Boolean=false,onFailed:()->Unit={}){
        val imageHold=image?.retain()
        // Bind the default chat model and its exact on-disk record at enqueue; explicit retry reads
        // the latest pair at retry time. A delayed wait must not silently use an edited endpoint.
        val boundConfigId=AppMutationGate.read { vault.purposeId(ModelPurpose.CHAT) }
        val boundRecordStamp=if(boundConfigId.isBlank())null else AppMutationGate.read { vault.recordStamp(boundConfigId).takeIf{it.isNotEmpty()} }
        CompanionRuntime.foreground(friendId)
        val lease=ChatAttemptLease();leases[friendId]=lease;sending=sending+friendId
        val st=AttemptState();attempts[friendId]=st
        st.wait.pause(friendId in pausedComposers)
        // Registration happens synchronously with the user's click, before media or network preparation.
        if(ownForegroundRequests){
            st.owner=ChatRequestOwner.begin(store.applicationContext){reason->
                if(attempts[friendId]===st){
                    st.serviceFailure=serviceFailure(reason)
                    if(st.serviceFailure==null)stop(friendId,reason)else cancel(friendId,reason)
                }
            }
        }
        val prepared=inputs.submit(friendId){previous->
            var persisted=false
            try{
            if(st.epoch!=AppMutationGate.dataEpoch()){runCatching{onFailed()};return@submit st}
            previous?.displaySave?.join()
            if(previous?.keepSpoken==true&&previous.epoch==AppMutationGate.dataEpoch())interrupt(previous)
            st.delaySeconds=if(input!=null) ReplyDelay.seconds(store) else 0
            st.turn=waitingTurn?:recovered?.first?:run{
                companion.beginInput(friendId)
                if(retryId==null)ledger.begin(friendId,input!!,boundConfigId,UUID.randomUUID().toString(),st.epoch,image,quote,sticker,st.delaySeconds>0,previous?.turn?.id,sendOriginal)
                else ledger.retry(retryId,boundConfigId,st.epoch,allowEmptySuperseded,resendArchivedText=allowEmptySuperseded,labelOnlyAttempt=labelOnlyAttempt)
            }
            st.turn?.let{t->
                st.boundRecordStamp=if(waitingTurn!=null)store.preference(modelStampKey(t.id),"").takeIf{it.isNotEmpty()}else boundRecordStamp
                if(st.delaySeconds>0)st.boundRecordStamp?.let{stamp->store.savePreference(modelStampKey(t.id),stamp)}
                st.initialSpoken=ledger.spoken(t.id)
                st.delivery.restore(st.initialSpoken)
                Diagnostics.event("chat.persisted",mapOf("character" to friendId,"turn" to t.id,"attempt" to t.attempt,"input" to Diagnostics.raw(input),"retry" to (retryId==t.id)))
                if(leases[friendId]===lease)activeTurns[friendId]=t
                else if(st.keepSpoken)ledger.interrupt(t.id,t.attempt,st.delivery.spoken,st.replacedByInput) else ledger.cancel(t.id,t.attempt)
                runCatching{onPersisted()}
                persisted=true
            }
            if(!persisted)runCatching{onFailed()}
            runCatching{changed()};st
            }catch(e:Exception){if(!persisted)runCatching{onFailed()};throw e}
            finally{imageHold?.close()}
        }
        val ownerContext=st.owner?.job?:kotlin.coroutines.EmptyCoroutineContext
        jobs[friendId]=scope.launch(ownerContext+Diagnostics.context("chat"),start=CoroutineStart.UNDISPATCHED){
            // The turn body lives in runAttempt: one giant suspend lambda made the debuggable runtime
            // lose this frame's catch/finally once a cancelled reply resumed (the test process crashed,
            // or cleanup was skipped and the role lock stayed held). try/catch/finally stay in this small frame.
            val roleLock=CompanionRuntime.mutex(friendId)
            try {
                prepared.await()
                if(st.delaySeconds>0 || waitingTurn!=null) {
                    st.wait.await(st.delaySeconds)
                    val current=st.turn?:return@launch
                    st.batchFirst=ledger.claimWait(current)?:return@launch
                }
                currentCoroutineContext().ensureActive()
                replying=replying+friendId
                st.owner?.let{owner->
                    if(withTimeoutOrNull(10_000){owner.started.await()}!=true)throw CompanionModelFailure(ChatFailure.FOREGROUND_UNAVAILABLE)
                    if (leases[friendId] === lease) foregroundRequests[friendId] = owner.id
                }
                if(recovered==null)runAttempt(friendId,retryId?.takeIf{it==st.turn?.id},lease,roleLock,st)
                else restoreDelivery(recovered.first,recovered.second,lease,roleLock,st)
            }catch(e:android.database.sqlite.SQLiteException){
                st.turn?.let{shownOnce(st,friendId,it.id,it.attempt,if(lease.wasCommitted())"success" else "storage",mapOf("failure" to ChatFailure.STORAGE.name))}
                Diagnostics.failure("chat.storage.failed",e,mapOf("character" to friendId,"turn" to st.turn?.id))
                withContext(NonCancellable){runCatching{st.turn?.let{ledger.fail(it.id,it.attempt,ChatFailure.STORAGE,partialReasoning=st.partialReasoning)}};notice(ChatFailure.STORAGE.display);changed()}
            }catch(e:CompanionModelFailure){
                // The plan path surfaces a failed reply as an exception; what the panel already showed
                // must still be recorded instead of vanishing with the turn.
                st.turn?.let{shownOnce(st,friendId,it.id,it.attempt,if(lease.wasCommitted())"success" else "failure",mapOf("failure" to e.failure.name.uppercase()))}
                st.turn?.let{ledger.fail(it.id,it.attempt,e.failure,e.detail,e.meta,st.partialReasoning)};changed()
            }catch(e:CancellationException){
                // Cancelling the turn clears the preview; record what had already been shown first.
                st.turn?.let{shownOnce(st,friendId,it.id,it.attempt,if(lease.wasCommitted())"success" else "cancelled")}
                Diagnostics.event("chat.cancelled",mapOf("character" to friendId,"turn" to st.turn?.id))
                withContext(NonCancellable){st.turn?.let{if(st.serviceFailure!=null)ledger.fail(it.id,it.attempt,requireNotNull(st.serviceFailure),partialReasoning=st.partialReasoning)else if(st.keepSpoken&&st.epoch==AppMutationGate.dataEpoch())interrupt(st)else ledger.cancel(it.id,it.attempt,st.partialReasoning)};changed()};throw e
            }catch(e:Exception){
                st.turn?.let{shownOnce(st,friendId,it.id,it.attempt,if(lease.wasCommitted())"success" else "error",mapOf("error_type" to e.javaClass.name))}
                Diagnostics.failure("chat.failed",e,mapOf("character" to friendId,"turn" to st.turn?.id))
                // Only a real "cannot reach the service" is 网络连不上; timeouts and other IO errors keep their own words.
                val reason=if(unreachable(e))ChatFailure.NETWORK else ChatFailure.UNKNOWN
                withContext(NonCancellable){st.turn?.let{ledger.fail(it.id,it.attempt,reason,Diagnostics.redact("${e.javaClass.simpleName}: ${e.message.orEmpty()}").take(HttpsTextChatClient.DETAIL_LIMIT),partialReasoning=st.partialReasoning)};changed()}
                if(leases[friendId]===lease)notice("本次会话未完成，原消息已保留；可检查配置后手动重试。")
            }finally{
                if (foregroundRequests[friendId] == st.owner?.id) foregroundRequests.remove(friendId)
                ChatRequestOwner.release(st.owner)
                withContext(NonCancellable){
                    st.displaySave?.join()
                    // Also cover failure/cancellation just after a bubble's layout acknowledgement.
                    st.turn?.let{t->runCatching{ledger.recordSpoken(t.id,t.attempt,st.delivery.spoken,st.epoch,st.current,lease)}}
                }
                if(st.gated){ReplyGate.leave(friendId);st.gated=false}
                releaseRole(friendId,st.turn,st.settled,lease,st.locked,roleLock)
                withContext(NonCancellable+Dispatchers.Main.immediate){
                    st.turn?.let{owned->if(previews[friendId]?.let{it.turnId==owned.id&&it.attempt==owned.attempt}==true)previews=previews-friendId;shownSnapshots.remove("${owned.id}:${owned.attempt}")}
                    if(attempts[friendId]===st)attempts.remove(friendId)
                    if(leases[friendId]===lease){leases.remove(friendId);jobs.remove(friendId);activeTurns.remove(friendId);sending=sending-friendId;replying=replying-friendId}
                }
                withContext(NonCancellable){
                    runCatching { ResearchRuntime.publishWaiting(store,vault,friendId) }
                    runCatching{settled()}
                    runCatching{ReplyAccountingScheduler.enqueue(store,friendId)}
                }
                if(attempts.isEmpty())onIdle()
            }
        }
    }
    private suspend fun interrupt(st:AttemptState) {
        val turn=st.turn ?: return
        // Wait for any queued acknowledgement write before choosing the durable prefix.
        st.displaySave?.join()
        // A bubble confirmed by layout or an away notification stays durable only when its
        // source is still valid independently of the cancelled lease. Otherwise discard the
        // unvalidated pending acknowledgement and keep only the already-durable prefix.
        val pending=st.pendingAck?.takeIf{it.changed&&it.visible>st.delivery.visible}
        val allowPending=pending!=null&&withContext(Dispatchers.IO){runCatching{st.sourceValid()}.getOrDefault(false)}
        if(!allowPending)st.pendingAck=null
        val spoken=if(allowPending)pending!!.spoken else st.delivery.spoken
        val parts=if(allowPending)pending!!.shownParts else st.delivery.shownParts
        if(ledger.interrupt(turn.id,turn.attempt,spoken,st.replacedByInput,st.partialReasoning,st.sticker,parts)) {
            val notices=st.notifications?.takeIf { it.submitted } ?: return
            ledger.deliveredMessageId(turn,TurnState.SUPERSEDED)?.let { id ->
                runCatching { notices.finish(id) }.onFailure { Diagnostics.failure("chat.reply.notification.failed",it) }
            }
        }
    }

    private suspend fun finalTranscript(turn:ChatTurn,st:AttemptState,pace:Boolean,current:()->Boolean,
                                        until:()->Long?={null}):String {
        val role=turn.friendId
        var awayBubbles=0
        suspend fun checkCurrent()=withContext(Dispatchers.IO){current()}
        if(pace&&!checkCurrent())throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
        while(pace && !st.delivery.completed.isCompleted){
            currentCoroutineContext().ensureActive()
            if(st.invalidated)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            if(st.validationFailed.isCompleted){checkCurrent();throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)}
            if(isReadingChat?.invoke(role)!=false){
                val untilMs=until()?.let{(it-System.currentTimeMillis()).coerceAtLeast(50L)}
                val waitMs=minOf(1000L,untilMs?:1000L)
                val outcome=withTimeoutOrNull(waitMs){
                    select<Boolean>{
                        st.delivery.completed.onAwait{true}
                        st.validationFailed.onAwait{false}
                    }
                }
                if(st.invalidated)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
                if(outcome==false){checkCurrent();throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)}
                if(!st.delivery.completed.isCompleted&&!checkCurrent())throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
                continue
            }
            // A layout acknowledgement already queued must become durable before we emit the next away bubble.
            st.displaySave?.join()
            if(st.delivery.completed.isCompleted)break
            if(st.invalidated)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            val index=st.delivery.visible
            val segments=st.delivery.pacingSegments
            if(index>=segments.size){
                if(st.delivery.completed.isCompleted)break
                throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            }
            val remaining=ReplyPacing.remaining(index,segments,st.lastShownAt,pacingClock())
            if(remaining>0){delay(remaining.coerceAtMost(100));continue}
            val end=if(awayBubbles+1==MessageNotifications.MAX_BUBBLES) segments.size else index+1
            val parts=st.delivery.orderedParts
            val body=(index until end).joinToString("\n") { i ->
                if(parts?.get(i)?.sticker==true)requireNotNull(st.sticker).summary else segments[i]
            }
            val notifications=st.notifications ?: ChatReplyNotifications.Paced(store,turn).also { st.notifications=it }
            var sourceInvalid=false
            suspend fun stillAway():Boolean{
                val currentOk=withContext(Dispatchers.IO){current()}
                if(!currentOk){sourceInvalid=true;return false}
                return isReadingChat?.invoke(role)!=true&&st.delivery.visible==index&&!st.invalidated
            }
            if(!checkCurrent())throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            val posted=try {
                notifications.post(awayBubbles,body,end<segments.size){stillAway()}
            } catch(e:CancellationException){throw e}
            catch(e:Exception){Diagnostics.failure("chat.reply.notification.failed",e);false}
            val completion=CompletableDeferred<Boolean>()
            var scheduled=false
            if(posted){
                // The system notification is already visible. Register this prefix on Main before
                // any further IO suspension so an immediate stop cannot lose the notified bubble.
                scheduled=withContext(Dispatchers.Main.immediate){
                    advance(role,turn.id,turn.attempt,end,parts!=null,away=true,completion=completion)
                }
            }else{
                if(sourceInvalid||!checkCurrent())throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
                if(isReadingChat?.invoke(role)==true||st.delivery.visible!=index)continue
                scheduled=withContext(Dispatchers.Main.immediate){
                    advance(role,turn.id,turn.attempt,end,parts!=null,away=true,completion=completion)
                }
            }
            if(scheduled){
                val saved=withTimeoutOrNull(30_000){completion.await()}?:false
                if(!saved)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            }else if(st.delivery.visible<end){
                throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            }
            awayBubbles++
        }
        st.displaySave?.join()
        return st.delivery.transcript
    }

    private fun submitVoiceParts(turn:ChatTurn,reply:ReceivedChatReply,body:String,owner:ChatRequestOwner.Attempt?) {
        val target=reply.voiceTarget ?: return
        val parts=OrderedChatReply.decode(body,reply.replyLayout) ?: return
        val app=store.applicationContext
        val account=BreezeVoiceAccount(app)
        val lastVoice=parts.indexOfLast { it.voice }
        val ids=parts.mapIndexedNotNull{index,part->if(part.voice)OrderedChatReply.audioKey(turn,body,index,part) else null}
        ChatVoiceDelivery.registerPending(app,turn.friendId,ids)
        val newJobs=mutableListOf<Job>()
        val tones=reply.voiceTones.orEmpty()
        val guidances=reply.voiceGuidances.orEmpty()
        var voiceIndex=-1
        parts.forEachIndexed { index,part ->
            if(part.voice){
                voiceIndex++
                val aiTone=tones.getOrNull(voiceIndex)
                val aiGuidance=guidances.getOrNull(voiceIndex)
                val id=OrderedChatReply.audioKey(turn,body,index,part)
                ChatVoiceDelivery.submit(app,turn.friendId,id,valid={
                    account.target(turn.friendId)==target && store.readableDatabase.rawQuery(
                        """SELECT m.body,p.value FROM chat_turns t JOIN messages m ON m.id=t.assistant_message_id
                            LEFT JOIN preferences p ON p.key=?||t.id WHERE t.id=? AND t.attempt=? AND t.state='COMPLETED'
                            AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.message_id=m.id AND s.deleted=1)""",
                        arrayOf(OrderedChatReply.PREFIX,turn.id,turn.attempt.toString())).use { cursor ->
                        if(!cursor.moveToFirst())false else {
                            val current=cursor.getString(0)
                            OrderedChatReply.decode(current,cursor.getString(1))?.withIndex()?.any{(position,value)->
                                value.voice && value.text==part.text && OrderedChatReply.audioKey(turn,current,position,value)==id
                            }==true
                        }
                    }
                },trace=VoiceTrace(turn.id,turn.attempt,target.provider,index),visibility={
                    when(appInForeground?.invoke()){
                        false->VoiceStatus.APP_BACKGROUND
                        true->if(isReadingChat?.invoke(turn.friendId)==true) VoiceStatus.CHAT_VISIBLE else VoiceStatus.OTHER_PAGE
                        null->VoiceStatus.VISIBILITY_UNKNOWN
                    }
                },onFallback={
                    val changedRow=Store(app,store.databaseName).use{fallback->
                        VoiceFallback.downgradeTurn(fallback,turn.id,turn.attempt,part.text,id)
                    }
                    if(changedRow)withContext(Dispatchers.Main.immediate){runCatching{changed()}}
                }){
                    val direction=resolveVoiceDirection(account.voiceDirector(turn.friendId),aiTone,aiGuidance)
                    account.synthesize(turn.friendId,RequestedVoiceReply(part.text,target,direction.instructions,direction.guidanceScale),moreVoiceParts=index<lastVoice)
                }?.let{newJobs+=it}
            }
        }
        keepVoiceAlive(owner,newJobs)
    }
    private fun keepVoiceAlive(owner:ChatRequestOwner.Attempt?,jobs:List<Job>){
        val tracked=jobs.filter{!it.isCompleted}
        if(tracked.isEmpty())return
        val chat=owner?:return
        if(ChatRequestOwner.active[chat.id]!==chat||!chat.promoted())return
        val remaining=java.util.concurrent.atomic.AtomicInteger(tracked.size)
        val slot=ChatRequestOwner.attach("正在生成语音"){ _ -> tracked.forEach{it.cancel()} }?:return
        if(ChatRequestOwner.active[slot.id]!==slot){tracked.forEach{it.cancel()};return}
        val release={
            if(remaining.decrementAndGet()==0){
                val action={
                    if(ChatRequestOwner.active[slot.id]===slot)ChatRequestOwner.release(slot)
                }
                if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())action()
                else android.os.Handler(android.os.Looper.getMainLooper()).post(action)
            }
        }
        tracked.forEach{job->job.invokeOnCompletion{release()}}
    }

    private suspend fun notifySavedReply(turn: ChatTurn, pace:Boolean, staged:ChatReplyNotifications.Paced?) {
        savedReplyNotification(turn, isReadingChat, { ledger.deliveredMessageId(turn) },
            { id ->
                if(staged?.submitted==true){staged.finish(id);LocalResult.SUBMITTED}
                else if(pace)LocalResult.VISIBLE
                else ChatReplyNotifications.post(store, turn, id, isReadingChat)
            },
            { error -> Diagnostics.failure("chat.reply.notification.failed", error) })
    }

    private suspend fun restoreDelivery(turn:ChatTurn,reply:ReceivedChatReply,lease:ChatAttemptLease,lock:kotlinx.coroutines.sync.Mutex,st:AttemptState){
        lock.lock(lease);st.locked=true
        ReplyGate.enter(turn.friendId);st.gated=true
        val context=ledger.context(turn.id)
        val (config,configVersion,configs)=withContext(Dispatchers.IO){AppMutationGate.read{
            val all=vault.list()
            val found=all.find{it.id==turn.configId}?:return@read null
            Triple(found,vault.configVersion(turn.configId),all)
        }}?:throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
        val route=ChatImageRoute(store,vault,client,turn,config,st.epoch){lease.isActive()}
        route.configSnapshot=configs
        val referencesStamp=if(reply.referencesStamp.startsWith("v3:"))reply.referencesStamp else
            processing.tx{db->ReferenceStamp.restore(processing,db,turn.friendId,reply.referencesStamp)}?:throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
        // The completed reply was already saved locally: default-model switches or unrelated config edits
        // no longer invalidate slow playback / cold restore; data edits and this config's own edit/delete still do.
        fun receivedSourceValid():Boolean=
            AppMutationGate.dataEpoch()==st.epoch&&vault.configVersion(turn.configId)==configVersion&&
                config.matchesReceivedStamp(reply.configStamp)&&ledger.hasReceived(turn.id,turn.attempt)&&route.validReceived(store.readableDatabase,reply.images)&&
                companion.chatCurrent(store.readableDatabase,reply.companion)&&processing.referenceCurrent(turn.friendId,referencesStamp)
        fun current():Boolean{
            ChatPlaybackProbe.onCheck?.invoke(Thread.currentThread())
            return lease.isActive()&&receivedSourceValid()
        }
        if(!context.matchesStamp(reply.contextStamp)||!withContext(Dispatchers.IO){current()})throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
        st.sourceValid=::receivedSourceValid
        st.current=::current
        st.settled.recordAccepted=reply.recordAccepted
        val tools=MemoryTools(processing,turn,context.input,ProcessingRepository.References(emptyList(),emptyList(),referencesStamp,reply.memory.at),active=::current)
        reply.research?.let{tools.researchJournal.restore(it)}
        val absorbedBefore=reply.absorbedBeforeIds.orEmpty().toSet()
        val activities=ledger.activities(turn.id).map{activity->
            if(activity.attempt==turn.attempt&&activity.id in absorbedBefore&&activity.before.isNotEmpty())activity.copy(before="") else activity
        }
        val body=reply.bubbles.joinToString("\n\n")
        st.sticker=reply.sticker
        if(reply.sticker==null)st.delivery.restoreFinal(reply.bubbles)
        else st.delivery.restoreSticker(requireNotNull(OrderedChatReply.decode(body,reply.replyLayout)),st.initialSpoken,reply.stickerShown)
        val pace=displayReplies && config.streamReplies && (reply.replyLayout==null || (reply.sticker!=null && st.delivery.orderedParts?.none { it.voice } == true))
        if(pace)previews=previews+(turn.friendId to ChatReplyPreview(turn.id,turn.attempt,text=body,reasoning=reply.reasoning,
            phase=ChatReplyPhase.REPLYING,tools=activities,bubbles=st.delivery.pacingSegments,visible=st.delivery.visible,
            sticker=st.sticker,stickerIndex=st.delivery.orderedParts?.indexOfFirst{it.sticker} ?: -1))
        val transcript=finalTranscript(turn,st,pace,::current){ReferenceStamp.until(referencesStamp)}
        val saved=ledger.finishWithMemory(turn.id,turn.attempt,transcript,lease,reply.contextStamp,{db->
            route.commit(db,reply.images)
            val memorySaved=tools.commit(db,reply.memory,reply.recoveredWrites.orEmpty())
            companion.finishReply(db,turn,reply.companion)
            finishDelivery(db, turn, reply, memorySaved)
        },reply.reasoning,reply.sticker,reply.replyLayout,::current)
        if(!saved)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
        st.settled.committed=true
        submitVoiceParts(turn,reply,transcript,st.owner)
        notifySavedReply(turn,pace,st.notifications)
        changed()
    }
    // Complete both live and restored replies in the reply transaction. Memory writes must
    // link their staged receipts first so observers of COMPLETED always see the final result.
    private fun finishDelivery(db: SQLiteDatabase, turn: ChatTurn, reply: ReceivedChatReply, memorySaved: Boolean) {
        OrderedChatReply.save(db, turn.id, reply.replyLayout)
        ContactSchedule.followup(db, turn, reply.followMinutes, AppServices.companionClock(), reply.companion.policyVersion)
        reply.absorbedBeforeIds.orEmpty().distinct().forEach{id->ChatToolJournal.clearBefore(db,turn.id,turn.attempt,id)}
        ChatToolJournal.settle(db, turn.id, turn.attempt, committed = true,
            recordSaved = reply.recordAccepted, memorySaved = memorySaved)
    }

    private class Settlement {
        var committed=false
        var recordAccepted=false
    }
    /** What one attempt shares with its cleanup; allocated up front so the cancellation path allocates nothing new. */
    private class AttemptState {
        val wait=ReplyWait()
        var delaySeconds=0
        var batchFirst:Long?=null
        var current:()->Boolean={true}
        var sourceValid:()->Boolean={false}
        var turn:ChatTurn?=null
        var boundRecordStamp:String?=null
        var owner:ChatRequestOwner.Attempt?=null
        var serviceFailure:ChatFailure?=null
        val epoch=AppMutationGate.dataEpoch()
        val delivery=ReplyDelivery()
        var inflightVisible=0
        var pendingAck:ReplyAcknowledgement?=null
        val validationFailed=CompletableDeferred<Unit>()
        var invalidated=false
        var partialReasoning=""
        var initialSpoken=""
        var displaySave:Job?=null
        var lastShownAt:Long?=null
        var sticker:StickerSnapshot?=null
        var notifications:ChatReplyNotifications.Paced?=null
        @Volatile var hopShown=false
        var replacedByInput=false
        var keepSpoken=false
        var locked=false
        // A staged write is only a success once this turn really commits it; the record also
        // needs its own acceptance to survive the post-control re-validation.
        val settled=Settlement()
        var shownEmitted=false
        // A summary saved mid-reply would void this reply's snapshot; while this flag is set the summary's save waits.
        var gated=false
    }
    /** One panel record per attempt: the turn ends once, so the log must not contradict itself. */
    private fun shownOnce(st:AttemptState,friendId:String,turnId:String,attempt:Int,outcome:String,extra:Map<String,Any?> = emptyMap()){
        if(st.shownEmitted)return
        st.shownEmitted=true
        val key="$turnId:$attempt"
        val preview=previews[friendId]?.takeIf{it.turnId==turnId&&it.attempt==attempt}?:shownSnapshots.remove(key)
        val base=mapOf<String,Any?>("character" to friendId,"turn" to turnId,"attempt" to attempt,"outcome" to outcome,
            "breaks" to preview?.thinkingBreaks?.map{mapOf("at" to it.at,"tool" to it.toolId)}.orEmpty())
        // "partial" means the generation was cut short, not that persistence refused the reply.
        val incomplete=outcome in setOf("failure","cancelled","error","storage")
        Diagnostics.event("chat.reasoning.shown",base+Diagnostics.reasoning(preview?.reasoning.orEmpty(),incomplete=incomplete)+extra)
    }
    private suspend fun runAttempt(friendId:String,retryId:String?,lease:ChatAttemptLease,roleLock:kotlinx.coroutines.sync.Mutex,st:AttemptState){
        roleLock.lock(lease);st.locked=true
        ReplyGate.enter(friendId);st.gated=true
        currentCoroutineContext().ensureActive()
        val current=st.turn?:run{notice("这一轮已有后续消息或正在处理，未重复发送。");return}
        val previousTools=ledger.activities(current.id)
        withContext(Dispatchers.Main.immediate){
            if(leases[friendId]===lease&&lease.isActive())previews=previews+(friendId to ChatReplyPreview(current.id,current.attempt,tools=previousTools,bubbles=st.delivery.bubbles,visible=st.delivery.visible))
        }
        val credentials=when(val outcome=auth(current.configId,st.boundRecordStamp)){
            is AuthOutcome.Ready->outcome.auth
            is AuthOutcome.Failed->{ledger.fail(current.id,current.attempt,outcome.failure);changed();return}
        }
        val researchBinding=ResearchRuntime.bindInline(vault,credentials.config,credentials.key,
            st.boundRecordStamp ?: AppMutationGate.read { vault.recordStamp(credentials.config.id) })
        // Snapshot once per attempt: every MemoryTools instance in this turn shares the same revoke epochs.
        val turnStartRecallEpoch=processing.recallRevokeEpoch()
        val turnStartWriteEpoch=processing.writeRevokeEpoch()
        val batchFirst=st.batchFirst ?: retryId?.let { store.preference(ReplyDelay.BATCH_PREFIX+it,"").toLongOrNull() } ?: current.userMessageId
        val imageRoute=ChatImageRoute(store,vault,client,current,credentials.config,st.epoch,batchFirst){lease.isActive()}
        fun modelSourceValid()=imageRoute.sourceCurrent()&&AppMutationGate.dataEpoch()==st.epoch&&vault.configVersion(credentials.config.id)==credentials.configVersion
        fun modelCurrent()=lease.isActive()&&modelSourceValid()
        st.sourceValid=::modelSourceValid
        st.current=::modelCurrent
        suspend fun resetPreview()=withContext(Dispatchers.Main.immediate){
            if(leases[friendId]===lease&&modelCurrent()){
                st.displaySave?.join()
                // Thinking is truncated by a tool call, never wiped: keep what she already thought
                // (and the receipts inserted into it) so the next round continues the same thought.
                val old=previews[friendId]?.takeIf{it.turnId==current.id&&it.attempt==current.attempt}
                st.delivery.nextResponse()
                st.hopShown=false
                st.inflightVisible=st.delivery.visible
                previews=previews+(friendId to ChatReplyPreview(current.id,current.attempt,tools=old?.tools.orEmpty(),reasoning=old?.reasoning.orEmpty(),thinkingBreaks=old?.thinkingBreaks.orEmpty(),bubbles=st.delivery.bubbles,visible=old?.visible?:0,lastShownAt=old?.lastShownAt))
            }
        }
        var tail=FollowupTail()
        var nextReasoningCheckpoint:Long?=null
        suspend fun receive(event:TextStreamEvent,decoder:ChatDisplayDecoder?=null,plainText:Boolean=false,offer:StickerCandidates?=null)=withContext(Dispatchers.Main.immediate){
            if(leases[friendId]!==lease||!modelCurrent())return@withContext
            val old=previews[friendId]?.takeIf{it.turnId==current.id&&it.attempt==current.attempt}?:return@withContext
            val next=when(event){
                is TextStreamEvent.Reasoning->old.copy(reasoning=old.reasoning+event.text,phase=ChatReplyPhase.THINKING)
                is TextStreamEvent.Content->{val part=if(plainText)event.text else tail.append(decoder?.append(event.text).orEmpty());if(part.isEmpty())old else old.copy(text=old.text+part,phase=ChatReplyPhase.REPLYING)}
            }
            st.delivery.update(StickerBracketFallback.streamingPrefix(next.text,offer))
            previews=previews+(friendId to next.copy(bubbles=st.delivery.bubbles,visible=old.visible))
            if(event is TextStreamEvent.Reasoning && event.text.isNotEmpty()){
                st.partialReasoning=next.reasoning
                val now=android.os.SystemClock.elapsedRealtime()
                val due=nextReasoningCheckpoint
                if(due==null || now>=due){
                    nextReasoningCheckpoint=now+1500
                    if(due!=null)ledger.checkpointReasoning(current,next.reasoning)
                }
            }
        }
        suspend fun showTool(item:ChatToolActivity){
            // Remember the thinking offset this receipt first appeared at. The stored reply keeps
            // the same accumulated thinking, so a reopened message can put the receipt back in place.
            val placed=withContext(Dispatchers.Main.immediate){
                if(leases[friendId]!==lease||!modelCurrent())item else{
                    val old=previews[friendId]?.takeIf{it.turnId==current.id&&it.attempt==current.attempt}
                    val at=old?.thinkingBreaks?.firstOrNull{it.toolId==item.id}?.at
                        ?:old?.tools?.firstOrNull{it.id==item.id}?.reasoningAt
                        ?:old?.reasoning?.length?:0
                    item.copy(reasoningAt=at,reasoningKnown=true)
                }
            }
            if(!ledger.recordActivity(current.id,current.attempt,placed))return
            withContext(Dispatchers.Main.immediate){
                if(leases[friendId]===lease&&modelCurrent()){
                    val old=previews[friendId]?:ChatReplyPreview(current.id,current.attempt)
                    val items=old.tools.toMutableList();val index=items.indexOfFirst{it.id==placed.id}
                    val inserted=index<0
                    if(inserted)items+=placed else items[index]=placed
                    // The receipt is cut into the thinking stream at the point the tool was called;
                    // later reasoning keeps appending after it.
                    val breaks=if(inserted)old.thinkingBreaks+ChatThinkingBreak(placed.reasoningAt,placed.id)else old.thinkingBreaks
                    previews=previews+(friendId to old.copy(text="",tools=items,thinkingBreaks=breaks,phase=ChatReplyPhase.REQUESTING))
                }
            }
            changed()
        }
        val originalInput=ledger.context(current.id).input
        val queryCache=QueryEmbeddingCache()
        val memoryScores=vectors.scores(friendId,originalInput,queryCache)
        val initialRules=processing.memoryRules().first
        val stateBudget=((credentials.config.contextTokens-credentials.config.outputTokens)*(if(initialRules.adaptiveContext)0.35 else 1.0)).toInt().coerceAtLeast(0)
        val historyCache=RoleReplayCache()
        var companionState=companion.snapshot(friendId,originalInput,tokenBudget=stateBudget,cache=historyCache)
        val profile=companionState.roleProfile
        val profileStamp=RoleConsistency.appraisalStamp(profile)
        suspend fun replySnapshot(budget:Int=stateBudget)=companion.snapshot(friendId,originalInput,tokenBudget=budget,cache=historyCache).also{
            if(it.roleProfile!=profile)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
        }
        val cached=companion.cached(current)
        var executedControl=cached?.takeIf{it.controlChecked&&it.control!="none"}
        var interpretation=cached?.takeUnless{it.interpretationUnknown||it.controlChecked}?:ExperienceProposal(interpretationUnknown=true)
        val source=companion.sourceFor(current)
        var roleState=companion.roleContext(friendId,source,historyCache,learningOnly=true)
        val reusable=interpretation.understanding?.takeIf{flow->interpretation.appraisalProfileStamp==profileStamp&&roleState.entries.any{it.source==source&&it.flow==flow}}
        val needsPlan=interpretation.control=="none"&&!interpretation.controlChecked&&reusable==null
        if(needsPlan)interpretation=interpretation.copy(understanding=null)
        val planner=RolePlanner(imageRoute)
        val appraisalTime=AppServices.companionClock()
        val contactZone=java.time.ZoneId.systemDefault()
        if(executedControl==null&&!interpretation.interpretationUnknown&&!companion.accept(current,interpretation,companionState,::modelCurrent)){ledger.fail(current.id,current.attempt,ChatFailure.SOURCE_CHANGED);changed();return}
        companionState=replySnapshot()
        settled()
        processing.maintainCore(friendId)
        var context=ledger.context(current.id);var prompts=RolePromptStore.decode(context.rawPrompts)
        var rules=processing.memoryRules().first
        var refs=processing.references(friendId,context.input,current.userMessageId,memoryScores)
        companionState=replySnapshot()
        val interpretationRefs=interpretation.understanding?.let{flow->listOf(PromptReference("本轮角色选择",buildString{
                flow.appraisal?.let{append("当时的理解：${it.meaning}；")}
                flow.judgment?.let{append("你的判断：${it.position}（${when(it.kind){"evidence_based"->"有依据";"inference"->"仍是推测";else->"还不确定"}}）；")}
                if(flow.feelings.isNotEmpty())append("你当时的感受：${flow.feelings.joinToString{ExperiencePresentation.emotion(it.kind)+"，因为"+it.reason}}；")
                flow.goal?.let{append("你想做的是：${it.description}；")}
                flow.selectedChoice()?.let{append("选择这样回应，是因为${it.reason}。\n")}
                append("按已选回应自然表达，忠于原话及仍有效的依据，不扩大工具权限。\n${ExperiencePresentation.REFS}\n这次理解：${ExperiencePresentation.reference(source)}")
                flow.selectedChoice()?.let{append("；回应方式 ${it.action}")}
            },true))}.orEmpty()
        fun controlReferences()=listOfNotNull(ControlPresentation.reference(executedControl))+(if(executedControl==null)interpretationRefs else emptyList())
        fun references():List<PromptReference>{
            // The template tone is a proactive style; a reply must not be steered by it.
            val replyRefs=CompanionPrompt.replyReferences(companionState.references)
            val companionRefs=if(needsPlan)replyRefs.filter{it.mandatory}else if(rules.adaptiveContext)replyRefs
                else listOf(PromptReference("可撤回的经历与状态",companionState.replyPrompt.ifBlank{companionState.prompt},true,remembers=companionState.hasExperiences))
            val continuation=if(st.initialSpoken.isBlank())emptyList()else listOf(PromptReference("已经说过的话",
                if(CompanionRepository.aiAllowed(store.readableDatabase,friendId,current.userMessageId))"下面是你已经发出的原话。接着说，不要从头重复，也不要再发一遍：\n${st.initialSpoken}"else "前面已经发出过回复，相关内容已停止使用。只接着确认结果，不重复先前内容。",true))
            val values=refs.valid+companionRefs+continuation+controlReferences()
            val used=interpretation.understanding?.dependencies.orEmpty().map{it.source}.filter{it.turnId!=current.userMessageId}.toSet()
            // Evidence selected during appraisal must remain available to the reply, even after summarizing.
            return if(rules.adaptiveContext)values.map{if(it.sources.any{r->r in used})it.copy(mandatory=true)else it}else values
        }
        val contactScheduling=companionState.policy=="enabled"
        val voiceAccount=BreezeVoiceAccount(store.applicationContext)
        // A retry continues the same assistant message. A sticker already displayed
        // belongs to that prefix and occupies this message's single attachment slot.
        val priorSticker = current.assistantMessageId?.let { store.message(it) }
            ?.takeIf { !it.deleted && it.sticker != null }?.stickerPosition
        val stickerOffer=if (priorSticker == null) withContext(Dispatchers.IO){StickerCandidates.load(store)} else null
        fun toolRunner()=MemoryTools(processing,current,context.input,refs,researchTargets={ResearchRuntime.targets(store)},research={ query,target,plan -> ResearchRuntime.inline(store,vault,current,context.input,query,target,plan,researchBinding){modelCurrent() && lease.isActive()} },memoryVectors=vectors,queryCache=queryCache,relationEnabled=needsPlan,contactChanged={settled()},contactTime=appraisalTime,contactZone=contactZone,contactScheduling=contactScheduling,contactPolicyVersion=companionState.policyVersion,stickerOffer=stickerOffer,voiceEligibility={voiceAccount.eligibility(friendId)},startRecallRevokeEpoch=turnStartRecallEpoch,startWriteRevokeEpoch=turnStartWriteEpoch,voiceDirector={voiceAccount.voiceDirector(friendId)},hopShown={
            withContext(Dispatchers.Main.immediate){
                val confirmed=st.hopShown||st.delivery.responseShown>0||(st.delivery.orderedParts==null&&st.inflightVisible>st.delivery.visible)
                if(confirmed){
                    ChatReplyTestProbe.onHopShown?.invoke(true)
                    true
                }else{
                    // Atomically withdraw the never-confirmed preview before Step 1 can start, so a late
                    // acknowledge cannot promote the abandoned draft into the permanent spoken prefix.
                    st.delivery.nextResponse()
                    st.hopShown=false
                    st.inflightVisible=st.delivery.visible
                    if(leases[friendId]===lease){
                        previews[friendId]?.takeIf{it.turnId==current.id&&it.attempt==current.attempt}?.let{preview->
                            previews=previews+(friendId to preview.copy(text="",bubbles=st.delivery.bubbles,visible=st.delivery.visible))
                        }
                    }
                    ChatReplyTestProbe.onHopShownMiss?.invoke()
                    ChatReplyTestProbe.onHopShown?.invoke(false)
                    false
                }
            }
        }){modelCurrent()&&companion.chatCurrent(store.readableDatabase,companionState)&&processing.referenceCurrent(friendId,refs.stamp)}
        val accountRecord=false // Mood/relationship review waits for the configured batch, never the reply.
        fun toolReserve()=toolRunner().reservedTokens()
        fun jointReserve(recentSize:Int=context.recent.size)=if(needsPlan)planner.replyFixedTokens(interpretation,roleState,appraisalTime,rules.proactiveRecall,accountRecord,context.persona)+(recentSize+6)*8 else 0
        val followEnabled=contactScheduling && processing.read{ContactSchedule.setting(it,ContactSchedule.FOLLOW,1)!=0}
        fun withFollowGuide(request:TextChatRequest)=CompanionPrompt.withFollowGuide(request,followEnabled)
        suspend fun build():PromptBuild {
            if(CompanionPrompt.profile(context.friend,prompts,context.persona)!=profile)throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
            suspend fun attempt(recent:List<Message>):PromptBuild {
                val base=CompanionPrompt.build(context.friend,prompts,recent,context.input,references(),refs.pending,capacity=credentials.config.contextTokens,outputLimit=credentials.config.outputTokens,recentLimit=rules.recentRounds,relatedLimit=rules.relatedCount,persona=context.persona,openingEligible=context.openingEligible,inputImage=context.image,inputSticker=context.sticker,quote=context.quote,recentQuotes=context.recentQuotes,currentMessageId=current.userMessageId,adaptive=rules.adaptiveContext,toolReserve=jointReserve(recent.size)+if(rules.adaptiveContext)toolReserve()else 0,recentVoiceNotes=context.recentVoiceNotes,orphanAssistantIds=context.orphanAssistantIds)
                val prepared=if(needsPlan&&base is PromptBuild.Ready)planner.prepareReply(base,credentials.config,originalInput,interpretation,roleState,appraisalTime,rules.proactiveRecall,emptyMap(),toolReserve(),accountRecord,context.persona,rules.adaptiveContext)else base
                if(prepared is PromptBuild.Ready&&toolRunner().initialCapacityFailure(credentials.config,withFollowGuide(prepared.request))!=null){
                    return PromptBuild.Blocked(if(prepared.summaryCanShrink)ChatFailure.CONTEXT_NEEDS_MEMORY else ChatFailure.CONTEXT_CAPACITY)
                }
                return prepared
            }
            var activeRecent=context.recent
            var prepared=attempt(activeRecent)
            while(prepared is PromptBuild.Blocked&&prepared.reason==ChatFailure.CONTEXT_CAPACITY){
                val firstUserIdx=activeRecent.indexOfFirst{it.mine&&(it.text.isNotBlank()||it.image!=null||it.sticker!=null)}
                val orphanIndex=activeRecent.withIndex().firstOrNull{(index,m)->
                    !m.mine&&(m.text.isNotBlank()||m.image!=null||m.sticker!=null)&&(m.id in context.orphanAssistantIds||firstUserIdx<0||index<firstUserIdx)
                }?.index?:break
                activeRecent=activeRecent.toMutableList().also{it.removeAt(orphanIndex)}
                prepared=attempt(activeRecent)
            }
            if(prepared !is PromptBuild.Ready)return prepared
            val candidates=InnerEvents.chatReferences(companion.innerWorld(friendId,InnerPurpose.CHAT),originalInput,appraisalTime)
            val checker=toolRunner()
            val (ready,used)=CompanionPrompt.withInnerReferences(prepared,candidates){request->
                checker.initialCapacityFailure(credentials.config,withFollowGuide(request))==null
            }
            companionState=companionState.copy(innerVersions=used)
            if(rules.adaptiveContext)processing.recordReferences(friendId,current.userMessageId,ready.selectedReferences.mapNotNull{it.memoryId.ifBlank{null}}.filter{it in refs.freshMemoryIds})
            return ready
        }
        suspend fun fitExperiences(){
            if(needsPlan)return
            if(rules.adaptiveContext){companionState=replySnapshot();return}
            val base=CompanionPrompt.build(context.friend,prompts,context.recent,context.input,refs.valid+controlReferences(),refs.pending,capacity=credentials.config.contextTokens,outputLimit=credentials.config.outputTokens,recentLimit=rules.recentRounds,relatedLimit=rules.relatedCount,persona=context.persona,openingEligible=context.openingEligible,inputImage=context.image,inputSticker=context.sticker,quote=context.quote,recentQuotes=context.recentQuotes,currentMessageId=current.userMessageId,recentVoiceNotes=context.recentVoiceNotes,orphanAssistantIds=context.orphanAssistantIds)
            val empty=replySnapshot(0)
            val available=if(base is PromptBuild.Ready)stateBudget-base.request.messages.sumOf{ConservativeTokens.tokens(it.content)+8}-ConservativeTokens.tokens(empty.prompt)-8 else 0
            companionState=replySnapshot(available.coerceAtLeast(0))
        }
        fitExperiences()
        var built=build()
        Diagnostics.event("prompt.assembled",mapOf("character" to friendId,"turn" to current.id,"recent_rounds" to context.recent.size,"reference_count" to refs.valid.size,"pending_count" to refs.pending.size,"result" to built.javaClass.simpleName))
        val fixedOnly=CompanionPrompt.build(context.friend,prompts,emptyList(),context.input,refs.valid.filter{it.mandatory},capacity=credentials.config.contextTokens,outputLimit=credentials.config.outputTokens,persona=context.persona,openingEligible=context.openingEligible,inputImage=context.image,inputSticker=context.sticker,quote=context.quote,recentQuotes=context.recentQuotes,currentMessageId=current.userMessageId)
        if(fixedOnly is PromptBuild.Blocked&&processing.coreBudget(friendId).overGoal){ledger.fail(current.id,current.attempt,ChatFailure.CORE_CAPACITY);changed();return}
        // 本次等待共享一个 300 秒单调截止，避免等后台与再总结两层各等 300 秒叠成 600 秒。
        val waitDeadlineNs=System.nanoTime()+300_000L*1_000_000L
        while(built.waitsForSummary()&&context.recent.isNotEmpty()){
            val fixed=CompanionPrompt.build(context.friend,prompts,emptyList(),context.input,references().filter{it.mandatory},capacity=credentials.config.contextTokens,outputLimit=credentials.config.outputTokens,persona=context.persona,openingEligible=context.openingEligible,inputImage=context.image,inputSticker=context.sticker,quote=context.quote,recentQuotes=context.recentQuotes,currentMessageId=current.userMessageId)
            val available=AdaptiveContext.inputLimit(credentials.config.contextTokens,credentials.config.outputTokens,toolReserve()+jointReserve())-((fixed as? PromptBuild.Ready)?.estimatedInputTokens?:credentials.config.contextTokens)
            // This turn itself waits for the summary here, so it must not hold the summary's save back.
            ReplyGate.leave(friendId);st.gated=false
            suspend fun refresh(){
                context=ledger.context(current.id);prompts=RolePromptStore.decode(context.rawPrompts);rules=processing.memoryRules().first
                refs=processing.references(friendId,context.input,current.userMessageId,memoryScores);roleState=companion.roleContext(friendId,source,historyCache,learningOnly=true);fitExperiences();built=build()
            }
            // 与后台总结共享同一个 300 秒单调截止：等锁、重算、再总结都在同一预算内，超时直接按 SUMMARY_TIMEOUT 失败。
            val waitRemainingMs=((waitDeadlineNs-System.nanoTime())/1_000_000L).coerceAtLeast(0L)
            if(waitRemainingMs<=0L){ledger.fail(current.id,current.attempt,ChatFailure.MEMORY_FAILED);changed();return}
            val waitedBackground=friendId in store.memorySummary.roles.value
            if(waitedBackground){
                val idle=withTimeoutOrNull(waitRemainingMs){store.memorySummary.roles.first{friendId !in it};true}
                if(idle!=true){ledger.fail(current.id,current.attempt,ChatFailure.MEMORY_FAILED);changed();return}
            }
            refresh()
            if(waitedBackground&&!built.waitsForSummary()){
                ReplyGate.enter(friendId);st.gated=true
                continue
            }
            val beforeEnsure=context.recent.map{it.id}
            val ensureRemainingMs=((waitDeadlineNs-System.nanoTime())/1_000_000L).coerceAtLeast(0L)
            if(ensureRemainingMs<=0L){ledger.fail(current.id,current.attempt,ChatFailure.MEMORY_FAILED);changed();return}
            val run=awaitMemoryCapacity(friendId,store.memorySummary,timeoutMillis=ensureRemainingMs){
                withTimeoutOrNull(ensureRemainingMs){memory.ensureRoom(friendId,context.input,forceOne=rules.adaptiveContext,manualRetry=retryId!=null,historyBudget=if(rules.adaptiveContext)available else null)}?:ProcessingRun(false,"SUMMARY_TIMEOUT")
            }
            if(!run.success){ledger.fail(current.id,current.attempt,memoryFailureFor(run.code));changed();return}
            ReplyGate.enter(friendId);st.gated=true
            refresh()
            if(context.recent.map{it.id}==beforeEnsure){ledger.fail(current.id,current.attempt,ChatFailure.MEMORY_CAPACITY);changed();return}
        }
        (built as? PromptBuild.Blocked)?.let{ledger.fail(current.id,current.attempt,it.reason);changed();return}
        var tools=toolRunner()
        var followMinutes=0
        val result=run {
            // Plain reply branch: the preview and the stored body go through the same decoder,
            // so an old JSON envelope can never be shown as its reply and saved as the whole shell.
            var decoder=ChatDisplayDecoder()
            val raw=withContext(Dispatchers.IO){tools.run(credentials.config,credentials.key,(built as PromptBuild.Ready).request.let{req->withFollowGuide(req).copy(conversationId=ProviderRequestMetadata.conversation(friendId))},imageRoute,
                onResponseStart={tail=FollowupTail();decoder=ChatDisplayDecoder();resetPreview()},onEvent=if(credentials.config.streamReplies) { event -> receive(event,decoder,offer=stickerOffer) } else null,onToolActivity={showTool(it)})}
            if(raw is TextChatResult.Success){
                val ordered=tools.orderedReply
                val (text,minutes)=if(ordered!=null && tools.selectedSticker==null) raw.text to null
                    else FollowupTail.read(ChatDisplayDecoder().append(raw.text))
                if(followEnabled)followMinutes=ordered?.followMinutes ?: minutes ?: 0
                // 查完资料后角色自己就要开口：没有可以显示的字仍然是空回复。
                if(tools.selectedSticker==null && (text.isBlank()||text.length>16000))
                    TextChatResult.Failure(ChatFailure.REPLY_TEXT_INVALID)
                else raw.copy(text=text)
            }else raw
        }
        interpretation=executedControl?:interpretation
        currentCoroutineContext().ensureActive()
        modelStatus.recordCall(credentials.config.id,"聊天",result is TextChatResult.Success,(result as? TextChatResult.Failure)?.reason?.display.orEmpty())
        when(result){
            is TextChatResult.Success->{
                var selectedSticker=tools.selectedSticker
                var ordered=tools.orderedReply?.parts
                var fromFallback=false
                var fallbackStripped=0
                var sameResponseSpoken=emptyList<String>()
                if(selectedSticker!=null){
                    val (cleanedSpoken,strippedSpoken)=StickerBracketFallback.stripBubbles(result.text,stickerOffer)
                    sameResponseSpoken=cleanedSpoken
                    var strippedOrdered=0
                    if(ordered!=null){
                        val (cleanedOrdered,count)=StickerBracketFallback.stripOrdered(ordered,stickerOffer)
                        ordered=cleanedOrdered
                        strippedOrdered=count
                    }
                    val stripped=strippedSpoken+strippedOrdered
                    if(stripped>0)Diagnostics.event("sticker.bracket_fallback",mapOf("character" to friendId,"turn" to current.id,"attempt" to current.attempt,"mode" to "strip_extra","stripped" to stripped))
                }else if(ordered==null && tools.stickerFallbackAllowed && stickerOffer!=null){
                    val fallback=StickerBracketFallback.parse(result.text,stickerOffer)
                    val resolved=fallback?.let{withContext(Dispatchers.IO){Stickers.resolve(store,current,it.entry)}}
                    if(fallback!=null && resolved!=null){
                        selectedSticker=resolved
                        ordered=fallback.parts
                        fromFallback=true
                        fallbackStripped=fallback.strippedExtras
                    }
                }
                val absorbedBeforeIds=mutableListOf<String>()
                fun absorbBefore(id:String){if(id.isNotBlank()&&id !in absorbedBeforeIds)absorbedBeforeIds.add(id)}
                val lead=tools.writeLead
                if(lead!=null&&lead.text.isNotBlank()){
                    val orderedNow=ordered
                    if(selectedSticker!=null&&orderedNow!=null&&orderedNow.count{it.sticker}==1&&orderedNow.none{!it.sticker}){
                        ordered=ChatBubbleSegments.split(lead.text).map{ReplyPart(it,false)}+orderedNow
                        absorbBefore(lead.activityId)
                    }else if(orderedNow==null||orderedNow.any{!it.sticker}){
                        // Step 1's own reply body replaces the never-shown silent-write draft, even when it rewrites the draft.
                        absorbBefore(lead.activityId)
                    }
                }
                var fallbackDropped=false
                val parts=withContext(Dispatchers.Main.immediate){
                    currentCoroutineContext().ensureActive()
                    st.displaySave?.join()
                    val planned=ordered
                    if(planned==null){
                        st.delivery.update(result.text,final=true)
                        null
                    } else {
                        val final=st.delivery.finishOrdered(planned,sameResponseSpoken,fromSameResponse=fromFallback)
                        if(final==null && fromFallback){
                            fallbackDropped=true
                            selectedSticker=null
                            absorbedBeforeIds.clear()
                            if(lead!=null&&lead.text.isNotBlank()&&result.text.isNotBlank())absorbBefore(lead.activityId)
                            st.delivery.update(result.text,final=true)
                            null
                        }else {
                            val accepted=final?:throw CompanionModelFailure(ChatFailure.REPLY_TEXT_INVALID)
                            if(selectedSticker!=null)previews[friendId]?.let { preview ->
                                // Stop pacing the old draft while the ordered reply is being saved.
                                val visible=st.delivery.visible
                                previews=previews+(friendId to preview.copy(text="",bubbles=st.delivery.bubbles.take(visible),visible=visible))
                            }
                            accepted
                        }
                    }.also{st.inflightVisible=st.delivery.visible}
                }
                if(fallbackDropped){
                    withContext(Dispatchers.IO){store.writableDatabase.delete("preferences","key=?",arrayOf(Stickers.pinKey(current)))}
                }else if(fromFallback){
                    Diagnostics.event("sticker.bracket_fallback",mapOf("character" to friendId,"turn" to current.id,"attempt" to current.attempt,"mode" to "convert","stripped" to fallbackStripped))
                }
                if(!fallbackDropped){
                    val finalTextBubbles=parts?.filterNot{it.sticker}?.flatMap{ChatBubbleSegments.split(it.text)} ?: st.delivery.bubbles
                    sameHopAbsorbId(tools.sameHopLead,finalTextBubbles)?.let(::absorbBefore)
                }
                st.sticker=selectedSticker
                val pace=displayReplies && credentials.config.streamReplies && (parts==null || (st.sticker!=null && parts.none { it.voice }))
                val savedParts = if (priorSticker == null) parts else {
                    val continued = parts ?: st.delivery.bubbles.map { ReplyPart(it, false) }
                    continued.toMutableList().apply {
                        add(priorSticker.coerceIn(0, size), ReplyPart("", false, sticker = true))
                    }
                }
                val voiceParts=savedParts.orEmpty().filter{it.voice}
                val receipt=ReceivedChatReply(st.delivery.bubbles,result.displayReasoning,context.legacyStamp,refs.stamp,
                    stableDigest(credentials.config.toString()),companionState.copy(prompt="",overview="",learning=emptyList(),references=emptyList(),roleProfile="",replyPrompt="",proactivePrompt=""),
                    imageRoute.receivedEffects(),tools.receivedEffects(),st.settled.recordAccepted,savedParts?.let(OrderedChatReply::encode),tools.spokenReply?.target,selectedSticker,followMinutes,
                    research=tools.researchJournal.snapshot(current.attempt),
                    voiceTones=voiceParts.map{it.voiceTone},voiceGuidances=voiceParts.map{it.voiceGuidance},
                    absorbedBeforeIds=absorbedBeforeIds.takeIf{it.isNotEmpty()},
                    recoveredWrites=tools.recoveredWrites().takeIf{it.isNotEmpty()})
                if(!ledger.saveReceived(current,receipt,lease){modelCurrent()&&companion.chatCurrent(store.readableDatabase,companionState)&&processing.referenceCurrent(friendId,refs.stamp)})
                    throw CompanionModelFailure(ChatFailure.SOURCE_CHANGED)
                val pendingVoice=receipt.voiceTarget!=null&&parts?.any{it.voice}==true
                if(!pace&&!pendingVoice)ChatRequestOwner.release(st.owner)
                currentCoroutineContext().ensureActive()
                fun receivedSourceValid():Boolean=
                    imageRoute.receivedModelSourceCurrent()&&AppMutationGate.dataEpoch()==st.epoch&&
                        vault.configVersion(credentials.config.id)==credentials.configVersion&&
                        ledger.hasReceived(current.id,current.attempt)&&imageRoute.validReceived(store.readableDatabase,receipt.images)&&
                        companion.chatCurrent(store.readableDatabase,companionState)&&processing.referenceCurrent(friendId,refs.stamp)
                fun receivedCurrent():Boolean{
                    ChatPlaybackProbe.onCheck?.invoke(Thread.currentThread())
                    return lease.isActive()&&receivedSourceValid()
                }
                st.sourceValid=::receivedSourceValid
                st.current=::receivedCurrent
                withContext(Dispatchers.Main.immediate){
                    if(!displayReplies && parts==null)st.delivery.acknowledge(st.delivery.bubbles.size)
                    if(pace){val previewHit=previews[friendId]?.takeIf{it.turnId==current.id&&it.attempt==current.attempt}
                        previewHit?.let{hit->
                        val absorbed=absorbedBeforeIds.toSet()
                        val maskedTools=hit.tools.map{activity->
                            if(activity.attempt==current.attempt&&activity.id in absorbed&&activity.before.isNotEmpty())activity.copy(before="") else activity
                        }
                        previews=previews+(friendId to hit.copy(text=result.text,phase=ChatReplyPhase.REPLYING,tools=maskedTools,bubbles=st.delivery.pacingSegments,
                            visible=st.delivery.visible,lastShownAt=st.lastShownAt,sticker=st.sticker,
                            stickerIndex=parts?.indexOfFirst{it.sticker} ?: -1))
                    }}
                }

                val transcript=finalTranscript(current,st,pace,::receivedCurrent){ReferenceStamp.until(refs.stamp)}
                val saved=ledger.finishWithMemory(current.id,current.attempt,transcript,lease,context.legacyStamp,{db->
                    imageRoute.commit(db)
                    val memorySaved=tools.commit(db,receipt.memory,receipt.recoveredWrites.orEmpty())
                    companion.finishReply(db,current,companionState)
                    finishDelivery(db, current, receipt, memorySaved)
                },displayReasoning=result.displayReasoning,sticker=receipt.sticker,layout=receipt.replyLayout){
                    receivedCurrent()&&companion.chatCurrent(store.readableDatabase,companionState)&&processing.referenceCurrent(friendId,refs.stamp)
                }
                if(!saved)ledger.fail(current.id,current.attempt,ChatFailure.SOURCE_CHANGED,partialReasoning=st.partialReasoning)
                else {
                    st.settled.committed=true
                    if(absorbedBeforeIds.isNotEmpty())withContext(Dispatchers.Main.immediate){
                        val absorbed=absorbedBeforeIds.toSet()
                        previews[friendId]?.takeIf{it.turnId==current.id&&it.attempt==current.attempt}?.let{preview->
                            previews=previews+(friendId to preview.copy(tools=preview.tools.map{
                                if(it.attempt==current.attempt&&it.id in absorbed)it.copy(before="") else it
                            }))
                        }
                    }
                    submitVoiceParts(current,receipt,transcript,st.owner)
                    notifySavedReply(current,pace,st.notifications)
                    memory.afterChat(friendId)
                    settled()
                }
                // The panel and the stored answer can differ (thinking continues across tool rounds):
                // keep both, labelled, so a reply can be traced either way. One record per attempt.
                shownOnce(st,friendId,current.id,current.attempt,if(saved)"success" else "conflict",
                    mapOf("final_reasoning_chars" to result.displayReasoning.length)+
                        Diagnostics.reasoning(result.displayReasoning).mapKeys{"final_"+it.key})
                Diagnostics.event("chat.result",mapOf("character" to friendId,"turn" to current.id,"attempt" to current.attempt,"saved" to saved,"reply_chars" to (if(selectedSticker!=null)transcript else result.text).length))
            }
            is TextChatResult.Failure->{
                // A failed turn still showed whatever had streamed in before the failure.
                shownOnce(st,friendId,current.id,current.attempt,"failure",mapOf("failure" to result.reason.name))
                val meta=(result.meta?:ChatFailureMeta()).let{m->
                    if(m.modelConfigId.isBlank()) m.copy(
                        route=m.route.ifBlank{"chat"},
                        modelConfigId=credentials.config.id,
                        modelId=Diagnostics.redact(credentials.config.modelId,listOf(credentials.key)),
                        outputTokens=m.outputTokens?:credentials.config.outputTokens,
                        streamReplies=m.streamReplies?:credentials.config.streamReplies,
                    ) else m.copy(route=m.route.ifBlank{"chat"})
                }
                ledger.fail(current.id,current.attempt,result.reason,result.detail,meta,st.partialReasoning)
            }
        }
        changed()
    }
}
