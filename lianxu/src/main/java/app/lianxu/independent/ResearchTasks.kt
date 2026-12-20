package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class ResearchEvidence(val title: String, val url: String, val excerpt: String) {
    init {
        require(title.isNotBlank() && title.length <= 160 && excerpt.isNotBlank() && excerpt.length <= 1200)
        require(url.length <= 2048 && runCatching { java.net.URI(url).let { it.scheme == "https" && !it.host.isNullOrEmpty() && it.userInfo == null } }.getOrDefault(false))
    }
    fun json() = JSONObject().put("title",title).put("url",url).put("excerpt",excerpt)
    companion object {
        fun decode(raw: String): List<ResearchEvidence> {
            val array = JSONArray(raw)
            require(array.length() <= 3)
            return (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                ResearchEvidence(item.getString("title"),item.getString("url"),item.getString("excerpt"))
            }
        }
    }
}
internal data class ResearchTask(val id:String,val role:String,val turn:String,val source:Long,val revision:Long,
    val attempt:Int,val backend:String,val question:String,val stamp:String,val state:String,val steps:Int,
    val followed:Boolean,val evidence:String,val answer:String,val message:Long,val updated:Long) {
    val failed get() = state in setOf("failed","tool_offline","offline")
    val running get() = state in setOf("queued","working","ready")
}
internal class ResearchTasks(val store:Store) {
    private val repo = ProcessingRepository(store)
    companion object {
        fun schema(db:SQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS research_tasks(
                id TEXT PRIMARY KEY,friend_id TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,
                turn_id TEXT NOT NULL REFERENCES chat_turns(id) ON DELETE CASCADE,source_id INTEGER NOT NULL,
                revision INTEGER NOT NULL,attempt INTEGER NOT NULL,backend TEXT NOT NULL,question TEXT NOT NULL,
                stamp TEXT NOT NULL,state TEXT NOT NULL,steps INTEGER NOT NULL DEFAULT 0,followed INTEGER NOT NULL DEFAULT 0,
                evidence TEXT NOT NULL DEFAULT '[]',answer TEXT NOT NULL DEFAULT '',message_id INTEGER UNIQUE,
                updated INTEGER NOT NULL,owner TEXT NOT NULL DEFAULT '',notified INTEGER NOT NULL DEFAULT 0,
                UNIQUE(turn_id,attempt))""")
            db.execSQL("CREATE INDEX IF NOT EXISTS research_role ON research_tasks(friend_id,message_id)")
            db.execSQL("CREATE TABLE IF NOT EXISTS research_disabled(backend TEXT PRIMARY KEY)")
        }
        private fun tasks(db:SQLiteDatabase, where:String, vararg args:String) =
            db.rawQuery("""SELECT id,friend_id,turn_id,source_id,revision,attempt,backend,question,stamp,state,steps,
                followed,evidence,answer,COALESCE(message_id,0),updated FROM research_tasks WHERE $where ORDER BY updated,rowid""",args).use { c ->
                buildList { while(c.moveToNext()) add(ResearchTask(c.getString(0),c.getString(1),c.getString(2),
                    c.getLong(3),c.getLong(4),c.getInt(5),c.getString(6),c.getString(7),c.getString(8),
                    c.getString(9),c.getInt(10),c.getInt(11)!=0,c.getString(12),c.getString(13),c.getLong(14),c.getLong(15))) }
            }
        fun enabled(db:SQLiteDatabase, backend:String) = !exists(db,"SELECT 1 FROM research_disabled WHERE backend=?",backend)
        private fun exists(db:SQLiteDatabase, sql:String,vararg args:String) = db.rawQuery(sql,args).use { it.moveToFirst() }
        private const val VALID_SOURCE = """FROM research_tasks r
            JOIN chat_turns t ON t.id=r.turn_id AND t.friend_id=r.friend_id AND t.source_revision=r.revision
            JOIN messages m ON m.id=t.user_message_id AND m.id=r.source_id AND m.friend_id=r.friend_id AND m.mine=1
            LEFT JOIN message_state u ON u.message_id=t.user_message_id LEFT JOIN message_state a ON a.message_id=t.assistant_message_id
            WHERE r.id=? AND COALESCE(u.deleted,0)=0 AND COALESCE(a.deleted,0)=0
            AND NOT EXISTS(SELECT 1 FROM memory_retired f WHERE f.friend_id=r.friend_id AND f.source_user_id=r.source_id AND f.source_version=r.revision)
            AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=r.friend_id AND b.source_id=r.source_id)"""
        private const val ACTIVE_SOURCE = VALID_SOURCE + """ AND r.state='working'
            AND NOT EXISTS(SELECT 1 FROM research_disabled d WHERE d.backend=r.backend)"""
        private fun valid(db:SQLiteDatabase,t:ResearchTask) = exists(db,"SELECT 1 $VALID_SOURCE",t.id)
        fun history(db:SQLiteDatabase,role:String):List<Message> = db.rawQuery("""SELECT m.id,CASE WHEN r.state IN ('tool_offline','offline') THEN
            '上次查询「' || r.question || '」因工具或网络连不上而未完成。' || CASE WHEN r.state='tool_offline' THEN m.body ELSE '' END
            ELSE m.body END,m.created FROM research_tasks r
            JOIN messages m ON m.id=r.message_id JOIN chat_turns t ON t.id=r.turn_id AND t.source_revision=r.revision
            WHERE r.friend_id=? AND r.state IN ('done','tool_offline','offline') AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=r.friend_id AND b.source_id IN (m.id,r.source_id))
            AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.message_id IN(m.id,r.source_id,t.assistant_message_id) AND s.deleted=1)
            AND NOT EXISTS(SELECT 1 FROM memory_retired f WHERE f.friend_id=r.friend_id AND f.source_user_id=r.source_id AND f.source_version=r.revision)""",arrayOf(role)).use { c ->
            buildList { while(c.moveToNext()) add(Message(c.getLong(0),role,c.getString(1),false,c.getLong(2))) }
        }
    }
    fun active(id:String) = exists(store.readableDatabase, "SELECT 1 $ACTIVE_SOURCE", id)

    suspend fun markBrowser(id:String, oldStamp:String, newStamp:String, current:()->Boolean) = repo.tx { db ->
        current() && exists(db, "SELECT 1 $ACTIVE_SOURCE", id) &&
            db.update("research_tasks",ContentValues().apply { put("stamp",newStamp) },
                "id=? AND stamp=? AND state='working'",arrayOf(id,oldStamp)) == 1
    }

    suspend fun canSend(task:ResearchTask) = repo.read { db ->
        exists(db,"SELECT 1 $ACTIVE_SOURCE",task.id)
    }
    suspend fun originalQuestion(task:ResearchTask):String? = repo.read { db ->
        db.rawQuery("SELECT substr(m.body,1,2000) $ACTIVE_SOURCE",arrayOf(task.id)).use {
            if(it.moveToFirst()) it.getString(0).ifBlank { task.question } else null
        }
    }
    suspend fun list()=repo.read { tasks(it,"1") }
    suspend fun one(id:String)=repo.read { tasks(it,"id=?",id).singleOrNull() }
    suspend fun submit(turn:ChatTurn,question:String,backend:String,stamp:String,current:()->Boolean):String = repo.tx { db ->
        require(question.isNotBlank() && question.length<=480 && current() && enabled(db,backend))
        val revision=db.rawQuery("SELECT source_revision FROM chat_turns WHERE id=? AND friend_id=? AND attempt=? AND state='PENDING'",arrayOf(turn.id,turn.friendId,turn.attempt.toString())).use { check(it.moveToFirst());it.getLong(0) }
        val attempts=tasks(db,"turn_id=?",turn.id)
        attempts.firstOrNull{it.revision==revision}?.id ?: run {
            val attempt=(attempts.maxOfOrNull{it.attempt} ?: 0)+1
            val id=UUID.randomUUID().toString()
            db.execSQL("""INSERT INTO research_tasks(id,friend_id,turn_id,source_id,revision,attempt,backend,question,stamp,state,updated)
                VALUES(?,?,?,?,?,?,?,?,?,'queued',?)""",arrayOf<Any>(id,turn.friendId,turn.id,turn.userMessageId,revision,attempt,backend,question,stamp,System.currentTimeMillis()))
            id
        }
    }
    suspend fun retry(id:String,stamp:String):String? = repo.tx { db ->
        val t=tasks(db,"id=?",id).singleOrNull() ?: return@tx null
        if(!t.failed || t.steps>=4 || !enabled(db,t.backend) || !valid(db,t) ||
            exists(db,"SELECT 1 FROM research_tasks WHERE turn_id=? AND attempt>?",t.turn,t.attempt.toString()))return@tx null
        val next=UUID.randomUUID().toString()
        db.execSQL("""INSERT INTO research_tasks(id,friend_id,turn_id,source_id,revision,attempt,backend,question,stamp,state,steps,followed,evidence,updated)
            SELECT ?,friend_id,turn_id,source_id,revision,attempt+1,backend,question,?,'queued',steps,followed,
            CASE WHEN stamp=? THEN evidence ELSE '[]' END,? FROM research_tasks WHERE id=?""",
            arrayOf<Any>(next,stamp,stamp,System.currentTimeMillis(),id))
        next
    }
    suspend fun claim(id:String,owner:String)=repo.tx { db ->
        db.update("research_tasks",ContentValues().apply {put("state","working");put("owner",owner)},
            "id=? AND state='queued'",arrayOf(id))==1
    }
    suspend fun step(id:String, follow:Boolean=false)=repo.tx { db ->
        val t=tasks(db,"id=?",id).singleOrNull() ?: return@tx false
        if(t.state!="working" || !valid(db,t) || !enabled(db,t.backend) || t.steps>=4 || follow&&t.followed)return@tx false
        db.execSQL("UPDATE research_tasks SET steps=steps+1,followed=?,updated=? WHERE id=?",arrayOf<Any>(if(follow||t.followed)1 else 0,System.currentTimeMillis(),id))
        true
    }
    suspend fun saveEvidence(id:String,items:List<ResearchEvidence>,current:()->Boolean={true})=repo.tx { db ->
        val task=tasks(db,"id=?",id).singleOrNull() ?: return@tx false
        if(!current() || !valid(db,task) || !enabled(db,task.backend))return@tx false
        require(items.size in 1..3)
        db.update("research_tasks",ContentValues().apply{put("evidence",JSONArray(items.map{it.json()}).toString())},
            "id=? AND state='working'",arrayOf(id))==1
    }
    suspend fun finish(id:String,state:String,answer:String,evidence:List<ResearchEvidence> = emptyList(),current:()->Boolean={true})=repo.tx { db ->
        if(!current())return@tx false
        require(state in setOf("ready","failed","cancelled","tool_offline","offline") && evidence.size<=3)
        val predicate=if(state=="cancelled") "state IN ('queued','working','ready')" else "state='working'"
        db.update("research_tasks",ContentValues().apply {
            put("state",state);put("answer",answer.take(2000))
            if(state!="failed") put("evidence",JSONArray(evidence.map{it.json()}).toString())
            put("updated",System.currentTimeMillis())
        },"id=? AND $predicate",arrayOf(id))==1
    }
    suspend fun disable(backend:String,disabled:Boolean)=repo.tx { db ->
        if(disabled){
            db.execSQL("INSERT OR IGNORE INTO research_disabled VALUES(?)",arrayOf(backend))
            db.execSQL("UPDATE research_tasks SET state='cancelled',answer='已取消',evidence='[]',updated=? WHERE backend=? AND state IN ('queued','working','ready')",arrayOf<Any>(System.currentTimeMillis(),backend))
        }else db.delete("research_disabled","backend=?",arrayOf(backend))
    }
    suspend fun recover(owner:String)=repo.tx { db ->
        db.execSQL("UPDATE research_tasks SET state='failed',answer='上次查询中断，可手动重试',updated=? WHERE state='working' AND owner<>?",arrayOf<Any>(System.currentTimeMillis(),owner))
        tasks(db,"notified=0").map{it.id}
    }
    suspend fun deliver(id:String,rendered:Boolean=false,current:(String)->Boolean)=repo.tx(if(rendered) BrowserDeliveryGate else null) { db ->
        val t=tasks(db,"id=?",id).singleOrNull() ?: return@tx null
        if(t.message>0)return@tx t.message
        if(t.state !in setOf("ready","failed","cancelled","tool_offline","offline"))return@tx null
        if(!valid(db,t)){
            db.delete("research_tasks","id=?",arrayOf(id));return@tx null
        }
        // A new published message changes ChatLedger's prompt stamp. Wait for any ordinary turn.
        if(exists(db,"SELECT 1 FROM chat_turns WHERE friend_id=? AND state='PENDING'",t.role))return@tx null
        val changed=(t.state in setOf("ready","tool_offline","offline") || (t.state=="failed" && t.evidence!="[]")) && (!enabled(db,t.backend)||!current(t.stamp))
        val state=when {changed->"failed";t.state=="ready"->"done";else->t.state}
        val body=if(changed)"查资料的配置已变化，请重试" else t.answer
        val message=db.insertOrThrow("messages",null,ContentValues().apply {
            put("friend_id",t.role);put("mine",0);put("body",body);put("created",System.currentTimeMillis())
        })
        db.execSQL("UPDATE research_tasks SET state=?,message_id=?,answer=?,evidence=?,updated=? WHERE id=?",arrayOf<Any>(state,message,body,if(changed)"[]" else t.evidence,System.currentTimeMillis(),id))
        message
    }
    suspend fun notificationPending(id:String)=repo.read { exists(it,"SELECT 1 FROM research_tasks WHERE id=? AND notified=0",id) }
    suspend fun notified(id:String)=repo.tx { it.execSQL("UPDATE research_tasks SET notified=1 WHERE id=?",arrayOf(id)) }
    suspend fun deleteRole(role:String, backends:Set<String>) = repo.tx { db ->
        db.delete("research_tasks","friend_id=?",arrayOf(role))
        for(backend in backends) {
            val stillUsed=exists(db,"SELECT 1 FROM research_tasks WHERE backend=? LIMIT 1",backend)
            if(!stillUsed) db.delete("research_disabled","backend=?",arrayOf(backend))
        }
    }
    suspend fun clearAll() = repo.tx { db ->
        db.delete("research_tasks",null,null)
        db.delete("research_disabled",null,null)
    }
}
