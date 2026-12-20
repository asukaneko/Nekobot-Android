package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条证据：卡片与回执用的短摘录，加上经清理的原文 [body] 与来源层级 [layer]。
 * 原文只随本次查询在内存里流转，[json] 不落库，重启后按实际剩余材料降级。
 */
internal data class ResearchEvidence(
    val title: String,
    val url: String,
    val excerpt: String,
    val body: String = "",
    val layer: String = "",
    val images: List<PageImage> = emptyList(),
) {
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
    val followed:Boolean,val evidence:String,val answer:String,val message:Long,val updated:Long,
    /** 进度记录的原文（JSON），来自 preferences 表的同一次查询，没有就是空串。 */
    val progress:String="", val mediaJson:String = "",
    /** 同轮聚合查询：计入同一轮的 14 步总预算，而不是单次后台 read 的 4 步上限。 */
    val inline:Boolean=false, val notified:Boolean=false) {
    val media by lazy { mediaJson.takeIf { it.isNotEmpty() }?.let { JSONObject(it) } }
    val layout: String? get() = media?.optString("layout")?.takeIf { it.isNotEmpty() }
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
        private const val INLINE_EXPR = """(EXISTS(SELECT 1 FROM chat_turns ct WHERE ct.id=t.turn_id AND ct.assistant_message_id=t.message_id)
            OR (t.notified=1 AND t.message_id IS NULL))"""
        private const val INLINE_ROW = """(EXISTS(SELECT 1 FROM chat_turns ct WHERE ct.id=r.turn_id AND ct.assistant_message_id=r.message_id)
            OR (r.notified=1 AND r.message_id IS NULL))"""
        private fun tasks(db:SQLiteDatabase, where:String, vararg args:String) =
            db.rawQuery("""SELECT t.id,t.friend_id,t.turn_id,t.source_id,t.revision,t.attempt,t.backend,t.question,
                t.stamp,t.state,t.steps,t.followed,t.evidence,t.answer,COALESCE(t.message_id,0),t.updated,
                COALESCE(j.value,''),COALESCE(p.value,''),$INLINE_EXPR,t.notified FROM research_tasks t
                LEFT JOIN preferences p ON p.key='${ResearchDelivery.PREFIX}'||t.id
                LEFT JOIN preferences j ON j.key='${ResearchJournal.PREFIX}'||t.id
                WHERE $where ORDER BY t.updated,t.rowid""",args).use { c ->
                buildList { while(c.moveToNext()) add(ResearchTask(c.getString(0),c.getString(1),c.getString(2),
                    c.getLong(3),c.getLong(4),c.getInt(5),c.getString(6),c.getString(7),c.getString(8),
                    c.getString(9),c.getInt(10),c.getInt(11)!=0,c.getString(12),c.getString(13),c.getLong(14),
                    c.getLong(15),c.getString(16),c.getString(17),c.getInt(18)!=0,c.getInt(19)!=0)) }
            }
        /** 内置网页要多轮检索和跨页阅读，调用次数按各自上限单独算；其他工具仍是原来的四步。 */
        fun budgetOf(backend:String, inline:Boolean=false) = if(inline || backend=="search") SEARCH_CALLS else 4
        fun budgetOf(task:ResearchTask) = budgetOf(task.backend, task.inline)
        /** 三次检索、五篇原文、三次整理，再加最后的回复与一次的余量。 */
        const val SEARCH_CALLS = 14
        const val INLINE_CALLS = SEARCH_CALLS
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

        /** 另一问只能使用已成功完成、仍可见的原任务资料。重试是独立任务。 */
        fun materialReady(db: SQLiteDatabase, taskId: String) = exists(db,
            """SELECT 1 $VALID_SOURCE AND r.state='done'
            AND EXISTS(SELECT 1 FROM messages reply LEFT JOIN message_state s ON s.message_id=reply.id
                WHERE reply.id=r.message_id AND reply.friend_id=r.friend_id AND reply.mine=0
                AND COALESCE(s.deleted,0)=0)""", taskId)

        /** 相同原话可能被模型先后提炼为不同的搜索词。 */
        fun sameQuestion(db: SQLiteDatabase, material: ResearchMaterial, original: String) = exists(db,
            "SELECT 1 FROM messages WHERE id=? AND friend_id=? AND mine=1 AND body=?",
            material.sourceId.toString(), material.role, original)

        /** 只看这一问之前紧挨着的用户消息。隔着普通聊天或未完成任务时，不能猜省略了谁。 */
        fun previousResearch(db: SQLiteDatabase, current: ResearchTask): ResearchTask? =
            tasks(db, """t.friend_id=? AND t.source_id=(
                SELECT m.id FROM messages m LEFT JOIN message_state s ON s.message_id=m.id
                WHERE m.friend_id=? AND m.mine=1 AND m.id<? AND COALESCE(s.deleted,0)=0
                ORDER BY m.id DESC LIMIT 1)""", current.role, current.role, current.source.toString())
                .maxByOrNull { it.attempt }?.takeIf { materialReady(db, it.id) }

        /** 临时资料夹复用的核验：原提问消息还在、没被改写、没被拉黑，才允许接着读。 */
        fun materialValid(db:SQLiteDatabase,role:String,sourceId:Long,revision:Long) = exists(db,
            """SELECT 1 FROM messages m LEFT JOIN message_state s ON s.message_id=m.id
            WHERE CAST(m.id AS TEXT)=? AND m.friend_id=? AND m.mine=1 AND COALESCE(s.deleted,0)=0
            AND CAST(COALESCE(s.revision,1) AS TEXT)=?
            AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=m.friend_id AND b.source_id=m.id)""",
            sourceId.toString(),role,revision.toString())
        fun history(db:SQLiteDatabase,role:String):List<Message> = db.rawQuery("""SELECT m.id,CASE WHEN r.state IN ('tool_offline','offline') THEN
            '上次查询「' || r.question || '」因工具或网络连不上而未完成。' || CASE WHEN r.state='tool_offline' THEN m.body ELSE '' END
            ELSE m.body END,m.created FROM research_tasks r
            JOIN messages m ON m.id=r.message_id JOIN chat_turns t ON t.id=r.turn_id AND t.source_revision=r.revision
            WHERE r.friend_id=? AND r.state IN ('done','tool_offline','offline') AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=r.friend_id AND b.source_id IN (m.id,r.source_id))
            AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.message_id IN(m.id,r.source_id,t.assistant_message_id) AND s.deleted=1)
            AND NOT EXISTS(SELECT 1 FROM memory_retired f WHERE f.friend_id=r.friend_id AND f.source_user_id=r.source_id AND f.source_version=r.revision)
            -- 同一轮的查资料结果就是这一轮自己的回话：普通聊天已经把它算进去，这里不再重复列一次。
            AND NOT EXISTS(SELECT 1 FROM chat_turns own WHERE own.assistant_message_id=m.id)""",arrayOf(role)).use { c ->
            buildList { while(c.moveToNext()) add(Message(c.getLong(0),role,c.getString(1),false,c.getLong(2))) }
        }

        /** 这次查询就是这一轮自己在用的那一行：主聊天还没提交，界面上它就是进行中的进度。 */
        fun inlineTurn(db:SQLiteDatabase,id:String) = exists(db,
            """SELECT 1 FROM research_tasks r JOIN chat_turns t ON t.id=r.turn_id
            WHERE r.id=? AND r.notified=1 AND r.message_id IS NULL AND t.state='PENDING'""",id)

        /** 同轮查询的临时行：这一轮没有真的回话，就把它连同进度一起收掉，不留没有消息的孤儿。 */
        fun discardInline(db:SQLiteDatabase,id:String) {
            db.delete("research_tasks","id=? AND message_id IS NULL",arrayOf(id))
            db.delete("preferences","key IN (?,?)",arrayOf(ResearchJournal.PREFIX+id,ResearchDelivery.PREFIX+id))
        }

        /**
         * 这一轮的临时行与它的尝试次数无关：聊天重试后 turn.attempt 可能已经大于临时行自己的 attempt，
         * 按轮次收掉才不会漏删。
         */
        fun discardInlineTurn(db:SQLiteDatabase,turnId:String) {
            db.rawQuery("SELECT id FROM research_tasks WHERE turn_id=? AND notified=1 AND message_id IS NULL",
                arrayOf(turnId)).use { c ->
                while(c.moveToNext()) discardInline(db,c.getString(0))
            }
        }

        /**
         * 同轮查询的临时行认领标记：notified 只用于“要不要单独发通知”，
         * 同轮查询本来就不单独投递，正好拿来和独立查资料任务区分开。
         */
        fun markInline(db:SQLiteDatabase,id:String){
            db.execSQL("UPDATE research_tasks SET notified=1 WHERE id=? AND message_id IS NULL",arrayOf(id))
        }

        /**
         * 回复事务里把这一轮的查资料战绩挂到刚写下的那条回话上：一条消息一份回执，
         * evidence、进度与 answer 都取这次真实执行的结果。这一轮没有回话时不写，等收尾按中断处理。
         */
        fun linkInline(db:SQLiteDatabase,turnId:String,attempt:Int,id:String,
            evidence:List<ResearchEvidence>,progress:ResearchProgress,steps:Int,backend:String,question:String,stamp:String,
            revision:Long?=null):Long? {
            val head=db.rawQuery("SELECT assistant_message_id,friend_id,user_message_id,source_revision FROM chat_turns WHERE id=? AND attempt=?",
                arrayOf(turnId,attempt.toString())).use { c ->
                if(!c.moveToFirst()||c.isNull(0))null else listOf(c.getLong(0),c.getString(1),c.getLong(2),c.getLong(3))
            } ?: return null
            val message=head[0] as Long
            if(exists(db,"SELECT 1 FROM research_tasks WHERE message_id=? AND id<>?",message.toString(),id))return message
            // Cold-restore receipts and live commits only update the still-valid original inline row;
            // a missing, cancelled, released or source-revoked row is never resurrected.
            val existing=tasks(db,"id=?",id).singleOrNull() ?: return null
            if(existing.turn!=turnId || existing.message>0 || !valid(db,existing))return null
            if(revision!=null && revision>0 && existing.revision!=revision)return null
            if(!(existing.state=="queued" || (existing.state=="working" && existing.notified)))return null
            // 回执里的 answer 就是刚刚保存下来的这条回话，不在写库时二次编造。
            val answer=db.rawQuery("SELECT body FROM messages WHERE id=?",arrayOf(message.toString())).use{
                if(it.moveToFirst())it.getString(0) else ""
            }
            val updated=db.update("research_tasks",ContentValues().apply {
                put("attempt",attempt);put("backend",backend);put("question",question.take(480));put("stamp",stamp)
                put("state","done");put("steps",steps);put("followed",0)
                put("evidence",JSONArray(evidence.take(3).map{it.json()}).toString());put("answer",answer)
                put("message_id",message);put("updated",System.currentTimeMillis());put("owner","");put("notified",1)
            },"id=? AND turn_id=? AND message_id IS NULL AND state IN ('queued','working') AND (state='queued' OR notified=1)",
                arrayOf(id,turnId))
            if(updated!=1)return null
            ResearchJournal.put(db,id,progress)
            return message
        }

        /** 任务行删除后的孤儿进度/布局偏好清理；只允许在调用方已有事务内调用。 */
        private fun prune(db:SQLiteDatabase) {
            db.execSQL("DELETE FROM preferences WHERE key LIKE '${ResearchJournal.PREFIX}%' AND substr(key,${ResearchJournal.PREFIX.length+1}) NOT IN (SELECT id FROM research_tasks)")
            db.execSQL("DELETE FROM preferences WHERE key LIKE '${ResearchDelivery.PREFIX}%' AND substr(key,${ResearchDelivery.PREFIX.length+1}) NOT IN (SELECT id FROM research_tasks)")
        }

        /** 删除一个角色的全部查资料任务；必须在调用方事务内执行，供删角/记录覆盖提交点使用。 */
        internal fun deleteRoleInTx(db:SQLiteDatabase, role:String) {
            val backends=db.rawQuery("SELECT DISTINCT backend FROM research_tasks WHERE friend_id=?",arrayOf(role)).use { c ->
                buildSet { while(c.moveToNext()) add(c.getString(0)) }
            }
            db.delete("research_tasks","friend_id=?",arrayOf(role))
            for(backend in backends) {
                val stillUsed=exists(db,"SELECT 1 FROM research_tasks WHERE backend=? LIMIT 1",backend)
                if(!stillUsed) db.delete("research_disabled","backend=?",arrayOf(backend))
            }
            prune(db)
        }

        /** 仅删除角色未投递的挂起查资料任务，保留所有已投递（message_id IS NOT NULL）回执。 */
        internal fun deletePendingRoleInTx(db:SQLiteDatabase, role:String) {
            val backends=db.rawQuery("SELECT DISTINCT backend FROM research_tasks WHERE friend_id=? AND message_id IS NULL",arrayOf(role)).use { c ->
                buildSet { while(c.moveToNext()) add(c.getString(0)) }
            }
            db.delete("research_tasks","friend_id=? AND message_id IS NULL",arrayOf(role))
            for(backend in backends) {
                val stillUsed=exists(db,"SELECT 1 FROM research_tasks WHERE backend=? LIMIT 1",backend)
                if(!stillUsed) db.delete("research_disabled","backend=?",arrayOf(backend))
            }
            prune(db)
        }

        /** 清空全部查资料任务与停用来源记录；必须在调用方事务内执行。 */
        internal fun clearAllInTx(db:SQLiteDatabase) {
            db.delete("research_tasks",null,null)
            db.delete("research_disabled",null,null)
            prune(db)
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
    suspend fun waitingReceipts(role:String)=repo.read { db ->
        db.rawQuery("SELECT id FROM research_tasks WHERE friend_id=? AND message_id IS NULL AND state IN ('ready','failed','offline','tool_offline','cancelled')", arrayOf(role)).use { rows ->
            buildList { while(rows.moveToNext()) add(rows.getString(0)) }
        }
    }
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
            prune(db)
            id
        }
    }
    suspend fun retry(id:String,stamp:String):String? = repo.tx { db ->
        val t=tasks(db,"id=?",id).singleOrNull() ?: return@tx null
        if(!t.failed || t.steps>=budgetOf(t) || !enabled(db,t.backend) || !valid(db,t) ||
            exists(db,"SELECT 1 FROM research_tasks WHERE turn_id=? AND attempt>?",t.turn,t.attempt.toString()))return@tx null
        val next=UUID.randomUUID().toString()
        db.execSQL("""INSERT INTO research_tasks(id,friend_id,turn_id,source_id,revision,attempt,backend,question,stamp,state,steps,followed,evidence,updated)
            SELECT ?,friend_id,turn_id,source_id,revision,attempt+1,backend,question,?,'queued',steps,followed,
            CASE WHEN stamp=? THEN evidence ELSE '[]' END,? FROM research_tasks WHERE id=?""",
            arrayOf<Any>(next,stamp,stamp,System.currentTimeMillis(),id))
        // 重试接着花剩下的预算：已经检索几次、读过几篇都带过来。
        ResearchJournal.read(db,id)?.let { ResearchJournal.put(db,next,it.abandon()) }
        next
    }
    suspend fun claim(id:String,owner:String)=repo.tx { db ->
        db.update("research_tasks",ContentValues().apply {put("state","working");put("owner",owner)},
            "id=? AND state='queued'",arrayOf(id))==1
    }
    /** 同轮工具查询：创建/认领与 inline 标记在同一事务内完成，避免半途出现普通队列任务。 */
    suspend fun submitInline(turn:ChatTurn,question:String,backend:String,stamp:String,owner:String,current:()->Boolean):String? = repo.tx { db ->
        require(question.isNotBlank() && question.length<=480 && current() && enabled(db,backend))
        val revision=db.rawQuery("SELECT source_revision FROM chat_turns WHERE id=? AND friend_id=? AND attempt=? AND state='PENDING'",
            arrayOf(turn.id,turn.friendId,turn.attempt.toString())).use { check(it.moveToFirst());it.getLong(0) }
        val attempts=tasks(db,"turn_id=?",turn.id)
        val existingId=attempts.firstOrNull{it.revision==revision}?.id
        if(existingId!=null){
            val row=db.rawQuery("SELECT state,owner FROM research_tasks WHERE id=?",arrayOf(existingId)).use { c ->
                if(c.moveToFirst()) c.getString(0) to c.getString(1) else null
            } ?: return@tx null
            val claimed=when(row.first){
                "queued"->db.update("research_tasks",ContentValues().apply{put("state","working");put("owner",owner);put("notified",1)},
                    "id=? AND state='queued'",arrayOf(existingId))==1
                "working"->row.second==owner&&db.update("research_tasks",ContentValues().apply{put("notified",1)},
                    "id=? AND state='working' AND owner=?",arrayOf(existingId,owner))==1
                else->false
            }
            if(!claimed)return@tx null
            existingId
        }else{
            val attempt=(attempts.maxOfOrNull{it.attempt}?:0)+1
            val id=UUID.randomUUID().toString()
            db.execSQL("""INSERT INTO research_tasks(id,friend_id,turn_id,source_id,revision,attempt,backend,question,stamp,state,updated,owner,notified)
                VALUES(?,?,?,?,?,?,?,?,?,'working',?,?,1)""",
                arrayOf<Any>(id,turn.friendId,turn.id,turn.userMessageId,revision,attempt,backend,question,stamp,System.currentTimeMillis(),owner))
            prune(db)
            id
        }
    }
    /** 同轮工具查询：第一次接手，后面几次接着用同一行，进度和步数都不另起一份。 */
    suspend fun claimOrResume(id:String,owner:String)=repo.tx { db ->
        val row=db.rawQuery("SELECT state,owner FROM research_tasks WHERE id=?",arrayOf(id)).use { c ->
            if(c.moveToFirst()) c.getString(0) to c.getString(1) else null
        } ?: return@tx false
        when(row.first){
            "queued" -> db.update("research_tasks",ContentValues().apply {put("state","working");put("owner",owner)},
                "id=? AND state='queued'",arrayOf(id))==1
            "working" -> row.second==owner
            else -> false
        }
    }
    suspend fun dropInline(id:String)=repo.tx { db -> discardInline(db,id) }
    /** 来源被撤销：这一行不再跟着那一轮收尾，转成普通取消行投递，不删行。 */
    suspend fun releaseInline(id:String)=repo.tx { db ->
        db.execSQL("UPDATE research_tasks SET notified=0 WHERE id=? AND message_id IS NULL",arrayOf(id))
    }
    /** 这次查询就是这一轮自己在用的那一行。 */
    suspend fun inlineTurn(id:String)=repo.read { db -> inlineTurn(db,id) }
    suspend fun step(id:String, follow:Boolean=false)=repo.tx { db ->
        val t=tasks(db,"id=?",id).singleOrNull() ?: return@tx false
        if(t.state!="working" || !valid(db,t) || !enabled(db,t.backend) || t.steps>=budgetOf(t) || follow&&t.followed)return@tx false
        db.execSQL("UPDATE research_tasks SET steps=steps+1,followed=?,updated=? WHERE id=?",arrayOf<Any>(if(follow||t.followed)1 else 0,System.currentTimeMillis(),id))
        true
    }

    /** 记一件真正发生的动作：先落库再刷新界面，重启后照旧读得到。 */
    suspend fun record(id:String, progress:ResearchProgress, current:()->Boolean={true})=repo.tx { db ->
        val t=tasks(db,"id=?",id).singleOrNull() ?: return@tx false
        if(!current() || !valid(db,t) || !enabled(db,t.backend))return@tx false
        ResearchJournal.put(db,t.id,progress)
        true
    }
    suspend fun saveEvidence(id:String,items:List<ResearchEvidence>,current:()->Boolean={true})=repo.tx { db ->
        val task=tasks(db,"id=?",id).singleOrNull() ?: return@tx false
        if(!current() || !valid(db,task) || !enabled(db,task.backend))return@tx false
        require(items.size in 1..3)
        db.update("research_tasks",ContentValues().apply{put("evidence",JSONArray(items.map{it.json()}).toString())},
            "id=? AND state='working'",arrayOf(id))==1
    }
    suspend fun finish(id:String,state:String,answer:String,evidence:List<ResearchEvidence> = emptyList(),current:()->Boolean={true}) =
        finishReply(id, state, ResearchOutput(answer), evidence, current)

    suspend fun finishReply(id:String,state:String,reply:ResearchOutput,evidence:List<ResearchEvidence>,current:()->Boolean)=repo.tx { db ->
        if(!current())return@tx false
        // 布局签名和语音索引绑定原文。按完整回复保存，不在写库时二次截断。
        require(reply.body.length <= ResearchDelivery.MAX_CHARS)
        require(state in setOf("ready","failed","cancelled","tool_offline","offline") && evidence.size<=3)
        val predicate=if(state=="cancelled") "state IN ('queued','working','ready')" else "state='working'"
        val changed = db.update("research_tasks",ContentValues().apply {
            put("state",state);put("answer",reply.body)
            if(state!="failed") put("evidence",JSONArray(evidence.map{it.json()}).toString())
            put("updated",System.currentTimeMillis())
        },"id=? AND $predicate",arrayOf(id))==1
        if (changed) ResearchDelivery.write(db, id, if (state == "ready") reply.staged() else null)
        changed
    }
    suspend fun disable(backend:String,disabled:Boolean)=repo.tx { db ->
        if(disabled){
            db.execSQL("INSERT OR IGNORE INTO research_disabled VALUES(?)",arrayOf(backend))
            db.execSQL("UPDATE research_tasks SET state='cancelled',answer='已取消',evidence='[]',updated=? WHERE backend=? AND state IN ('queued','working','ready')",arrayOf<Any>(System.currentTimeMillis(),backend))
            prune(db)
        }else db.delete("research_disabled","backend=?",arrayOf(backend))
    }
    suspend fun recover(owner:String)=repo.tx { db ->
        // 同轮工具查询只有真正失去原进程所有权、且没有待投递冷恢复收据的临时行才回收；
        // 当前进程仍在运行或已有 received_chat_replies 的行必须保留。
        val live=ResearchRuntime.activeTaskIds()
        val discardIds=db.rawQuery("""SELECT r.id FROM research_tasks r JOIN chat_turns t ON t.id=r.turn_id
            WHERE r.state IN ('queued','working') AND r.notified=1 AND r.message_id IS NULL AND t.state='PENDING'
            AND r.owner<>? AND NOT EXISTS(SELECT 1 FROM received_chat_replies rr WHERE rr.turn_id=r.turn_id)""",arrayOf(owner)).use { c ->
            buildList{while(c.moveToNext())add(c.getString(0))}
        }.filter{it !in live}
        discardIds.forEach{discardInline(db,it)}
        val failedIds=db.rawQuery("""SELECT id FROM research_tasks
            WHERE state='working' AND owner<>?
            AND NOT EXISTS(SELECT 1 FROM received_chat_replies rr WHERE rr.turn_id=research_tasks.turn_id)""",arrayOf(owner)).use { c ->
            buildList{while(c.moveToNext())add(c.getString(0))}
        }.filter{it !in live}
        failedIds.forEach{id->
            db.update("research_tasks",ContentValues().apply{put("state","failed");put("answer","上次查询中断，可手动重试");put("updated",System.currentTimeMillis())},
                "id=? AND state='working'",arrayOf(id))
        }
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
        if (state == "done") ResearchDelivery.attach(db, store, t, message)
        else if (t.mediaJson.isNotEmpty()) ResearchDelivery.write(db, id, null)
        db.execSQL("UPDATE research_tasks SET state=?,message_id=?,answer=?,evidence=?,updated=? WHERE id=?",arrayOf<Any>(state,message,body,if(changed)"[]" else t.evidence,System.currentTimeMillis(),id))
        message
    }
    suspend fun notificationPending(id:String)=repo.read { exists(it,"SELECT 1 FROM research_tasks WHERE id=? AND notified=0",id) }
    /** 把这一轮临时行标成同轮查询：它只跟着这一轮的回复收尾，不单独投递。 */
    suspend fun markInline(id:String)=repo.tx { db -> markInline(db,id) }
    suspend fun notified(id:String)=repo.tx { it.execSQL("UPDATE research_tasks SET notified=1 WHERE id=?",arrayOf(id)) }
    suspend fun deleteRole(role:String, backends:Set<String>) = repo.tx { db ->
        deleteRoleInTx(db,role)
    }
    suspend fun clearAll() = repo.tx { db ->
        clearAllInTx(db)
    }
}
