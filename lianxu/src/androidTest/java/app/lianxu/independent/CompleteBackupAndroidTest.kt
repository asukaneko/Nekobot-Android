package app.lianxu.independent

import android.content.ContentValues
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.ByteArrayOutputStream

/** Only isolated synthetic databases, opaque fixture files and fake credentials. */
class CompleteBackupAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private data class Fixture(val store:Store,val repo:ProcessingRepository,val vault:ModelVault,val backup:BackupRepository,val name:String)
    private val fixtures=mutableListOf<Fixture>();private lateinit var f:Fixture
    private suspend fun fixture():Fixture {
        val name="backup-${System.nanoTime()}";val s=Store(context,"$name.db");val p=ProcessingRepository(s);val v=ModelVault(context,name,s)
        return Fixture(s,p,v,BackupRepository(s,v),name).also{fixtures+=it}
    }
    @Before fun setup()=runBlocking{f=fixture();f.store.add(listOf(Friend("a","合成甲","成年角色甲","原人设"),Friend("b","合成乙","另一角色")),false);seed()}
    @After fun cleanup(){fixtures.forEach{x->x.vault.list().forEach{x.vault.delete(it.id)};x.store.close();context.deleteDatabase("${x.name}.db");java.io.File(context.noBackupFilesDir,x.name).deleteRecursively()}}
    private fun config(id:String="service",endpoint:String="https://example.invalid/v1")=ModelConfig(id,"合成服务","custom",endpoint,"fake-model",32000,1024)
    private suspend fun turn(id:String="a",body:String="合成原话"):SourceDialogue {val l=ChatLedger(f.store);val t=l.begin(id,body,"service");check(l.finish(t.id,1,"合成回复，这是完整测试回答。"));return f.repo.sources(id).last()}
    private suspend fun seed(){
        f.store.setPreference(ChatUnread.KEY_PREFIX+"a","2")
        val source=turn();turn("b","其他角色的原话")
        val m=StoredMemory("memory-a","a",MemoryCategory.STATE_FACT,"合成事实",core=true,locked=true,about=MemoryAbout.USER,evidence=listOf(MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)))
        val n=m.copy(id="memory-b",text="另一条合成事实")
        f.repo.tx{db->f.repo.saveMemory(db,m);f.repo.saveMemory(db,n);f.repo.candidate(db,"a",m.id,m,"需要确认","candidate-a")
            db.insertOrThrow("candidate_injections",null,ContentValues().apply{put("candidate_id","candidate-a");put("friend_id","a");put("user_message_id",source.user.id)})
        }
        f.store.setPreference(RolePromptStore.key("a"),RolePromptStore.encode(RolePrompts(expression="合成语气",examples=listOf(DialogueExample(source.user.text,requireNotNull(source.assistant).text)),examplesEnabled=true)))
        f.store.setPreference("role-examples:a",JSONObject().put("state","ACTIVE").put("optedIn",true).put("selected",org.json.JSONArray().put(JSONObject().put("id",source.requestId).put("revision",1).put("pair",JSONObject().put("user",source.user.text).put("assistant",requireNotNull(source.assistant).text)))).toString())
        f.store.setPreference("memory-associations-v1:a","""[{"character":"a","source":"memory-a","source_version":1,"target":"memory-b","target_version":1,"kind":"explicit_reference","reason":"合成关联","quote":"合成原话","target_quote":"合成事实","batch":"old-batch"}]""")
        f.store.setPreference("memory-reference-v1:a:${source.user.id}","""{"format":1,"memoryIds":["memory-a"]}""")
        f.store.setPreference("nickname","合成用户");f.store.setPreference("compact","true")
        RoleAssets(f.repo).put("a",RoleAssets.Asset("avatar.png","avatar","image/png",byteArrayOf(1,2,3,4)))
        RoleAssets(f.repo).put("a",RoleAssets.Asset("attachments/note.bin","attachment","application/octet-stream",byteArrayOf(9,8,7)))
        f.vault.save(config(),"synthetic-key-original");f.vault.setPurpose(ModelPurpose.CHAT,"service")
    }
    /** 带密钥的备份必须用备份密码封存（至少 BackupKeySeal.MIN_PASSWORD 位）；这里用一条 16 位以上的合成密码。 */
    private fun pw()="合成备份密码-synthetic-0123456789".toCharArray()
    private fun pack(export:BackupRepository.Export):BackupArchive.Package=BackupArchive.read(ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray().inputStream())
    private suspend fun roundTrip(target:Fixture,all:Boolean=false,keys:Boolean=false):List<String>{val p=pack(f.backup.export(if(all)null else "a",keys,if(keys)pw()else null));return target.backup.commit(target.backup.preview(p,if(all)"REPLACE"else"ADD"),all,password=if(keys)pw()else null)}
    @Test fun quoteSurvivesRoleImportAndRejectsMissingTarget()=runBlocking {
        val ledger=ChatLedger(f.store)
        val original=turn(body="需要引用的旧消息").user
        val quote=ChatReplyQuote(original.id,true,original.text)
        val t=ledger.begin("a","引用后的回答","service",quote=quote)
        assertEquals(quote,ledger.begin("a","引用后的回答","service",id=t.id,quote=quote).replyQuote)
        assertTrue(ledger.finish(t.id,1,"已收到"))
        val other=fixture()
        val role=roundTrip(other).single()
        val restored=other.store.messages().single { it.friendId==role && it.text==original.text }
        val restoredTurn=ChatLedger(other.store).all().single { it.replyQuote!=null }
        assertNotEquals(t.id,restoredTurn.id)
        assertEquals(quote.copy(messageId=restored.id),restoredTurn.replyQuote)
        val export=f.backup.export("a")
        export.root["roles"].asJsonArray.single().asJsonObject["preferences"].asJsonObject
            .addProperty(ChatReplyQuote.PREFIX+t.id,quote.copy(messageId=Long.MAX_VALUE).encode())
        assertTrue(runCatching { other.backup.preview(pack(export),"ADD") }.isFailure)
    }
    @Test fun dailyAgendaSurvivesBackupAsInactiveHistory()=runBlocking {
        val zone = java.time.ZoneId.systemDefault()
        val started = java.time.LocalDate.now(zone).plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        var now = started
        val core=CompanionRepository(f.store){now}
        core.setPolicy("a",true,"test")
        val q=QuietHours(false,1310,430)
        f.store.savePreference(QuietHours.KEY,q.encode())
        val planner=DailyPlanner(core)
        var calls = 0
        val client = object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                assertTrue(request.messages.first().content.contains(ContactTime.GUIDE))
                calls++
                val json = if (calls == 1) """{"points":[{"when":"30分钟后","reason":"想到昨天的聊天"}]}""" else """{"points":[]}"""
                return TextChatResult.Success(json)
            }
        }
        planner.run("a",ModelAccess(f.vault),client)
        val point=core.queued().single{it.id.startsWith("daily:")}
        assertEquals(0L,point.source);assertTrue(planner.wakes().single{it.role=="a"}.due>core.clock())
        planner.run("a",ModelAccess(f.vault),client);assertEquals(1,core.queued().count{it.id.startsWith("daily:")})
        for(all in listOf(false,true)){
            val target=fixture();roundTrip(target,all)
            val restored=CompanionRepository(target.store)
            assertTrue(restored.queued().isEmpty());assertTrue(DailyPlanner(restored).wakes().isEmpty())
            if(all)assertEquals(q,QuietHours.decode(target.store.preference(QuietHours.KEY,"")))
        }
        now=point.notBefore
        val due=requireNotNull(core.claim(point.id,"test"))
        val text="刚想起你说的那首歌。\n\n我有点好奇后来怎么样了。"
        val sent = requireNotNull(core.conclude(due,"test",OpportunityDecision("send","接着昨天的话题",text),core.snapshot("a")){true})
        assertEquals(2,ChatBubbleSegments.forMessage(text,false).size)
        assertEquals(1,core.contactPace("a",now).streak)
        assertTrue(planner.wakes().single{it.role=="a"}.due>now)
        suspend fun reply(): Long {
            val id = turn("a", "嗯嗯好").user.id
            f.repo.tx { db -> db.execSQL("UPDATE messages SET created=? WHERE id=?", arrayOf(now, id)) }
            return id
        }
        suspend fun deleteMessage(id: Long) = f.repo.tx { db ->
            db.execSQL("INSERT OR REPLACE INTO message_state(message_id,revision,deleted) VALUES(?,2,1)", arrayOf(id))
        }
        val replyId = reply()
        assertEquals(0, core.contactPace("a", now).streak)
        deleteMessage(replyId)
        assertEquals(1, core.contactPace("a", now).streak)
        val ledger=ChatLedger(f.store)
        assertTrue(core.contactHistory("a").any { it.id==sent })
        assertTrue(ledger.completedMessages("a").any { it.id==sent })
        core.forget("a",sent)
        assertFalse(core.contactHistory("a").any { it.id==sent })
        assertFalse(ledger.completedMessages("a").any { it.id==sent })
        assertTrue(f.store.messages().any { it.id==sent && it.text==text })
        deleteMessage(sent)
        assertEquals(0, core.contactPace("a", now).today)
        assertEquals(0, core.contactPace("a", now).streak)

        reply()
        assertEquals(started + 4 * 3_600_000L, planner.wakes().single().due)
        now = started + 4 * 3_600_000L - 60_000L
        reply()
        val idleAt = now + 30 * 60_000L
        assertEquals(idleAt, planner.wakes().single().due)
        now = idleAt - 1
        planner.run("a", ModelAccess(f.vault), client)
        assertEquals(1, calls)
        now = idleAt
        planner.run("a", ModelAccess(f.vault), client)
        assertEquals(2, calls)
        assertTrue(core.queued().isEmpty())
        repeat(3) {
            now += 60_000L
            reply()
            assertEquals(idleAt + 4 * 3_600_000L, planner.wakes().single().due)
            planner.run("a", ModelAccess(f.vault), client)
        }
        assertEquals(2, calls)
    }
    @Test fun modelStopRemindingCancelsTheOpportunityButPreservesTheSource() = runBlocking {
        val source = turn(body = "明天再问我读书的事").user
        val core = CompanionRepository(f.store)
        val ledger = ChatLedger(f.store)
        val request = "不用再提醒我读书了"
        val turn = ledger.begin("a", request, "service")
        val snapshot = core.snapshot("a")
        f.repo.tx { db ->
            db.execSQL("""INSERT INTO companion_opportunities(id,role,source_id,revision,epoch,policy_version,not_before,expires_at,reason,state)
                VALUES('reminder','a',?,1,0,0,0,1,'fixture','queued')""", arrayOf(source.id))
        }
        val args = JSONObject().put("authorization", "current_direct_request").put("action", "stop_reminding")
            .put("quote", request).put("targets", org.json.JSONArray().put(source.id))
        val proposal = JointControl.parse(args, request, core.clock(), snapshot.sources.map { it.turnId }.toSet(), null)
        assertTrue(core.queued().any { it.id == "reminder" })
        assertTrue(core.accept(turn, proposal, snapshot) { true })
        assertFalse(core.queued().any { it.id == "reminder" })
        assertTrue(ledger.completedMessages("a").any { it.id == source.id })
    }

    private suspend fun seedArchivePreferences(role: String) {
        f.store.setPreference(LearningControls.key(role), """{"habit":{"pinned":true}}""")
        f.repo.tx { db ->
            db.execSQL("INSERT INTO memory_batches(id,friend_id,json,state) VALUES(?,?,'{}','COMMITTED')",
                arrayOf("batch-$role", role))
            db.execSQL("""INSERT INTO companion_opportunities(id,role,revision,epoch,policy_version,not_before,expires_at,reason,state)
                VALUES(?,?,1,0,0,0,1,'fixture','cancelled')""", arrayOf("opportunity-$role", role))
        }
        f.store.setPreference("memory-dropped:batch-$role", "dropped-$role")
        f.store.setPreference(ContactFailures.errorKey("opportunity-$role"), "error-$role")
    }

    private suspend fun assertArchivePreferences(role: String, present: Boolean) {
        val expected = mapOf(
            LearningControls.key(role) to """{"habit":{"pinned":true}}""",
            "memory-dropped:batch-$role" to "dropped-$role",
            ContactFailures.errorKey("opportunity-$role") to "error-$role"
        )
        for ((key, value) in expected) {
            assertEquals(key, if (present) value else "absent", f.store.preference(key, "absent"))
        }
    }

    private suspend fun previewOverwrite(records: Boolean): Pair<RoleArchiveRepository, RoleArchiveRepository.Preview> {
        val archive = RoleArchiveRepository(f.store)
        val pack = RoleArchive.validate(archive.export("b", records).toString().toByteArray())
        return archive to archive.preview(pack, "a")
    }

    @Test fun recordsOverwriteClearsOnlyTheTargetsOwnedPreferences() = runBlocking {
        seedArchivePreferences("a")
        seedArchivePreferences("b")
        f.store.setPreference(ChatUnread.KEY_PREFIX + "a", Long.MAX_VALUE.toString())
        f.store.setPreference(ChatUnread.KEY_PREFIX + "b", "17")
        val (archive, preview) = previewOverwrite(records = true)
        archive.commit(preview, confirmOverwrite = true)
        val restored = f.store.messagesFor("a")
        val watermark = f.store.preference(ChatUnread.KEY_PREFIX + "a", "").toLong()
        assertEquals(ChatUnread.latest(restored), watermark)
        assertEquals(0, ChatUnread.count(restored, watermark))
        assertEquals("17", f.store.preference(ChatUnread.KEY_PREFIX + "b", ""))
        f.store.setPreference(ChatUnread.KEY_PREFIX + "a", (watermark + 1).toString())
        f.repo.tx { db -> ChatUnread.markRestored(db, "a") }
        assertEquals((watermark + 1).toString(), f.store.preference(ChatUnread.KEY_PREFIX + "a", ""))
        assertArchivePreferences("a", present = false)
        assertArchivePreferences("b", present = true)
        assertEquals(f.store.messagesFor("b").map { it.text }, f.store.messagesFor("a").map { it.text })
    }

    @Test fun roleOnlyOverwriteRetainsMessagesAndLearningControls() = runBlocking {
        seedArchivePreferences("a")
        seedArchivePreferences("b")
        val oldMessages = f.store.messagesFor("a")
        val (archive, preview) = previewOverwrite(records = false)
        archive.commit(preview, confirmOverwrite = true)
        assertEquals(oldMessages, f.store.messagesFor("a"))
        assertTrue(f.repo.read { db -> LearningControls.read(db, "a").getValue("habit").pinned })
        assertEquals("error-a", f.store.preference(ContactFailures.errorKey("opportunity-a"), "absent"))
        assertArchivePreferences("b", present = true)
    }

    @Test fun interruptedRecordsOverwriteRestoresPreferencesAndTheirOwners() = runBlocking {
        seedArchivePreferences("a")
        seedArchivePreferences("b")
        val oldMessages = f.store.messagesFor("a")
        val (archive, preview) = previewOverwrite(records = true)
        val interruption = IllegalStateException("fixture interruption")
        val result = runCatching { archive.commit(preview, confirmOverwrite = true, checkpoint = { throw interruption }) }
        assertEquals(interruption.message, result.exceptionOrNull()?.message)
        assertArchivePreferences("a", present = true)
        assertArchivePreferences("b", present = true)
        assertEquals(oldMessages, f.store.messagesFor("a"))
        // Retrying the same preview must still find the old batch and opportunity by role.
        archive.commit(preview, confirmOverwrite = true)
        assertArchivePreferences("a", present = false)
    }

    @Test fun learningControlsAndDisputedNoteTravelWithRoleAndFullBackup()=runBlocking{
        val seed=LearningRecordsFixture(f.store)
        seed.now=System.currentTimeMillis()
        val turn=seed.proposeHabit()
        val learning=seed.core.learningRecords("a").single().state
        seed.core.controlLearning("a",learning.id,"pin")
        seed.core.controlLearning("a",learning.id,"pause")
        val ref=learning.source
        assertEquals(turn.userMessageId,ref.turnId)
        f.repo.tx{db->
            val proposal=JsonParser.parseString(db.rawQuery("SELECT proposal FROM companion_sources WHERE role=? AND source_id=?",arrayOf("a",ref.turnId.toString())).use{it.moveToFirst();it.getString(0)}).asJsonObject
            proposal.add("innerNote",Gson().toJsonTree(ReviewInnerNote("想一起读完这本书",seed.now)))
            db.execSQL("UPDATE companion_sources SET proposal=? WHERE role=? AND source_id=?",arrayOf<Any>(proposal.toString(),"a",ref.turnId))
        }
        assertTrue(seed.core.correctInnerNote(ref))
        for(all in listOf(false,true)){
            val target=fixture()
            val ids=roundTrip(target,all)
            val id=if(all)ids.first{restored->target.store.friends().first{it.id==restored}.name=="合成甲"} else ids.single()
            val core=CompanionRepository(target.store){seed.now}
            assertEquals(ChatUnread.latest(target.store.messagesFor(id)).toString(), target.store.preference(ChatUnread.KEY_PREFIX + id, ""))
            val restored=core.learningRecords(id).single().state
            assertTrue(restored.pinned);assertEquals("paused",restored.state);assertEquals("chat",restored.origin)
            assertNull(core.relationship(id).innerNote)
            val record=target.repo.read{db->db.rawQuery("SELECT proposal FROM companion_sources WHERE role=? AND source_id=?",arrayOf(id,restored.source.turnId.toString())).use{it.moveToFirst();Gson().fromJson(it.getString(0),ExperienceProposal::class.java)}}
            assertTrue(requireNotNull(record.innerNote).disputed)
            core.controlLearning(id,restored.id,"resume")
            assertEquals("已记牢",core.learningRecords(id).single().state.familiarity)
            core.forget(id,restored.source.turnId);assertTrue(core.learningRecords(id).isEmpty())
            target.backup.deleteRole(target.backup.previewRoleDeletion(id),true)
            assertEquals("",target.store.preference(LearningControls.key(id),""))
            assertEquals("",target.store.preference(ChatUnread.KEY_PREFIX + id,""))
        }
    }
}
