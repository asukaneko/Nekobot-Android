package app.lianxu.independent

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.withLock

internal object ContactWake {
    internal val restoreActions:Set<String> = setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED,"app.lianxu.CONTACT_DUE")
    const val RECONCILE_WORK = "lianxu_contact_wake_reconcile"
    fun roleTag(role:String) = "lianxu_companion:$role"
    fun alarm(context:Context,next:Long?){
        val manager=context.getSystemService(AlarmManager::class.java)
        val intent=PendingIntent.getBroadcast(context,0,Intent(context,ContactWakeReceiver::class.java).setAction("app.lianxu.CONTACT_DUE"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if(next==null)manager.cancel(intent)
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,intent)
    }
}
class ContactWakeReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action !in ContactWake.restoreActions)return
        val pending=goAsync()
        try{
            val op=WorkManager.getInstance(context).enqueueUniqueWork(ContactWake.RECONCILE_WORK,ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<ContactWakeWorker>().build())
            op.result.addListener({pending.finish()},java.util.concurrent.Executor{it.run()})
        }catch(e:RuntimeException){pending.finish();throw e}
    }
}
class ContactWakeWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=Store(applicationContext,AppServices.databaseName).use{store->
        CompanionScheduler.enqueue(applicationContext,CompanionRepository(store,AppServices.companionClock),true)
        Result.success()
    }
}
