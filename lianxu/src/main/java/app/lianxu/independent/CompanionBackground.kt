package app.lianxu.independent

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

internal object CompanionScheduler {
    private val scheduling=kotlinx.coroutines.sync.Mutex()
    suspend fun enqueue(context:Context,repo:CompanionRepository,fromAlarm:Boolean=false)=scheduling.withLock {
        val now=repo.clock()
        var next:Long?=null
        fun alarmAt(t:Long){ if(t>now)next=minOf(next?:t,t) }
        repo.reconcileWake()?.let(::alarmAt)
        WorkManager.getInstance(context).cancelAllWorkByTag("app.lianxu.independent.DailyAgendaWorker")
        repo.refreshRelationshipContacts()
        repo.queued().forEach{o->
            if(o.kind=="say"){
                if(o.notBefore>now)alarmAt(o.notBefore)
                else repo.deliverSay(o.id)?.let{message->CompanionRuntime.changed();CompanionNotifications(context,repo.store,repo).post(message)}
                return@forEach
            }
            val backoff=(o.attempt>0 && o.notBefore<=now)||CompanionRuntime.busy(o.role)||repo.inputPending(o.role)
            alarmAt(o.notBefore)
            val immediate=fromAlarm && o.notBefore<=now
            val request=OneTimeWorkRequestBuilder<CompanionWorker>()
                .setInputData(workDataOf("opportunity" to o.id))
                .setInitialDelay(if(immediate)0L else ContactRetry.delay(o.notBefore,AppServices.companionClock(),backoff),TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag(ContactWake.roleTag(o.role)).build()
            // One generation per persisted not-before/attempt. A deferred generation has a new
            // work name, avoiding self-replacement and KEEP silently dropping its successor.
            WorkManager.getInstance(context).enqueueUniqueWork("lianxu_companion:${o.id}:${o.attempt}:${o.notBefore}"+(if(immediate)":alarm" else ""),ExistingWorkPolicy.KEEP,request)
        }
        ContactWake.alarm(context,next)
    }
    fun cancel(context:Context,role:String) = WorkManager.getInstance(context).cancelAllWorkByTag(ContactWake.roleTag(role))
}

class CompanionWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result {
        val store=Store(applicationContext,AppServices.databaseName)
        try{
            val repo=CompanionRepository(store,AppServices.companionClock)
            val vault = ModelVault(applicationContext, AppServices.vaultNamespace, store)
            HostModelSync.refresh(store, vault)
            ChatLedger(store).recoverInterrupted()
            repo.refreshRelationshipContacts()
            repo.checkContinuity(CompanionRuntime.owner)
            val id=inputData.getString("opportunity")?:return Result.failure()
            val candidate=repo.queued().firstOrNull{it.id==id}?:return Result.success()
            if(candidate.notBefore>AppServices.companionClock())return Result.success()
            if(CompanionRuntime.busy(candidate.role))return Result.retry()
            val job=currentCoroutineContext().job
            CompanionRuntime.register(candidate.role,job)
            var busy=false
            try{CompanionRuntime.mutex(candidate.role).withLock{
                // Receive the durable claim even if cancellation arrives at the IO handoff.
                val o=withContext(NonCancellable){repo.claim(id,CompanionRuntime.owner)}?:run{busy=repo.queued().any{it.id==id};return@withLock}
                var recover=false
                var failure:ContactFailureKind?=null
                var temporary=false;var failureDetail="";var secret:String?=null
                var snapshotRef:CompanionSnapshot?=null
                var accessRef:ModelAccess?=null
                var credentialRef:ModelCredential?=null
                try{
                    currentCoroutineContext().ensureActive()
                    val access=ModelAccess(vault);accessRef=access
                    val credential=access.credential(ModelPurpose.CHAT)?:throw CompanionModelFailure(ChatFailure.MISSING_CONFIG);credentialRef=credential
                    secret=credential.key
                    if(!access.current(ModelPurpose.CHAT,credential.stamp)){recover=true;return@withLock}
                    if(!repo.current(o,CompanionRuntime.owner)){recover=true;return@withLock}
                    val recent=repo.recentContactRounds(o.role)
                    val plan=repo.proactiveQueryPlan(o,recent)
                    var queryInvalid=false
                    val canEmbed:suspend()->Boolean={
                        val valid=!isStopped&&!CompanionRuntime.busy(o.role)&&access.current(ModelPurpose.CHAT,credential.stamp)&&
                            repo.proactiveQueryCurrent(o,CompanionRuntime.owner,plan.dependencies)
                        if(!valid)queryInvalid=true
                        valid
                    }
                    // At most one foreground query embedding; timeout/failure/unconfigured falls back to keywords.
                    val vectors=MemoryVectorIndex(ProcessingRepository(store),access).scores(o.role,plan.query,canEmbed=canEmbed)
                    if(queryInvalid){recover=true;return@withLock}
                    if(!access.current(ModelPurpose.CHAT,credential.stamp)){recover=true;return@withLock}
                    if(!repo.proactiveQueryCurrent(o,CompanionRuntime.owner,plan.dependencies)){recover=true;return@withLock}
                    val factsNow=AppServices.companionClock()
                    val topicsNow=repo.recentTopics(o.role)
                    val facts=repo.contactPaceDescription(o.role,factsNow)+"\n"+"最近已发话题："+topicsNow
                    val sourceAt=store.readableDatabase.rawQuery("SELECT created FROM companion_sources WHERE role=? AND source_id=? ORDER BY revision DESC LIMIT 1",arrayOf(o.role,o.source.toString())).use{if(it.moveToFirst())it.getLong(0)else null}
                    val decisionAt=AppServices.companionClock()
                    val snapshot=repo.contactSnapshot(o,plan.query,budget=0,vectors=vectors,readFacts=facts,config=credential.config,decisionAt=decisionAt);snapshotRef=snapshot
                    if(snapshot.recentTopics!=topicsNow){recover=true;return@withLock}
                    if(!access.current(ModelPurpose.CHAT,credential.stamp)){recover=true;return@withLock}
                    if(!repo.current(o,CompanionRuntime.owner) || !repo.current(store.readableDatabase,snapshot)){recover=true;return@withLock}
                    val recentForModel=snapshot.proactiveRecent.orEmpty()
                    val decision=CompanionModel(AppServices.createTextClient()).reconsider(credential.config,credential.key,o,snapshot,snapshot.roleProfile,decisionAt,facts,sourceAt,recentForModel,recentForModel.firstOrNull{it.id==o.source}){access.current(ModelPurpose.CHAT,credential.stamp)&&repo.current(store.readableDatabase,snapshot)&&!isStopped&&!CompanionRuntime.busy(o.role)}
                    currentCoroutineContext().ensureActive()
                    if(isStopped||CompanionRuntime.busy(o.role)){recover=true;return@withLock}
                    val message=repo.conclude(o,CompanionRuntime.owner,decision,snapshot,executionCurrent={job.isActive&&!isStopped&&!CompanionRuntime.busy(o.role)},decisionAt=decisionAt){access.current(ModelPurpose.CHAT,credential.stamp)}
                    if(message!=null){CompanionRuntime.changed();CompanionNotifications(applicationContext,store,repo).post(message)}
                }catch(e:CancellationException){recover=true;throw e}
                catch(e:Exception){
                    val snapshotInvalid=e is CompanionModelFailure && e.failure==ChatFailure.SOURCE_CHANGED &&
                        (snapshotRef==null || !repo.current(store.readableDatabase,snapshotRef!!) ||
                            accessRef?.let{it.current(ModelPurpose.CHAT,credentialRef?.stamp.orEmpty())}==false || isStopped || CompanionRuntime.busy(o.role))
                    if(snapshotInvalid)recover=true
                    else{temporary=ContactFailures.transient(e);failure=ContactFailures.classify(e);failureDetail=ContactFailures.detail(e,listOfNotNull(secret))}
                }
                finally{withContext(NonCancellable){repo.release(o,CompanionRuntime.owner,recover,failure,failureDetail,temporary)}}
            }}finally{CompanionRuntime.unregister(candidate.role,job)}
            return if(busy)Result.retry() else Result.success()
        }finally{
            try{withContext(NonCancellable){CompanionScheduler.enqueue(applicationContext,CompanionRepository(store,AppServices.companionClock))}}
            finally{store.close()}
        }
    }
}

internal class CompanionNotifications(private val context:Context,private val store:Store,private val repo:CompanionRepository){
    private val manager=context.getSystemService(NotificationManager::class.java)
    companion object{const val CHANNEL="lianxu_companion_messages_v2";const val ROLE="companion_role";const val MESSAGE="companion_message";const val TAG="lianxu-companion"}
    fun allowed()=(Build.VERSION.SDK_INT<33||context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)&&manager.areNotificationsEnabled()
    suspend fun post(id:Long){
        if(!repo.claimNotification(id))return
        if(!allowed()){repo.delivery(id,"permission_missing");return}
        val message=store.message(id)?:run{repo.delivery(id,"unknown");return}
        val friend=store.friends().firstOrNull{it.id==message.friendId}
        MessageNotifications.ensureChannel(manager)
        val intent=LianxuActivity.createIntent(context).apply{
            action=Intent.ACTION_MAIN;addCategory(Intent.CATEGORY_LAUNCHER)
            flags=Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ROLE,message.friendId);putExtra(MESSAGE,id)
        }
        val pending=PendingIntent.getActivity(context,id.toInt(),intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=MessageNotifications.build(store,message,friend?.name,pending)
        try{
            if(!repo.publishIfCurrent(id){MessageNotifications.post(manager,TAG,message,notification);true}){repo.delivery(id,"cancelled");return}
            if(!repo.notificationCurrent(id) || store.message(id)!=message){
                MessageNotifications.cancelMessages(store,message.friendId,setOf(id));repo.delivery(id,"cancelled");return
            }
            val observed=manager.activeNotifications.any{MessageNotifications.isChild(it.tag,TAG)&&MessageNotifications.messageId(it)==id}
            repo.delivery(id,"requested",observed)
        }catch(_:Exception){repo.delivery(id,"unknown")}
    }
    suspend fun reconcile(){
        val stale=mutableSetOf<Long>()
        val active=manager.activeNotifications.filter(MessageNotifications::isMessage).distinctBy(MessageNotifications::messageId)
        for(notice in active){
            val id=MessageNotifications.messageId(notice)
            if(MessageNotifications.isChild(notice.tag,TAG)){
                if(!repo.notificationCurrent(id))stale+=id
            }else if(store.message(MessageNotifications.targetMessageId(store,notice))
                ?.let{!it.deleted&&it.friendId==MessageNotifications.role(notice)}!=true)stale+=id
        }
        MessageNotifications.cancel(manager){MessageNotifications.messageId(it) in stale}
    }
}
