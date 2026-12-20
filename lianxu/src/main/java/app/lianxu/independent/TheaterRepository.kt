package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.util.UUID

internal data class TheaterSettings(val story:String="",val persona:String="",val useMemory:Boolean=false)
internal data class TheaterSession(val id:String,val role:String,val settings:TheaterSettings,val draft:String="")
internal data class TheaterTurn(val id:Long,val input:String,val answer:String?,val attempt:String)

/** Each row owns one user line and its optional reply. A stopped line can be retried after process death. */
internal class TheaterRepository(private val repo:ProcessingRepository) {
    companion object {
        internal val schema=listOf(
            """CREATE TABLE IF NOT EXISTS theater_sessions(id TEXT PRIMARY KEY,friend_id TEXT NOT NULL UNIQUE REFERENCES friends(id) ON DELETE CASCADE,story TEXT NOT NULL,persona TEXT NOT NULL,use_memory INTEGER NOT NULL,draft TEXT NOT NULL DEFAULT '')""",
            """CREATE TABLE IF NOT EXISTS theater_messages(id INTEGER PRIMARY KEY AUTOINCREMENT,session_id TEXT NOT NULL REFERENCES theater_sessions(id) ON DELETE CASCADE,input TEXT NOT NULL,answer TEXT,attempt TEXT NOT NULL)""",
            "CREATE INDEX IF NOT EXISTS theater_history ON theater_messages(session_id,id)"
        )
        fun create(db:SQLiteDatabase)=schema.forEach{db.execSQL(it)}
        fun clear(db:SQLiteDatabase,role:String?=null){
            // The session foreign key cascades to all of its dialogue.
            db.delete("theater_sessions",role?.let{"friend_id=?"},role?.let{arrayOf(it)})
        }
    }

    suspend fun session(role:String)=repo.read{db->
        db.rawQuery("SELECT id,story,persona,use_memory,draft FROM theater_sessions WHERE friend_id=?",arrayOf(role)).use{
            if(it.moveToFirst()) TheaterSession(it.getString(0),role,TheaterSettings(it.getString(1),it.getString(2),it.getInt(3)==1),it.getString(4)) else null
        }
    }

    suspend fun save(role:String,settings:TheaterSettings,existing:TheaterSession?=null)=repo.tx{db->
        val values=ContentValues().apply{
            put("story",settings.story);put("persona",settings.persona);put("use_memory",if(settings.useMemory)1 else 0)
        }
        val id=existing?.id?:UUID.randomUUID().toString()
        if(existing==null){
            values.put("id",id);values.put("friend_id",role)
            db.insertOrThrow("theater_sessions",null,values)
        }else check(db.update("theater_sessions",values,"id=? AND friend_id=?",arrayOf(id,role))==1){"戏台已结束"}
        TheaterSession(id,role,settings,existing?.draft.orEmpty())
    }

    suspend fun draft(session:String,text:String)=repo.tx{db->
        db.update("theater_sessions",ContentValues().apply{put("draft",text)},"id=?",arrayOf(session))
    }

    suspend fun turns(session:String)=repo.read { db->
        db.rawQuery("SELECT id,input,answer,attempt FROM theater_messages WHERE session_id=? ORDER BY id",arrayOf(session)).use{c->
            buildList{while(c.moveToNext())add(TheaterTurn(c.getLong(0),c.getString(1),c.getString(2),c.getString(3)))}
        }
    }

    suspend fun begin(session:String,input:String,retry:TheaterTurn?,previous:Long?=retry?.id)=repo.tx{db->
        require(input.isNotBlank())
        val attempt=UUID.randomUUID().toString()
        val last=db.rawQuery("SELECT id,answer FROM theater_messages WHERE session_id=? ORDER BY id DESC LIMIT 1",arrayOf(session)).use{
            if(it.moveToFirst()) it.getLong(0) to it.isNull(1) else null
        }
        val values=ContentValues().apply{put("attempt",attempt)}
        val id=if(retry==null){
            check(last?.first==previous){"此轮已变化"}
            values.put("input",input);values.put("session_id",session)
            db.execSQL("UPDATE theater_sessions SET draft='' WHERE id=?",arrayOf(session))
            db.insertOrThrow("theater_messages",null,values)
        }else{
            check(last?.first==retry.id && last.second && db.update("theater_messages",values,
                "id=? AND session_id=? AND attempt=? AND answer IS NULL",arrayOf(retry.id.toString(),session,retry.attempt))==1){"此轮已变化"}
            retry.id
        }
        TheaterTurn(id,input,null,attempt)
    }

    suspend fun reply(session:String,turn:TheaterTurn,text:String)=repo.tx{db->
        require(text.isNotBlank())
        db.update("theater_messages",ContentValues().apply{put("answer",text)},
            "session_id=? AND id=? AND attempt=? AND answer IS NULL AND id=(SELECT MAX(id) FROM theater_messages WHERE session_id=?)",arrayOf(session,turn.id.toString(),turn.attempt,session))==1
    }

    suspend fun material(session:TheaterSession)=repo.read{db->
        val prompts=RolePromptStore.decode(ChatImages.setting(db,RolePromptStore.key(session.role)))
        val memories=if(session.settings.useMemory)repo.usableMemories(db,session.role)
            .sortedWith(compareByDescending<StoredMemory>{it.core}.thenByDescending{it.createdAt})
            .take(12).map{it.text} else emptyList()
        prompts to memories
    }

    suspend fun finish(session:TheaterSession,note:String?)=repo.tx{db->
        check(db.delete("theater_sessions","id=? AND friend_id=?",arrayOf(session.id,session.role))==1){"戏台已结束"}
        if(note!=null){
            repo.store.memorySummary.requireEditable(session.role)
            val text=theaterMemoryText(note)
            repo.saveMemory(db,StoredMemory("manual-"+UUID.randomUUID(),session.role,MemoryCategory.EXPERIENCE_MEMORY,
                text,manual=true,about=MemoryAbout.BOTH,tags=listOf("番外故事")))
        }
    }
}

internal fun theaterMemoryText(note:String):String{
    val body=note.trim().removePrefix("【合写虚构番外】").trim()
    require(body.isNotEmpty()){"请填写回忆，或点直接结束"}
    return ("【合写虚构番外】"+body).also{require(it.length<=8000){"回忆超过 8000 字，请缩短"}}
}
