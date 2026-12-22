package app.lianxu.independent

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A wake-up only; unfinished work is in the database, not in the chat coroutine. */
internal object ReplyAccountingScheduler {
    private val scheduling=Mutex()
    suspend fun enqueue(store:Store,role:String){
        if(store.databaseName!=AppServices.databaseName)return
        scheduling.withLock {
            val repo=ProcessingRepository(store)
            val state=repo.tx{db->
                val rules=repo.memoryRules(db).first
                ReplyAccountingQueue.activity(db,role,rules.reviewIdleMinutes,AppServices.companionClock(),settle=true).state
            }
            val delay=when(state){
                ReplyAccountingQueue.Idle.Ready->0L
                is ReplyAccountingQueue.Idle.Waiting->state.remainingMs
                else->null
            }
            val work=WorkManager.getInstance(store.applicationContext)
            val timer="lianxu_review_timer:$role"
            if(delay==null){work.cancelUniqueWork(timer).await();return@withLock}
            // The replaceable timer never owns an in-flight review.
            val request=OneTimeWorkRequestBuilder<ReviewWakeWorker>().setInitialDelay(delay,TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf("role" to role)).build()
            work.enqueueUniqueWork(timer,ExistingWorkPolicy.REPLACE,request).await()
        }
    }
    suspend fun recover(store:Store){
        if(store.databaseName!=AppServices.databaseName)return
        ProcessingRepository(store).read{ReplyAccountingQueue.roles(it)}.forEach{enqueue(store,it)}
    }
}

class ReviewWakeWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result {
        val role=inputData.getString("role")?:return Result.failure()
        val request=OneTimeWorkRequestBuilder<ReplyAccountingWorker>().setInputData(workDataOf("role" to role))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).addTag("lianxu_reply_accounting:$role").build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork("lianxu_reply_accounting:$role",ExistingWorkPolicy.APPEND_OR_REPLACE,request).await()
        return Result.success()
    }
}

class ReplyAccountingWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result {
        val store=Store(applicationContext,AppServices.databaseName)
        try{
            ChatLedger(store).recoverInterrupted()
            val role=inputData.getString("role")?:return Result.failure()
            val vault = ModelVault(applicationContext, AppServices.vaultNamespace, store)
            HostModelSync.refresh(store, vault)
            val processor=ReplyAccounting(store,ModelAccess(vault),LoggedTextChatClient(AppServices.createTextClient()))
            val complete=processor.drainIdle(role)
            if(complete)CompanionScheduler.enqueue(applicationContext,CompanionRepository(store,AppServices.companionClock))
            // One delayed retry per wake-up. Persistent failure stays queued for next chat/reopen.
            return if(!complete&&runAttemptCount<1)Result.retry()else Result.success()
        }finally{store.close()}
    }
}

internal class ReplyAccounting(private val store:Store,private val access:ModelAccess,private val client:TextChatClient,private val replyWaitMillis:Long=120_000){
    private val repo=ProcessingRepository(store)
    private val companion=CompanionRepository(store,AppServices.companionClock)
    data class Status(val pendingRounds:Int,val lastReviewedAt:Long?,val idleMinutes:Int,val shortFragmentWaiting:Boolean,val effectiveModelLabel:String)
    suspend fun status(role:String,now:Long=AppServices.companionClock()):Status{
        val label=access.effectiveReviewTarget()
        return repo.read{db->
            val rules=repo.memoryRules(db).first
            val activity=ReplyAccountingQueue.activity(db,role,rules.reviewIdleMinutes,now)
            Status(activity.pendingRounds,ReplyAccountingQueue.lastReviewedAt(db,role),rules.reviewIdleMinutes,
                (activity.state as? ReplyAccountingQueue.Idle.Waiting)?.shortFragment==true,label)
        }
    }

    suspend fun reviewNow(role:String)=drain(role,true)
    suspend fun drainIdle(role:String)=drain(role,false)
    private suspend fun drain(role:String,manual:Boolean):Boolean {
        var first=true
        var replan=false
        val ok=AccountingDrain.run(role,next={
            val batch=repo.tx{db->
                if(manual){
                    if(first)ReplyAccountingQueue.claimManual(db,role) else ReplyAccountingQueue.batch(db,role)
                }else{
                    val rules=repo.memoryRules(db).first
                    val claim=ReplyAccountingQueue.claimIdle(db,role,rules.reviewIdleMinutes,AppServices.companionClock())
                    replan=claim.state is ReplyAccountingQueue.Idle.Waiting
                    claim.batch
                }
            }
            first=false
            batch?.id
        },record={id->try{record(role,id)}catch(e:CancellationException){throw e}catch(e:Exception){Diagnostics.failure("reply.accounting.failed",e,mapOf("batch" to id));false}})
        if(replan)ReplyAccountingScheduler.enqueue(store,role)
        return ok
    }

    /** The model call runs alongside her reply; only the final review commit waits for an active reply to land.
     *  Gate timeout never force-writes: it bails out as not-saved and keeps the queue for next time. */
    private suspend fun saveAfterReply(role:String,batchId:String,save:suspend()->Boolean):Boolean {
        var timedOut=false
        return ReplyGate.save(role,replyWaitMillis,{busy,to->
            timedOut=to
            if(busy)Diagnostics.event("reply.accounting.waited_for_reply",mapOf("character" to role,"batch" to batchId,"timed_out" to to))
        }){
            if(timedOut){
                Diagnostics.event("reply.accounting.save_skipped_after_timeout",mapOf("character" to role,"batch" to batchId))
                false
            }else save()
        }
    }

    private suspend fun record(role:String,id:String):Boolean {
        val epoch=AppMutationGate.epoch()
        val (batch,items)=repo.read{db->val batch=ReplyAccountingQueue.batch(db,role)?:return@read null
            if(batch.id!=id)return@read null
            batch to ReplyAccountingQueue.frozen(db,role,batch)
        }?:return true
        val valid=repo.read{db->items.filter{ReplyAccountingQueue.valid(db,it)}}
        val snapshot=companion.reviewSnapshot(role)
        val job=currentCoroutineContext().job
        fun unchanged()=job.isActive&&epoch==AppMutationGate.epoch()&&companion.accountingCurrent(store.readableDatabase,snapshot)&&valid.all{ReplyAccountingQueue.valid(store.readableDatabase,it)}
        if(valid.isEmpty())return saveAfterReply(role,batch.id){companion.finishReviewBatch(batch,items,emptyMap(),snapshot,AppServices.companionClock(),active=::unchanged)}
        val credential=access.reviewCredential()?:return false
        fun active()=unchanged()&&access.reviewCurrent(credential.stamp)
        val first=valid.first().source
        val now=AppServices.companionClock()
        val (targets,learning)=repo.read{db->InnerEvents.view(db,role,InnerPurpose.NOW,now).thoughts to
            companion.roleContext(db,role,first,innerReview=true).beforeCurrent().learning}
        val result=try{ReviewBatchModel.run(client,credential.config,credential.key,batch,valid,targets,learning,snapshot.roleProfile,now,::active)}
        catch(e:CompanionModelFailure){
            if(e.failure==ChatFailure.CONTEXT_CAPACITY){
                val split=valid.size>1&&repo.tx{db->active()&&ReplyAccountingQueue.splitForCapacity(db,role,batch)}
                Diagnostics.event("reply.accounting.capacity",mapOf("items" to valid.size,"action" to if(split)"split"else"blocked_single_or_changed"))
                if(split)return true // Reclaim the smaller frozen prefix; no record was committed yet.
            }
            throw e
        }
        val saved=saveAfterReply(role,batch.id){companion.finishReviewBatch(batch,items,result.records,snapshot,now,result.events,::active)}
        if(saved)CompanionRuntime.changed()
        return saved
    }
}
