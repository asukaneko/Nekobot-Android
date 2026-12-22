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
    @After fun cleanup(){fixtures.forEach{x->x.vault.list().forEach{x.vault.delete(it.id)};Stickers.directory(x.store).deleteRecursively();x.store.close();context.deleteDatabase("${x.name}.db");java.io.File(context.noBackupFilesDir,x.name).deleteRecursively()}}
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
    @Test fun fullBackupRestoresIdleAndLegacyRoundSettings()=runBlocking {
        val key=ReplyAccountingQueue.LOCAL_PREFIX+"a"
        val target=fixture()
        f.store.setPreference(key,"1000")
        for(minutes in listOf<Int?>(null,0,30)){
            val saved=MemoryRules(reviewRounds=7,reviewIdleMinutes=minutes?:15)
            val json=saved.json().put("version",3)
            if(minutes==null)json.remove("reviewIdleMinutes")
            f.store.setPreference(MemoryRules.KEY,json.toString())
            roundTrip(target,all=true)
            assertEquals(saved,target.repo.memoryRules().first)
            assertEquals("",target.store.preference(key,""))
        }
    }
    @Test fun fullBackupRestoresThinkingKeysAndLegacyOmissions() = runBlocking {
        val fixtures = listOf(
            ModelConfig("effort", "合成强度", "opendesign-go", ProviderPresets.get("opendesign-go").base,
                "minimax-m4", 128000, 8192, thinkingMode = "medium"),
            ModelConfig("enabled", "合成开启", "mimo", ProviderPresets.get("mimo").base,
                "mimo-v2.6-pro", 128000, 8192, thinkingMode = "on"),
            ModelConfig("disabled", "合成关闭", "mimo", ProviderPresets.get("mimo").base,
                "mimo-v2.6-pro", 128000, 8192, thinkingMode = "off"),
            config("legacy")
        )
        fixtures.forEach { f.vault.save(it, "synthetic-only") }
        val target = fixture()
        f.backup.export().use { exported ->
            val legacy = exported.root["models"].asJsonArray.map { it.asJsonObject["config"].asJsonObject }
                .single { it["id"].asString == "legacy" }
            legacy.remove("thinkingMode")
            legacy.remove("thinkingCustom")
            pack(exported).use { archive ->
                target.backup.commit(target.backup.preview(archive, "REPLACE"), true)
            }
        }
        for (original in fixtures) {
            val restored = target.vault.list().single { it.id == original.id }
            assertEquals(original.thinkingMode, restored.thinkingMode)
            assertTrue(restored.matchesReceivedStamp(stableDigest(original.toString())))
        }
    }

    @Test fun legacyResponsesIncludeConfigSurvivesColdVaultReadAndFullBackup()=runBlocking {
        val legacy=ModelConfig("legacy-responses","合成旧版 Responses","custom-responses","https://relay.example.com/v1","relay-model",
            128000,4096,thinkingMode="high",thinkingCustom="""{"include":["reasoning.encrypted_content"]}""")
        f.vault.save(legacy,"synthetic-only")
        // Cold Vault read after cache invalidation must keep the old persisted row, not skip it.
        ModelVaultCache.invalidate(f.name)
        val cold=ModelVault(context,f.name,f.store).list().single{it.id==legacy.id}
        assertEquals(legacy,cold)
        assertEquals(legacy.thinkingCustom,cold.thinkingCustom)
        assertNull(ThinkingFields.persistedCustomError(cold.thinkingCustom,responses=true))
        assertNotNull(ThinkingFields.runtimeConflict(cold))

        // 2.0.0-style full backup export/import restores the same original config and can re-export it.
        val target=fixture()
        f.backup.export().use { exported ->
            val rawConfig=exported.root["models"].asJsonArray.map{it.asJsonObject["config"].asJsonObject}
                .single{it["id"].asString==legacy.id}
            assertEquals(legacy.thinkingCustom,rawConfig["thinkingCustom"].asString)
            pack(exported).use { archive -> target.backup.commit(target.backup.preview(archive,"REPLACE"),true) }
        }
        ModelVaultCache.invalidate(target.name)
        val imported=ModelVault(context,target.name,target.store).list().single{it.id==legacy.id}
        assertEquals(legacy,imported)
        assertEquals(legacy.thinkingCustom,imported.thinkingCustom)
        val conflict=ThinkingFields.runtimeConflict(imported)
        assertNotNull(conflict);assertTrue(conflict!!.contains("include"))
        assertTrue(validModelMetadata(imported))
        // Re-export from the restored vault still carries the legacy custom JSON unchanged.
        target.backup.export().use { reexported ->
            val again=reexported.root["models"].asJsonArray.map{it.asJsonObject["config"].asJsonObject}
                .single{it["id"].asString==legacy.id}
            assertEquals(legacy.thinkingCustom,again["thinkingCustom"].asString)
        }
    }

    @Test fun fullBackupRoundTripsExplicitVectorAndDefaultsLegacyChat() = runBlocking {
        val vector = config("relay-vector").copy(embedding = true)
        f.vault.save(vector, "synthetic-only")
        f.vault.setPurpose(ModelPurpose.EMBEDDING, vector.id)
        val target = fixture()
        f.backup.export().use { exported ->
            val configs = exported.root["models"].asJsonArray.associate {
                val config = it.asJsonObject["config"].asJsonObject
                config["id"].asString to config
            }
            assertTrue(configs.getValue(vector.id)["embedding"].asBoolean)
            assertFalse(configs.getValue("service").has("embedding"))
            pack(exported).use { archive -> target.backup.commit(target.backup.preview(archive, "REPLACE"), true) }
        }
        val restored = target.vault.list().associateBy { it.id }
        assertEquals(vector, restored[vector.id])
        assertFalse(restored.getValue("service").embedding)
        assertEquals("service", target.vault.purposeId(ModelPurpose.CHAT))
        assertEquals(vector.id, target.vault.purposeId(ModelPurpose.EMBEDDING))
    }

    @Test fun researchSelectionAndLegacyBackups() = runBlocking {
        val access = ModelAccess(f.vault)
        val inherited = requireNotNull(access.researchCredential())
        assertEquals("service", inherited.config.id)
        for (keys in listOf(false, true)) {
            f.backup.export(includeKeys=keys,password=if(keys) pw() else null).use {
                assertFalse(it.root["selections"].asJsonObject.has("research"))
            }
            val target = fixture()
            roundTrip(target, all=true, keys=keys)
            assertEquals("", target.vault.purposeId(ModelPurpose.RESEARCH))
        }
        f.vault.save(config("helper"), "synthetic-helper")
        f.vault.setPurpose(ModelPurpose.RESEARCH,"helper")
        assertFalse(access.researchCurrent(inherited.stamp))
        for (keys in listOf(false,true)) {
            val target = fixture()
            roundTrip(target, all=true, keys=keys)
            assertEquals("helper",target.vault.purposeId(ModelPurpose.RESEARCH))
            if (keys) assertEquals("helper",ModelAccess(target.vault).researchCredential()?.config?.id)
            else assertNull(ModelAccess(target.vault).researchCredential())
        }
        f.backup.export("a").use { assertEquals(0,it.root["selections"].asJsonObject.size()) }
        f.vault.delete("helper")
        assertEquals("service", access.researchCredential()?.config?.id)
        assertFalse(access.researchCurrent(inherited.stamp))
    }
    private fun pw()="合成备份密码-synthetic-0123456789".toCharArray()
    private fun pack(export:BackupRepository.Export):BackupArchive.Package=BackupArchive.read(ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray().inputStream())
    private suspend fun roundTrip(target:Fixture,all:Boolean=false,keys:Boolean=false):List<String>{val p=pack(f.backup.export(if(all)null else "a",keys,if(keys)pw()else null));return target.backup.commit(target.backup.preview(p,if(all)"REPLACE"else"ADD"),all,password=if(keys)pw()else null)}
    private suspend fun seedWaitAndContactErrors(role: String): Map<String,String> {
        val turn = ChatLedger(f.store).begin(role,"待回复","service",waiting=true)
        val preferences = mutableMapOf(ReplyDelay.WAIT_PREFIX+role to "${turn.id}:${turn.userMessageId}")
        f.repo.tx { db ->
            for (n in 1..2) {
                val opportunity = "failed-$role-$n"
                db.execSQL("""INSERT INTO companion_opportunities(id,role,revision,epoch,policy_version,not_before,expires_at,reason,state)
                    VALUES(?,?,0,0,1,10,20,'合成联系','failed')""",arrayOf(opportunity,role))
                val key = ContactFailures.errorKey(opportunity)
                val detail = "合成失败详情 $opportunity"
                db.execSQL("INSERT INTO preferences(key,value) VALUES(?,?)",arrayOf(key,detail))
                preferences[key] = detail
            }
        }
        return preferences
    }

    private suspend fun assertRolePreferences(values: Map<String,String>, present: Boolean) {
        for ((key,value) in values) assertEquals(key,if(present) value else "",f.store.preference(key,""))
    }

    @Test fun singleRoleReplacementClearsOnlyItsWaitAndContactErrors(): Unit = runBlocking {
        pack(f.backup.export("a")).use { saved ->
            val target = seedWaitAndContactErrors("a")
            val other = seedWaitAndContactErrors("b")
            assertRolePreferences(target,true)
            f.backup.commit(f.backup.preview(saved,"REPLACE","a"),true)
            assertRolePreferences(target,false)
            assertRolePreferences(other,true)
        }
    }

    @Test fun roleDeletionClearsOnlyItsWaitAndContactErrors(): Unit = runBlocking {
        val target = seedWaitAndContactErrors("a")
        val other = seedWaitAndContactErrors("b")
        assertRolePreferences(target,true)
        f.backup.deleteRole(f.backup.previewRoleDeletion("a"),true)
        assertRolePreferences(target,false)
        assertRolePreferences(other,true)
    }

    @Test fun replacingOrDeletingARoleRemovesOnlyItsPostedChatNotifications():Unit=runBlocking{
        val manager=context.getSystemService(android.app.NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
        check(manager.areNotificationsEnabled()){"此用例需要专属模拟器测试包的通知权限"}
        MessageNotifications.ensureChannel(manager)
        val ids=listOf(700001,700002)
        suspend fun present(id:Int)=manager.activeNotifications.any{it.tag==ChatReplyNotifications.TAG&&it.id==id}
        fun post(id:Int,role:String){
            val extras=android.os.Bundle().apply{putString(CompanionNotifications.ROLE,role)}
            manager.notify(ChatReplyNotifications.TAG,id,android.app.Notification.Builder(context,CompanionNotifications.CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("合成回复").addExtras(extras).build())
        }
        try{
            val p=pack(f.backup.export("a"))
            post(ids[0],"a");post(ids[1],"b")
            withTimeout(5000){while(!present(ids[0])||!present(ids[1]))delay(25)}
            f.backup.commit(f.backup.preview(p,"REPLACE","a"),true)
            withTimeout(5000){while(present(ids[0]))delay(25)};assertTrue(present(ids[1]))
            f.backup.deleteRole(f.backup.previewRoleDeletion("b"),true)
            withTimeout(5000){while(present(ids[1]))delay(25)}
        }finally{ids.forEach{manager.cancel(ChatReplyNotifications.TAG,it)}}
    }
    @Test fun theTwoHundredAndFirstToolReceiptStillRoundTrips():Unit=runBlocking{
        val turn=f.repo.sources("a").first()
        fun receipt(n:Int)=ChatToolActivity("r$n",1,"读取","success",kind=ChatToolActivity.READ)
        f.repo.tx{db->
            db.execSQL("INSERT OR REPLACE INTO preferences VALUES(?,?)",arrayOf(ChatToolJournal.key(turn.requestId),Gson().toJson((1..200).map(::receipt))))
            ChatToolJournal.put(db,turn.requestId,receipt(201))
            assertEquals((2..201).map{"r$it"},ChatToolJournal.read(db,turn.requestId).map{it.id})
        }
        val other=fixture();val role=roundTrip(other).single()
        assertEquals(200,ChatLedger(other.store).all().single{it.friendId==role}.toolActivities.size)
    }
    @Test fun settingsEditsRefreshGeneratedBioAndRetainAnImportedIndependentBio()=runBlocking {
        for((id,bio) in listOf("generated" to "原设定","custom" to "独立简介")){
            f.store.addConfigured(Friend(id,id,bio),RolePrompts(characterDefinition="原设定"))
            f.store.saveConfigured(id,id){it.copy(characterDefinition="新设定")}
        }
        // Historical imports can carry an empty standalone bio and an empty definition.
        f.repo.tx { db -> db.execSQL("UPDATE friends SET bio='' WHERE id='b'") }
        f.store.setPreference(RolePromptStore.key("b"), RolePromptStore.encode(RolePrompts(characterDefinition="")))
        f.store.saveConfigured("b", "历史角色") { it.copy(characterDefinition="新设定") }
        val friends=f.store.friends().associateBy{it.id}
        assertEquals("", friends.getValue("b").bio)
        assertEquals("新设定",friends.getValue("generated").bio);assertEquals("独立简介",friends.getValue("custom").bio)
    }
    @Test fun sourceChangeCancelsOnlyUnverifiedAutomaticPlans()=runBlocking{
        val turn=f.repo.sources("a").first()
        val unrelated=turn(body="另一条约定").source
        suspend fun setup(prefix:String){f.repo.tx{db->
            for(key in listOf("daily:$prefix","daily:failed:$prefix","daily:manual:$prefix",prefix)){
                val cited=key==prefix
                db.insertOrThrow("companion_opportunities",null,ContentValues().apply{
                    put("id",key);put("kind",if(cited||key.startsWith("daily:manual:"))"remind" else "wake");put("role","a");if(cited)put("source_id",unrelated.turnId)
                    put("revision",if(cited)unrelated.version else 0L);put("epoch",0);put("policy_version",1);put("not_before",10);put("expires_at",20);put("reason","测试");put("state",when(key){"daily:$prefix"->"running";"daily:failed:$prefix"->"failed";else->"queued"})
                })
            }
        }}
        for(prefix in listOf("forget","retract")){
            setup(prefix)
            if(prefix=="forget")CompanionRepository(f.store).forget("a",turn.source.turnId)
            else {val changes=SourceChanges(f.repo);changes.confirm(changes.preview("a",unrelated.turnId,"user","修订约定",false))}
            val states=f.repo.read{db->db.rawQuery("SELECT id,state FROM companion_opportunities WHERE role='a'",null).use{c->buildMap{while(c.moveToNext())put(c.getString(0),c.getString(1))}}}
            assertEquals("cancelled",states["daily:failed:$prefix"]);assertEquals("cancelled",states["daily:$prefix"]);assertEquals("queued",states["daily:manual:$prefix"])
            assertEquals(if(prefix=="forget")"queued"else"cancelled",states[prefix])
        }
    }
    @Test fun restorePreservesRealReadTimesAndSetsOnlyLocalWatermark()=runBlocking{
        val source=turn(body="带已读事实的原话")
        val previous=f.repo.sources("a").first()
        f.repo.tx{db->for((row,time) in listOf(previous to null,source to 12345L)){
            db.insertOrThrow("companion_receipts",null,ContentValues().apply{
                put("role","a");put("message_id",row.assistant!!.id);put("delivery","unknown");put("read_at",time)
            })
        }}
        val target=fixture();val role=roundTrip(target).single()
        val times=target.repo.read{db->db.rawQuery("SELECT read_at FROM companion_receipts WHERE role=? ORDER BY message_id",arrayOf(role)).use{c->buildList{while(c.moveToNext())add(if(c.isNull(0))null else c.getLong(0))}}}
        assertEquals(listOf(null,12345L),times)
        val messages=target.store.messagesFor(role);val watermark=target.store.preference(ChatUnread.KEY_PREFIX+role,"0").toLong()
        assertEquals(messages.maxOf{it.id},watermark);assertEquals(0,ChatUnread.count(ChatUnread.settled(messages,emptySet()),watermark))
    }
    @Test fun originalQuoteStaysOnScreenWhileModelUsesEditedTextOrOmitsWithdrawal()=runBlocking{
        val original=turn(body="原话：火车七点开").user
        val ledger=ChatLedger(f.store);val quote=ChatReplyQuote(original.id,true,"火车七点开")
        val reply=ledger.begin("a","提到旧行程","service",quote=quote)
        assertEquals(quote,ledger.context(reply.id).quote);assertTrue(ledger.finish(reply.id,1,"行"))
        val edits=SourceChanges(f.repo);edits.confirm(edits.preview("a",original.id,"user","火车九点开",false))
        val next=ledger.begin("a","复核","service",quote=quote)
        assertEquals("火车九点开",ledger.context(next.id).quote?.snippet)
        assertEquals("火车九点开",ledger.context(next.id).recentQuotes[reply.userMessageId]?.snippet)
        assertEquals(quote,ledger.all().single{it.id==reply.id}.replyQuote)
        edits.confirm(edits.preview("a",original.id,"user","",true))
        assertNull(ledger.context(next.id).quote);assertTrue(ledger.context(next.id).recentQuotes.isEmpty())
    }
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
    @Test fun manualTimesSurviveEditsAndReplanningWithAutomaticPlanningOff()=runBlocking {
        val at=java.time.LocalDate.now().atTime(23,30).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        var clock=at
        val core=CompanionRepository(f.store){clock}
        core.setPolicy("a",true,"test")
        f.store.savePreference(ContactSchedule.WAKE,"0")
        f.repo.tx{db->ContactSchedule.add(db,"a","remind",at+60000,"联系",ContactSchedule.allocate(db,"a"))}
        f.repo.tx{db->CompanionRepository.bump(db,"a")}
        assertEquals(1,core.queuedForRole("a").single().number)
        assertNull(core.reconcileWake())
    }
    @Test fun v26FullBackupWithoutContactColumnsRestoresOldLimitAndQuietHours():Unit=runBlocking{
        val target=fixture()
        val core=CompanionRepository(f.store)
        core.setPolicy("a",true,"test")
        val oldQuiet=QuietHours(true,1335,405)
        f.backup.export(null).use{export->
            val prefs=export.root["preferences"].asJsonObject
            listOf(ContactSchedule.CAP,ContactSchedule.WAKE,ContactSchedule.FOLLOW).forEach{prefs.remove(it)}
            prefs.addProperty(DailyPlanSettings.KEY,"0,600,5")
            prefs.addProperty(QuietHours.KEY,oldQuiet.encode())
            export.root["roles"].asJsonArray.forEach{v->
                val tables=v.asJsonObject["tables"].asJsonObject
                tables["companion_state"].asJsonArray.forEach{it.asJsonObject.remove("next_r")}
                tables["companion_opportunities"].asJsonArray.forEach{row->
                    for(name in listOf("kind","r_number","memory_id","local_minute","request_key","repeats"))row.asJsonObject.remove(name)
                }
            }
            val pack=pack(export)
            target.backup.commit(target.backup.preview(pack,"REPLACE"),true)
        }
        assertEquals("5",target.store.preference(ContactSchedule.CAP,""))
        assertEquals("0",target.store.preference(ContactSchedule.WAKE,""))
        assertEquals(oldQuiet.encode(),target.store.preference(QuietHours.KEY,""))
        assertTrue(CompanionRepository(target.store).queued().isEmpty())
    }
    @Test fun fullRestoreResumesOnlyFutureDefinitionsAndPreservesRSequence():Unit=runBlocking{
        val now=System.currentTimeMillis()
        val core=CompanionRepository(f.store){now}
        core.setPolicy("a",true,"test")
        f.repo.tx{db->
            ContactSchedule.add(db,"a","say",now-1000,"已经错过",ContactSchedule.allocate(db,"a"))
            ContactSchedule.add(db,"a","say",now+3600000,"准时见",ContactSchedule.allocate(db,"a"))
            ContactSchedule.add(db,"a","followup",now+600000,"临时追问")
        }
        val target=fixture()
        roundTrip(target,all=true)
        val role=target.store.friends().single{it.name=="合成甲"}.id
        val restored=CompanionRepository(target.store){now}
        assertEquals("awaiting_user_resume",restored.policy(role))
        assertTrue(restored.queuedForRole(role).isEmpty())
        restored.setPolicy(role,true,"test")
        val saved=restored.queuedForRole(role).single()
        assertEquals("准时见",saved.reason)
        assertEquals(2,saved.number)
        assertEquals(3,target.repo.tx{ContactSchedule.allocate(it,role)})
    }
    @Test fun dailyAgendaSurvivesBackupAsInactiveHistory()=runBlocking {
        val zone = java.time.ZoneId.systemDefault()
        val started = java.time.LocalDate.now(zone).plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        var now = started
        val core=CompanionRepository(f.store){now}
        core.setPolicy("a",true,"test")
        val q=QuietHours(false,1310,430)
        f.store.savePreference(QuietHours.KEY,q.encode())
        f.store.savePreference(ContactSchedule.CAP,"3")
        f.repo.tx{db->ContactSchedule.add(db,"a","remind",now+1800000,"昨天的话题",ContactSchedule.allocate(db,"a"))}
        val point=core.queued().single()
        for(all in listOf(false,true)){
            val target=fixture();roundTrip(target,all)
            val restored=CompanionRepository(target.store)
            assertTrue(restored.queued().isEmpty());assertNull(restored.reconcileWake())
            if(all)assertEquals("3",target.store.preference(ContactSchedule.CAP,""))
            if(all)assertEquals(q,QuietHours.decode(target.store.preference(QuietHours.KEY,"")))
        }
        now=point.notBefore
        val due=requireNotNull(core.claim(point.id,"test"))
        val text="刚想起你说的那首歌。\n\n我有点好奇后来怎么样了。"
        val sent = requireNotNull(core.conclude(due,"test",OpportunityDecision("send","接着昨天的话题",text),core.snapshot("a")){true})
        assertEquals(2,ChatBubbleSegments.forMessage(text,false).size)
        assertEquals(1,core.contactPace("a",now).streak)
        assertEquals(1,point.number)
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

    }

    private suspend fun seedArchivePreferences(role: String) {
        f.store.setPreference(LearningControls.key(role), """{"habit":{"pinned":true}}""")
        f.repo.tx { db ->
            db.execSQL("INSERT INTO memory_batches(id,friend_id,json,state) VALUES(?,?,'{}','COMMITTED')",
                arrayOf("batch-$role", role))
            db.execSQL("""INSERT INTO companion_opportunities(id,role,revision,epoch,policy_version,not_before,expires_at,reason,state)
                VALUES(?,?,1,0,0,0,1,'fixture','cancelled')""", arrayOf("opportunity-$role", role))
        }
        f.repo.tx { db ->
            db.execSQL("INSERT INTO memory_batches(id,friend_id,json,state) VALUES(?,?,'{}','PENDING')", arrayOf("pending-$role", role))
            MemoryVectorStore.put(db, role, "m-$role", "model", "stamp", doubleArrayOf(1.0))
        }
        f.store.setPreference("memory-dropped:pending-$role", "pending-$role")
        f.store.setPreference("memory-dropped:batch-$role", "dropped-$role")
        f.store.setPreference(ContactFailures.errorKey("opportunity-$role"), "error-$role")
    }

    private suspend fun assertArchivePreferences(role: String, present: Boolean) {
        val expected = mapOf(
            "memory-dropped:pending-$role" to "pending-$role",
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
        val bytes = StickerFixtures.stillGif
        assertTrue(Stickers.add(f.store, bytes.inputStream()))
        val shared = Stickers.list(f.store.readableDatabase).single()
        val snapshot = StickerSnapshot(shared.hash, "同一张表情", shared.origin)
        val turns = listOf("a", "b").associateWith { role -> ChatLedger(f.store).all().first { it.friendId == role }.id }
        for ((role, turn) in turns) {
            f.store.setPreference(ReplyDelay.WAIT_PREFIX + role, turn)
            f.store.setPreference(ReplyDelay.BATCH_PREFIX + turn, "local-$role")
            val message = f.store.messagesFor(role).first { it.mine }
            f.repo.tx { db -> Stickers.attach(db, role, message.id, snapshot) }
        }
        val (archive, preview) = previewOverwrite(records = true)
        archive.commit(preview, confirmOverwrite = true)
        assertEquals("", f.store.preference(ReplyDelay.WAIT_PREFIX + "a", ""))
        assertEquals("", f.store.preference(ReplyDelay.BATCH_PREFIX + turns.getValue("a"), ""))
        assertEquals(turns.getValue("b"), f.store.preference(ReplyDelay.WAIT_PREFIX + "b", ""))
        assertEquals("local-b", f.store.preference(ReplyDelay.BATCH_PREFIX + turns.getValue("b"), ""))
        val restored = f.store.messagesFor("a")
        val watermark = f.store.preference(ChatUnread.KEY_PREFIX + "a", "").toLong()
        assertEquals(ChatUnread.latest(restored), watermark)
        assertEquals(0, ChatUnread.count(restored, watermark))
        assertEquals("17", f.store.preference(ChatUnread.KEY_PREFIX + "b", ""))
        f.store.setPreference(ChatUnread.KEY_PREFIX + "a", (watermark + 1).toString())
        f.repo.tx { db -> ChatUnread.markRestored(db, "a") }
        assertEquals((watermark + 1).toString(), f.store.preference(ChatUnread.KEY_PREFIX + "a", ""))
        f.repo.read { db ->
            assertTrue(MemoryVectorStore.fingerprints(db, "a", "model").isEmpty())
            assertEquals(setOf("m-b"), MemoryVectorStore.fingerprints(db, "b", "model").keys)
        }
        assertTrue(restored.none { it.sticker != null })
        assertEquals(shared.hash, f.store.messagesFor("b").first { it.mine }.sticker?.hash)
        assertEquals(listOf(shared), Stickers.list(f.store.readableDatabase))
        assertArrayEquals(bytes, Stickers.file(f.store, shared.hash).readBytes())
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
        assertEquals("dropped-a", f.store.preference("memory-dropped:batch-a", "absent"))
        assertEquals("absent", f.store.preference("memory-dropped:pending-a", "absent"))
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
        f.repo.read { db ->
            assertEquals(setOf("m-a"), MemoryVectorStore.fingerprints(db, "a", "model").keys)
        }
        // Retrying the same preview must still find the old batch and opportunity by role.
        archive.commit(preview, confirmOverwrite = true)
        f.repo.read { db ->
            assertTrue(MemoryVectorStore.fingerprints(db, "a", "model").isEmpty())
            assertEquals(setOf("m-b"), MemoryVectorStore.fingerprints(db, "b", "model").keys)
        }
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
    @Test fun unrelatedChangesLeaveSingleRolePreviewsValidAndContentChangesAreRejected()=runBlocking{
        val p=pack(f.backup.export("a"));val plan=f.backup.preview(p,"ADD");f.store.setPreference("nickname","新昵称");turn("b","预览期间收到的其他角色原话");assertEquals(1,f.backup.commit(plan).size)
        val replace=f.backup.preview(p,"REPLACE","a");turn("b","其他角色的新消息");assertEquals(listOf("a"),f.backup.commit(replace,true))
        val stale=f.backup.preview(p,"REPLACE","a");turn("a","目标角色的新消息");assertTrue(runCatching{f.backup.commit(stale,true)}.isFailure)
        val next=f.backup.preview(p,"ADD");p.roles[0].asJsonObject["character"].asJsonObject.addProperty("name","外部原包变化")
        assertNotEquals("外部原包变化",next.pack.roles[0].asJsonObject["character"].asJsonObject["name"].asString)
        next.pack.roles[0].asJsonObject["character"].asJsonObject.addProperty("name","篡改预览副本");assertTrue(runCatching{f.backup.commit(next)}.isFailure)
    }
    @Test fun replaceClearsOnlyTargetVoiceAndStartsAtTheRestoredWatermark()=runBlocking{
        val turn=turn()
        val voice=BreezeVoiceAccount(context)
        val prefs=context.getSharedPreferences("breezeblue-roles",android.content.Context.MODE_PRIVATE)
        val target="replace-target"
        f.store.add(listOf(Friend(target,"旧角色","测试")),false)
        voice.enable(target,true)
        prefs.edit().putString("voice:old:$target","fixture").putString("blocked:old:$target","fixture").apply()
        try{
            val plan=f.backup.preview(pack(f.backup.export("a")),"REPLACE",target)
            f.backup.commit(plan,true)
            assertFalse(voice.enabled(target));assertFalse(prefs.contains("voice:old:$target"));assertFalse(prefs.contains("blocked:old:$target"))
            assertTrue(f.store.messagesFor(target).any{it.text==turn.user.text})
            assertEquals(f.store.messagesFor(target).maxOf{it.id}.toString(),f.store.preference(ChatUnread.KEY_PREFIX+target,""))
        }finally{voice.clearRole(target)}
    }
    @Test fun streamedOverwriteDiscardsOnlyReplacedVectorRows() = runBlocking {
        fun seed() {
            for (role in listOf("a", "b")) {
                MemoryVectorStore.put(f.store.writableDatabase, role, "cached", "model", "stamp", doubleArrayOf(1.0))
            }
        }
        fun keys(role: String) = MemoryVectorStore.fingerprints(f.store.readableDatabase, role, "model").keys
        seed()
        f.backup.export("a").use { snapshot ->
            pack(snapshot).use { compressed ->
                f.backup.commit(f.backup.preview(compressed, "REPLACE", "a"), true)
            }
        }
        assertTrue(keys("a").isEmpty())
        assertEquals(setOf("cached"), keys("b"))
        seed()
        f.backup.export().use { snapshot ->
            pack(snapshot).use { compressed ->
                val imported = f.backup.commit(f.backup.preview(compressed, "REPLACE"), true)
                assertEquals(2, imported.size)
                assertTrue(imported.all { keys(it).isEmpty() })
            }
        }
        assertTrue(keys("a").isEmpty() && keys("b").isEmpty())
    }

    @Test fun unknownPreferenceStillBlocksExportWithOversizedCache()=runBlocking{
        f.store.setPreference("relationship-cache:a","x".repeat(3*1024*1024))
        f.store.setPreference("unclassified-setting","value")
        assertTrue(runCatching{f.backup.export()}.exceptionOrNull()?.message.orEmpty().contains("尚未分类"))
    }
    @Test fun fullReplaceKeepsEpochWhenSqliteRejectsPublication()=runBlocking {
        val plan=f.backup.preview(pack(f.backup.export(null,false)),"REPLACE")
        val friends=f.store.friends()
        val generation=f.store.preference(f.vault.generationKey,"")
        val epoch=AppMutationGate.epoch()
        f.store.writableDatabase.execSQL("""CREATE TRIGGER reject_generation BEFORE INSERT ON preferences
            WHEN NEW.key='${f.vault.generationKey}' BEGIN SELECT RAISE(ABORT,'reject publication'); END""")
        val failure=runCatching{f.backup.commit(plan,true)}.exceptionOrNull()
        assertTrue(failure.toString(),failure is android.database.sqlite.SQLiteConstraintException)
        assertEquals(epoch,AppMutationGate.epoch())
        assertEquals(friends,f.store.friends())
        assertEquals(generation,f.store.preference(f.vault.generationKey,""))
    }
    @Test fun fullReplacePublishesEpochAndFinishesVaultAfterStickerCleanupFails()=runBlocking {
        val plan=f.backup.preview(pack(f.backup.export(null,false)),"REPLACE")
        val db=f.store.writableDatabase
        db.execSQL("INSERT INTO sticker_assets VALUES(?,?,?,?,?,?)",arrayOf<Any>("0".repeat(64),"image/png",1,1,1,1))
        db.execSQL("""CREATE TRIGGER reject_collection BEFORE DELETE ON sticker_assets
            BEGIN SELECT RAISE(ABORT,'reject collection'); END""")
        val epoch=AppMutationGate.epoch()
        val version=ModelVaultCache.version(f.name)
        val roles=f.backup.commit(plan,true)
        assertEquals(epoch+1,AppMutationGate.epoch())
        assertEquals(roles.toSet(),f.store.friends().map{it.id}.toSet())
        assertTrue(roles.none{it=="a" || it=="b"})
        assertTrue(ModelVaultCache.version(f.name)>version)
        assertEquals(1,db.rawQuery("SELECT count(*) FROM sticker_assets",null).use{it.moveToFirst();it.getInt(0)})
    }

    @Test fun phaseTwoCopiesEventsWithRemappedProofAndPortableCorrection():Unit=runBlocking {
        val turn=ChatLedger(f.store).begin("a","合成原话进入内心世界","test")
        val core=CompanionRepository(f.store)
        val ref=core.sourceFor(turn);assertTrue(ChatLedger(f.store).finish(turn.id,1,"合成回复"))
        val at=System.currentTimeMillis()
        fun event(id:String,slot:Int,text:String)=InnerEvent(id,"one",slot,"thought","care","create",null,null,"model",null,text,at,at,
            listOf(InnerEvidence(ref,RelationshipBackup.hash("合成原话进入内心世界"))))
        f.repo.tx{db->
            InnerEvents.insert(db,"a",event("open",1,"先记下的念头"))
            InnerEvents.insert(db,"a",event("private",2,"只属于私下的那一句念头"))
            InnerEvents.insert(db,"a",event("mood",0,"平静下来").copy(kind="atmosphere",topic=null,op="set",tone=null))
        }
        assertTrue(core.editInner("a","private","correct"))
        for(all in listOf(false,true)){
            val target=fixture()
            f.backup.export(if(all)null else "a").use{assertFalse(it.root.toString().contains("只属于私下的那一句念头"))}
            roundTrip(target,all)
            val role=target.store.friends().first{it.name=="合成甲"}.id
            val state=CompanionRepository(target.store).innerWorld(role)
            assertEquals("平静下来",state.atmosphere?.line);assertNull(state.atmosphere?.tone)
            assertEquals("先记下的念头",state.thoughts.single().line);assertNotEquals("open",state.thoughts.single().id)
            assertEquals(role,state.thoughts.single().evidence.single().ref.characterId)
            assertEquals("合成原话进入内心世界",target.store.message(state.thoughts.single().evidence.single().ref.turnId)?.text)
            target.repo.read{db->assertEquals(1,android.database.DatabaseUtils.longForQuery(db,"SELECT count(*) FROM inner_events WHERE role=? AND op='correct'",arrayOf(role)).toInt())}
        }
    }

    @Test fun fullBackupRoundTripsRoleCardAndDropsDerivedResearchPrefs():Unit=runBlocking {
        val card=RoleCard("住在海边的编辑",listOf("慢热","读书"),"喜欢雨天整理旧稿")
        f.store.setPreference(RoleCardStore.key("a"),RoleCardStore.encode(card))
        f.store.setPreference(ResearchJournal.PREFIX+"derived-task","opaque-progress")
        f.store.setPreference(ResearchDelivery.PREFIX+"derived-task","opaque-layout")
        f.backup.export(null).use { export ->
            val rootPrefs=export.root["preferences"].asJsonObject
            assertFalse(rootPrefs.has(ResearchJournal.PREFIX+"derived-task"))
            assertFalse(rootPrefs.has(ResearchDelivery.PREFIX+"derived-task"))
            val rolePrefs=export.root["roles"].asJsonArray.map{it.asJsonObject}.single{it["character"].asJsonObject["id"].asString=="a"}["preferences"].asJsonObject
            assertEquals(RoleCardStore.encode(card),rolePrefs[RoleCardStore.key("a")]?.asString)
            assertFalse(rolePrefs.has(ResearchJournal.PREFIX+"derived-task"))
            assertFalse(rolePrefs.has(ResearchDelivery.PREFIX+"derived-task"))
        }
        val target=fixture()
        roundTrip(target,true)
        val restored=target.store.friends().mapNotNull { fr ->
            val raw=target.store.preference(RoleCardStore.key(fr.id),"")
            if(raw.isNotEmpty()) RoleCardStore.decode(raw) else null
        }.single()
        assertEquals(card,restored)
        assertEquals(0,target.repo.read{db->db.rawQuery("SELECT count(*) FROM preferences WHERE key LIKE 'research-progress:%' OR key LIKE 'research-layout:%'",null).use{it.moveToFirst();it.getInt(0)}})
    }
}
