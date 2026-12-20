package app.lianxu.independent

import android.app.NotificationManager
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** The external driver kills the package process after this notification and taps the SystemUI row. */
class ResearchColdStartTest {
    @Test fun persistedNotificationFixture():Unit=runBlocking {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        if(android.os.Build.VERSION.SDK_INT>=33)inst.uiAutomation.grantRuntimePermission(context.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        val mode=InstrumentationRegistry.getArguments().getString("coldMode") ?: "roundtrip"
        val role="research-cold-start-test-role"
        val marker="资料核对完成：青桐书屋周日十点开门。"
        val name="验收书屋"
        Store(context,AppServices.databaseName).use { store->
            val vault=ModelVault(context,AppServices.vaultNamespace,store)
            val repo=BackupRepository(store,vault)
            suspend fun cleanup(){
                if(store.friends().any{it.id==role && it.name==name}) repo.deleteRole(repo.previewRoleDeletion(role),true)
            }
            if(mode=="cleanup"){cleanup();return@use}
            require(mode=="seed" || mode=="roundtrip")
            require(store.friends().none{it.id==role})
            try {
                store.add(listOf(Friend(role,name,"仪器测试专用角色")),false)
                val ledger=ChatLedger(store)
                val tasks=ResearchTasks(store)
                val origin=ledger.begin(role,"青桐书屋几点开门？","fixture")
                val id=tasks.submit(origin,"开门时间","synthetic","fixture-stamp"){true}
                tasks.claim(id,"process-fixture");ledger.finish(origin.id,1,"我查一下")
                tasks.finish(id,"ready",marker,listOf(ResearchEvidence("营业时间","https://example.invalid/open","十点开门")))
                val message=requireNotNull(tasks.deliver(id){true})
                assertEquals(LocalResult.SUBMITTED,ChatReplyNotifications.post(store,role,id,message){false})
                tasks.notified(id)
                val notices=context.getSystemService(NotificationManager::class.java).activeNotifications
                assertEquals(1,notices.count{it.tag==ChatReplyNotifications.TAG && it.id==message.toInt()})
                inst.sendStatus(0,Bundle().apply{putString("resultMessage",message.toString());putString("role",role)})
            } finally {if(mode=="roundtrip")cleanup()}
        }
    }
}
