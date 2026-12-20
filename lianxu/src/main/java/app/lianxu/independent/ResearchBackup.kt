package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.util.UUID
import org.json.JSONObject

/** A v2 role attachment lets older readers keep the receipt even while remapping their message IDs. */
internal object ResearchBackup {
    private const val MIME="application/vnd.lianxu.research-receipt+json"
    fun matches(asset:JsonObject)=asset["mime"].asString==MIME && asset["path"].asString.startsWith("attachments/research-receipts/")
    private fun fingerprint(row:JsonObject)=stableDigest(listOf("mine","created","body").joinToString("|"){row[it].asString})
    fun export(db:SQLiteDatabase,role:String,tables:JsonObject,assets:JsonArray,files:MutableMap<String,BackupAssetSource>) {
        val hasReceipts=db.rawQuery("SELECT 1 FROM research_tasks WHERE friend_id=? AND message_id IS NOT NULL LIMIT 1",arrayOf(role)).use{it.moveToFirst()}
        if(!hasReceipts) return
        val messages=tables["messages"].asJsonArray.map{it.asJsonObject}.associateBy{it["id"].asLong}
        val twins=messages.values.groupBy(::fingerprint)
        val ordinal=twins.values.flatMap { group->group.sortedBy{it["id"].asLong}.mapIndexed{index,row->row["id"].asLong to index} }.toMap()
        db.rawQuery("""SELECT id,source_id,message_id,revision,attempt,state,steps,evidence,backend,question,followed
            FROM research_tasks WHERE friend_id=? AND message_id IS NOT NULL""",arrayOf(role)).use { c ->
            while(c.moveToNext()){
                val origin=messages[c.getLong(1)] ?: continue
                val result=messages[c.getLong(2)] ?: continue
                val raw=JSONObject().put("origin",fingerprint(origin)).put("result",fingerprint(result))
                    .put("originIndex",ordinal.getValue(c.getLong(1))).put("resultIndex",ordinal.getValue(c.getLong(2)))
                    .put("revision",c.getLong(3)).put("attempt",c.getInt(4))
                    .put("state",if(c.getString(5) in setOf("tool_offline","offline")) "failed" else c.getString(5))
                    .apply { if(c.getString(5) in setOf("tool_offline","offline")) put("failureKind",c.getString(5)) }
                    .put("steps",c.getInt(6)).put("evidence",c.getString(7)).put("backend",c.getString(8))
                    .put("question",c.getString(9)).put("followed",c.getInt(10)!=0).toString().toByteArray()
                val entry="assets/"+files.size+".bin"
                files[entry]=BackupAssetSource(raw.size.toLong()){raw.inputStream()}
                assets.add(JsonObject().apply {
                    addProperty("path","attachments/research-receipts/"+c.getString(0)+".json")
                    addProperty("mime",MIME);addProperty("kind","attachment");addProperty("entry",entry)
                })
            }
        }
    }
    fun restore(db:SQLiteDatabase,role:String,tables:JsonObject,assets:JsonArray,files:Map<String,ByteArray>,mapped:Map<Long,Long>,turns:Map<String,String>){
        val receipts=assets.map{it.asJsonObject}.filter(::matches)
        if(receipts.isEmpty())return
        val byHash=tables["messages"].asJsonArray.map{it.asJsonObject}.sortedBy{it["id"].asLong}.groupBy(::fingerprint)
        val byOrigin=tables["chat_turns"].asJsonArray.map{it.asJsonObject}.associateBy{it["user_message_id"].asLong}
        for(asset in receipts){
            val entry=asset["entry"].asString
            require(BackupAssetIO.length(files,entry) in 1..100_000)
            val p=BackupAssetIO.open(files,entry).bufferedReader().use{JSONObject(it.readText())}
            fun message(key:String):JsonObject? {
                val rows=byHash[p.getString(key)] ?: return null
                return if(p.has(key+"Index")) rows.getOrNull(p.getInt(key+"Index")) else rows.singleOrNull()
            }
            val origin=message("origin") ?: continue
            val result=message("result") ?: continue
            val turn=byOrigin[origin["id"].asLong] ?: continue
            require(origin["mine"].asInt==1 && result["mine"].asInt==0 && result["id"].asLong>origin["id"].asLong)
            val state=if(p.has("failureKind")) p.getString("failureKind").also { require(p.getString("state")=="failed" && it in setOf("tool_offline","offline")) } else p.getString("state");val question=p.getString("question");val backend=p.getString("backend")
            require(state in setOf("done","failed","cancelled","tool_offline","offline") && p.getInt("attempt")>0 && p.getInt("steps") in 0..4 && question.length in 1..480 && backend.length in 1..80)
            ResearchEvidence.decode(p.getString("evidence"))
            db.execSQL("""INSERT INTO research_tasks(id,friend_id,turn_id,source_id,revision,attempt,backend,question,stamp,state,
                steps,followed,evidence,answer,message_id,updated,notified) VALUES(?,?,?,?,?,?,?,?,'',?,?,?,?,?,?,?,1)""",
                arrayOf<Any>(UUID.randomUUID().toString(),role,turns.getValue(turn["id"].asString),mapped.getValue(origin["id"].asLong),
                    p.getLong("revision"),p.getInt("attempt"),backend,question,state,p.getInt("steps"),if(p.optBoolean("followed")) 1 else 0,p.getString("evidence"),
                    result["body"].asString,mapped.getValue(result["id"].asLong),result["created"].asLong))
        }
    }
}
