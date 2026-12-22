package app.lianxu.independent

import com.google.gson.*
import org.junit.Test
import org.junit.Assert.*
import java.io.*
import java.util.zip.*

class BackupArchiveTest {
    private fun root()=JsonParser.parseString("""{"scope":"all","roles":[],"preferences":{},"models":[],"selections":{},"includesKeys":false}""").asJsonObject
    private fun bytes(r:JsonObject=root(),files:Map<String,ByteArray> = emptyMap())=ByteArrayOutputStream().also{BackupArchive.write(r,files,it)}.toByteArray()
    @Test fun everyRoleDropsOnlyRetiredHistoryInAnOldFullBackup() {
        val full=root()
        listOf("甲","乙").forEach { name ->
            val tables=JsonParser.parseString("""{"messages":[{"body":"$name"}],"memory_history":[{}],"message_history":[{}]}""")
            full["roles"].asJsonArray.add(JsonObject().apply { add("tables",tables);add("preferences",JsonObject()) })
        }
        BackupArchive.read(bytes(full).inputStream()).use { result ->
            val roles=result.root["roles"].asJsonArray
            assertEquals(2,roles.size())
            roles.forEachIndexed { index,role ->
                val kept=role.asJsonObject["tables"].asJsonObject
                assertEquals(setOf("messages"),kept.keySet())
                assertEquals(listOf("甲","乙")[index],kept["messages"].asJsonArray.single().asJsonObject["body"].asString)
            }
        }
    }
    @Test fun qualitativeArchiveHasVersionThreeAndRequiresTheWholeEvidenceLedger(){
        val full=root()
        val tables=JsonObject().apply{for(key in listOf("inner_events","inner_evidence","inner_legacy"))add(key,JsonArray())}
        full.getAsJsonArray("roles").add(JsonObject().apply{add("tables",tables);add("preferences",JsonObject())})
        val packed=bytes(full)
        ZipInputStream(packed.inputStream()).use{zip->
            assertEquals("manifest.json",zip.nextEntry.name)
            assertEquals(3,JsonParser.parseReader(zip.reader()).asJsonObject["version"].asInt)
        }
        BackupArchive.read(packed.inputStream()).use{assertTrue(it.roles.single().asJsonObject["tables"].asJsonObject.has("inner_evidence"))}
        tables.remove("inner_evidence")
        assertTrue(runCatching{BackupArchive.read(bytes(full).inputStream()).close()}.isFailure)
    }
    private fun oldTablesArchive(rows: String, hash: String? = null): ByteArray {
        val json = """{"scope":"all","roles":[{"tables":{"companion_uses":[$rows],"memory_history":[$rows],"message_history":[$rows],"messages":[{"body":"保留"}]},"preferences":{}}],"models":[],"selections":{},"preferences":{},"includesKeys":false}""".toByteArray()
        val digest = hash ?: RoleArchive.hash(json)
        val manifest = """{"format":"lianxu-backup","version":2,"files":[{"path":"backup.json","size":${json.size},"sha256":"$digest"}]}"""
        return ByteArrayOutputStream().also { output -> ZipOutputStream(output).use { zip ->
            for ((name, data) in listOf("manifest.json" to manifest.toByteArray(), "backup.json" to json)) {
                zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
            }
        } }.toByteArray()
    }
    @Test fun obsoleteRowsAreConsumedUnderTheirOriginalChecksum() {
        val rows = (1..20000).joinToString(",") { """{"source_id":$it,"extra":["old",{"version":1}]}""" }
        BackupArchive.read(oldTablesArchive(rows).inputStream()).use {
            val tables = it.roles.single().asJsonObject["tables"].asJsonObject
            assertEquals(setOf("messages","companion_uses"),tables.keySet())
            assertTrue(tables["companion_uses"].asJsonArray.isEmpty)
            assertEquals("保留",tables["messages"].asJsonArray.single().asJsonObject["body"].asString)
        }
        assertTrue(runCatching { BackupArchive.read(oldTablesArchive(rows, "0".repeat(64)).inputStream()).use {} }.isFailure)
    }
    @Test fun discardedRowsStillRequireUniqueKeysValidSyntaxAndBoundedDepth() {
        for (bad in listOf("""{"outer":{"n":1,"n":2}}""","""{"a":[1,]}""","[".repeat(32)+"1"+"]".repeat(32))) {
            assertTrue(runCatching { BackupArchive.read(oldTablesArchive(bad).inputStream()).use {} }.isFailure)
        }
        val other = """{"tables":{"companion_uses":[{"n":1}]},"roles":[{"other":{"companion_uses":[1]}}]}"""
        val parsed = RoleArchive.parseStream(other.byteInputStream(),backupTables=true)
        assertEquals(1,parsed["tables"].asJsonObject["companion_uses"].asJsonArray.size())
        assertEquals(1,parsed["roles"].asJsonArray.single().asJsonObject["other"].asJsonObject["companion_uses"].asJsonArray.size())
    }
    @Test fun cancelledOrFailedExportRemovesItsPartialSnapshot() {
        val parent = java.nio.file.Files.createTempDirectory("backup-export-test").toFile()
        val work = File(parent, "lianxu-backup-work")
        try {
            for (failure in listOf(IOException("storage full"), java.util.concurrent.CancellationException())) {
                val result = runCatching {
                    BackupArchive.snapshot(root(), emptyMap(), parent) {
                        if (work.walkTopDown().any { it.name == "archive.zip" && it.length() > 0 }) throw failure
                    }.use { }
                }
                assertSame(failure, result.exceptionOrNull())
                assertTrue(work.listFiles()!!.isEmpty())
            }
        } finally {
            work.delete()
            parent.delete()
        }
    }

    @Test fun manifestHashesAndAssetBytesRoundTrip(){val data=byteArrayOf(0,1,2,3);val p=BackupArchive.read(bytes(files=mapOf("assets/0.bin" to data)).inputStream());assertArrayEquals(data,p.files.getValue("assets/0.bin"));assertTrue(p.all);assertFalse(p.includesKeys)}
    @Test fun pathTraversalAndUnknownEntriesRejected(){for(name in listOf("../backup.json","/backup.json","C:\\backup.json","assets/../../x","unknown.bin")){val out=ByteArrayOutputStream();ZipOutputStream(out).use{z->z.putNextEntry(ZipEntry(name));z.write(byteArrayOf(1));z.closeEntry()};assertTrue(runCatching{BackupArchive.read(out.toByteArray().inputStream())}.isFailure)}}
    @Test fun changedArchiveContentFailsHash(){val input=ZipInputStream(bytes().inputStream());val entries=linkedMapOf<String,ByteArray>();input.use{z->while(true){val e=z.nextEntry?:break;entries[e.name]=z.readBytes()}};entries["backup.json"]=root().apply{addProperty("scope","role")}.toString().toByteArray();val out=ByteArrayOutputStream();ZipOutputStream(out).use{z->entries.forEach{(name,data)->z.putNextEntry(ZipEntry(name));z.write(data);z.closeEntry()}};assertTrue(runCatching{BackupArchive.read(out.toByteArray().inputStream())}.isFailure)}
    @Test fun truncatedAndDuplicateJsonRejected(){assertTrue(runCatching{BackupArchive.read(byteArrayOf(1,2,3).inputStream())}.isFailure);assertTrue(runCatching{RoleArchive.parse("""{"scope":"all","scope":"role"}""".toByteArray())}.isFailure)}
    @Test fun boundedReaderFailsBeforeUnlimitedGrowth(){assertTrue(runCatching{BackupArchive.bounded(ByteArray(1025).inputStream(),1024)}.isFailure)}
    @Test fun trailingInputIsRejectedByZipStructureWithoutAnArchiveTotalLimit(){
        val stream=SequenceInputStream(bytes().inputStream(),ByteArray(100).inputStream())
        val failure=runCatching{BackupArchive.read(stream)}.exceptionOrNull()
        assertNotNull(failure);assertTrue(failure!!.message.orEmpty().contains("ZIP结尾"))
    }
    @Test fun exaggeratedCentralSizeFailsBeforeInflation(){
        val forged=bytes()
        val central=(0..forged.size-46).first{forged[it]==0x50.toByte() && forged[it+1]==0x4b.toByte() && forged[it+2]==1.toByte() && forged[it+3]==2.toByte()}
        java.nio.ByteBuffer.wrap(forged).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(central+24,64*1024*1024)
        val failure=runCatching{BackupArchive.read(forged.inputStream())}.exceptionOrNull()
        assertTrue(failure.toString(),failure?.message.orEmpty().contains("膨胀"))
    }
    @Test fun writerRejectsReservedAndNoncanonicalAssetPathsBeforeWriting(){
        for(name in listOf("backup.json","manifest.json","assets/../0.bin","assets\\0.bin","assets/a.bin")){
            val out=ByteArrayOutputStream();assertTrue(runCatching{BackupArchive.write(root(),mapOf(name to byteArrayOf(1)),out)}.isFailure);assertEquals(0,out.size())}
    }
    @Test fun writerAndReaderStreamAboveOldTotalWithoutMaterializingResources(){
        var largestRead=0
        val files=object:BackupAssets(){
            override val names=(0..2).map{"assets/$it.bin"}.toSet()
            override fun length(name:String)=48_000_000L
            override fun get(key:String):ByteArray?=error("whole-resource materialization is forbidden")
            override fun open(name:String)=object:InputStream(){var left=length(name)
                override fun read():Int=if(left-->0)0 else -1
                override fun read(b:ByteArray,off:Int,len:Int):Int{if(len==0)return 0;if(left<=0)return -1;largestRead=maxOf(largestRead,len);val n=minOf(left,len.toLong()).toInt();b.fill(0,off,off+n);left-=n;return n}
            }
            override fun close()=Unit
        }
        val out=ByteArrayOutputStream();BackupArchive.write(root(),files,out)
        BackupArchive.read(out.toByteArray().inputStream()).use{pack->assertTrue(pack.files is ZipBackupAssets);assertEquals(144_000_000L,BackupAssetIO.total(pack.files));assertEquals(3,pack.files.size)}
        assertTrue(largestRead<=BackupAssetIO.BUFFER)
    }
    @Test fun dailyPlanSettingInFullArchiveKeepsItsEncoding(){
        val plan=DailyPlanSettings(false,22*60+15,3)
        val settings=root().apply { getAsJsonObject("preferences").addProperty(DailyPlanSettings.KEY,plan.encode()) }
        BackupArchive.read(bytes(settings).inputStream()).use {
            assertTrue(it.all)
            assertEquals(plan,DailyPlanSettings.decode(it.root.getAsJsonObject("preferences")[DailyPlanSettings.KEY].asString))
        }
    }
    @Test fun largeMetadataAndAvatarRoundTrip(){
        val r=root()
        val payload="x".repeat(1024*1024)
        repeat(10){r["preferences"].asJsonObject.addProperty("synthetic-$it",payload)}
        r["preferences"].asJsonObject.addProperty(UserAvatarData.KEY,UserAvatarData.encode(ByteArray(UserAvatarData.MAX_BYTES)))
        BackupArchive.read(bytes(r).inputStream()).use{assertEquals(r,it.root)}
    }
    @Test fun legacyRulesRemainStrictAndValidLegacyStillReads(){
        val r=JsonParser.parseString("""{"scope":"role","character":{"id":"synthetic","name":"林澈","bio":"虚构成年人","prompt":"测试","tone":0},"prompts":{},"records":{}}""").asJsonObject
        val original=ByteArrayOutputStream().also{RoleArchive.write(r,it)}.toByteArray()
        assertEquals("林澈",BackupArchive.read(original.inputStream()).legacy!!.name)
        val entries=linkedMapOf<String,ByteArray>();ZipInputStream(original.inputStream()).use{z->while(true){val e=z.nextEntry?:break;entries[e.name]=z.readBytes()}}
        val manifest=RoleArchive.parse(entries.getValue("manifest.json"));manifest.addProperty("extra","not-supported");entries["manifest.json"]=manifest.toString().toByteArray()
        val bad=ByteArrayOutputStream();ZipOutputStream(bad).use{z->entries.forEach{(name,data)->z.putNextEntry(ZipEntry(name));z.write(data);z.closeEntry()}}
        assertTrue(runCatching{BackupArchive.read(bad.toByteArray().inputStream())}.isFailure)
    }
    @Test fun remappingChangesOnlyReferencesNeverUserText(){val value=JsonParser.parseString("""{"id":"memory","character":"old","conversation":"old","text":"old memory 7","evidence":[{"character":"old","turn":7,"quote":"old memory 7"}],"source":{"request":"turn","user_id":7,"assistant_id":8},"associationVersions":{"memory":1},"resultVersions":{"memory":2}}""");val r=BackupRemapper("old","new",mapOf("memory" to "m2","turn" to "t2"),mapOf(7L to 70L,8L to 80L)).json(value).asJsonObject
        assertEquals("m2",r["id"].asString);assertEquals("new",r["conversation"].asString);assertEquals("old memory 7",r["text"].asString);assertEquals(70L,r["evidence"].asJsonArray[0].asJsonObject["turn"].asLong);assertEquals("t2",r["source"].asJsonObject["request"].asString);assertTrue(r["associationVersions"].asJsonObject.has("m2"));assertEquals(2,r["resultVersions"].asJsonObject["m2"].asInt)}
}
