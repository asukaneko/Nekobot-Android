package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import com.google.gson.JsonObject
import java.io.ByteArrayOutputStream

/** Isolated synthetic DBs only. Does not use providers, user databases or model credentials. */
class RoleArchiveAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var transfer:RoleArchiveRepository;private lateinit var dbName:String
    @Before fun setup()=runBlocking{dbName="archive-${System.nanoTime()}.db";store=Store(context,dbName);repo=ProcessingRepository(store);transfer=RoleArchiveRepository(store);store.add(listOf(Friend("a","Synthetic A","Adult test role"),Friend("b","Synthetic B","Unrelated role")),false)}
    @After fun cleanup(){store.close();context.deleteDatabase(dbName)}
    private fun pack(root:JsonObject):RoleArchive.Package=RoleArchive.read(ByteArrayOutputStream().also{RoleArchive.write(root,it)}.toByteArray().inputStream())
    private suspend fun seed(){val ledger=ChatLedger(store);val t=ledger.begin("a","Synthetic preference: low sugar","unused-config");check(ledger.finish(t.id,1,"Synthetic reply"));val source=repo.sources("a").single()
        val m=StoredMemory("m1","a",MemoryCategory.PREFERENCE_BOUNDARY,"Synthetic low sugar",core=true,locked=true,about=MemoryAbout.USER,evidence=listOf(MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)))
        repo.tx{db->repo.saveMemory(db,m);repo.candidate(db,"a","m1",m,"Synthetic question","candidate1")
        }
    }
    @Test fun overwriteNeedsConfirmationAndPreservesUnrelatedRole()=runBlocking{seed();store.setPreference(ChatUnread.KEY_PREFIX+"b","42");val p=pack(transfer.export("a",true));val before=transfer.export("b",true);val plan=transfer.preview(p,"b");assertTrue(plan.impact.contains("覆盖"));assertTrue(runCatching{transfer.commit(plan)}.isFailure);assertEquals(before,transfer.export("b",true));transfer.commit(plan,true);assertEquals(store.messagesFor("b").maxOf{it.id}.toString(),store.preference(ChatUnread.KEY_PREFIX+"b",""));assertEquals(1,repo.memories("b").size);assertEquals(1,repo.memories("a").size)}
}
