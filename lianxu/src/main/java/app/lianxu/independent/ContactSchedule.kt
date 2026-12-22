package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

internal object ContactSchedule {
    const val WAKE = "proactive-silence"
    const val FOLLOW = "proactive-followup"
    const val CAP = "proactive-cap"
    const val GRACE = 2 * 60 * 60_000L
    fun setting(db:SQLiteDatabase,key:String,fallback:Int)=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key)).use{if(it.moveToFirst())it.getInt(0) else fallback}
    fun schema(db:SQLiteDatabase){
        fun addColumns(table:String,vararg definitions:String){
            val existing=db.rawQuery("PRAGMA table_info($table)",null).use{c->buildSet{while(c.moveToNext())add(c.getString(1))}}
            for(column in definitions)if(column.substringBefore(' ') !in existing)db.execSQL("ALTER TABLE $table ADD COLUMN $column")
        }
        addColumns("companion_opportunities","kind TEXT NOT NULL DEFAULT 'history'","r_number INTEGER","repeats INTEGER NOT NULL DEFAULT 0","memory_id TEXT","local_minute INTEGER","request_key TEXT")
        addColumns("companion_state","next_r INTEGER NOT NULL DEFAULT 1","next_due INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS contact_request ON companion_opportunities(role,request_key)")
        db.execSQL("CREATE INDEX IF NOT EXISTS contact_due ON companion_opportunities(state,role,not_before)")
    }
    fun migrate(db:SQLiteDatabase,now:Long){
        schema(db)
        db.execSQL("UPDATE companion_opportunities SET state='send',owner='' WHERE state IN ('running','queued') AND id IN (SELECT opportunity_id FROM companion_receipts WHERE opportunity_id IS NOT NULL)")
        db.execSQL("DELETE FROM companion_opportunities WHERE state IN ('running','queued') AND (id LIKE 'relationship:%' OR (id LIKE 'daily:%' AND id NOT LIKE 'daily:manual:%'))")
        db.rawQuery("""SELECT id,role FROM companion_opportunities WHERE state IN ('queued','running')
            AND (expires_at=0 OR expires_at>?) ORDER BY role,not_before,id""",arrayOf(now.toString())).use{c->
            while(c.moveToNext()){
                val role=c.getString(1)
                val number=allocate(db,role)
                db.execSQL("UPDATE companion_opportunities SET kind='remind',r_number=?,state='queued',owner='' WHERE id=?",arrayOf<Any>(number,c.getString(0)))
            }
        }
        db.execSQL("UPDATE companion_opportunities SET state='expired',owner='' WHERE kind='history' AND state IN ('queued','running')")
        val old=DailyPlanSettings.read(db)
        db.execSQL("INSERT OR REPLACE INTO preferences VALUES(?,?)",arrayOf(WAKE,if(old.enabled)"1" else "0"))
        db.execSQL("INSERT OR REPLACE INTO preferences VALUES(?,?)",arrayOf(CAP,old.maxPerDay.toString()))
        db.delete("preferences","key=?",arrayOf(DailyPlanSettings.KEY))
        db.rawQuery("SELECT s.role,MAX(m.created) FROM companion_state s JOIN messages m ON m.friend_id=s.role AND m.mine=1 WHERE s.policy='enabled' GROUP BY s.role",null).use{while(it.moveToNext())anchor(db,it.getString(0),it.getLong(1))}
    }
    fun allocate(db:SQLiteDatabase,role:String):Int{
        db.execSQL("INSERT OR IGNORE INTO companion_state(role) VALUES(?)",arrayOf(role))
        val number=db.rawQuery("SELECT next_r FROM companion_state WHERE role=?",arrayOf(role)).use{it.moveToFirst();it.getInt(0)}
        db.execSQL("UPDATE companion_state SET next_r=next_r+1 WHERE role=?",arrayOf(role))
        return number
    }
    fun anchor(db:SQLiteDatabase,role:String,now:Long){
        val quiet=QuietHours.read(db)
        val zone=ZoneId.systemDefault()
        val draw=now+Random.nextLong(GRACE,2*GRACE+1)
        val due=if(quiet.contains(draw,zone))quiet.nextMorning(draw,zone) else draw
        db.execSQL("UPDATE companion_state SET next_due=? WHERE role=? AND policy='enabled'",arrayOf<Any>(due,role))
    }
    fun newInput(db:SQLiteDatabase,role:String,now:Long){
        db.execSQL("UPDATE companion_opportunities SET state='cancelled',owner='' WHERE role=? AND kind IN ('followup','wake') AND state IN ('queued','running')",arrayOf(role))
        anchor(db,role,now)
    }
    fun cancelMemory(db:SQLiteDatabase,role:String,id:String){
        db.execSQL("UPDATE companion_opportunities SET state='cancelled',owner='' WHERE role=? AND memory_id=? AND kind='remind' AND state IN ('queued','running','paused','failed')",arrayOf(role,id))
    }
    fun add(db:SQLiteDatabase,role:String,kind:String,due:Long,body:String,number:Int?=null,repeat:Boolean=false,memory:String?=null,key:String?=null,minute:Int?=null):String {
        val id=UUID.randomUUID().toString()
        val state=db.rawQuery("SELECT epoch,policy_version FROM companion_state WHERE role=? AND policy='enabled'",arrayOf(role)).use{check(it.moveToFirst()){"主动联系已暂停"};it.getLong(0) to it.getLong(1)}
        db.insertOrThrow("companion_opportunities",null,ContentValues().apply{
            put("id",id);put("role",role);put("revision",0);put("epoch",state.first);put("policy_version",state.second);put("not_before",due);put("expires_at",0)
            put("kind",kind);put("reason",body);put("state","queued");put("r_number",number);put("memory_id",memory);put("request_key",key);put("repeats",if(repeat)1 else 0);put("local_minute",minute)
        })
        return id
    }
    fun advance(db:SQLiteDatabase,o:CompanionOpportunity,now:Long){
        if(o.kind=="wake")anchor(db,o.role,now)
        if(!o.repeats)return
        val due=nextOccurrence(o.localMinute,now,ZoneId.systemDefault())
        add(db,o.role,o.kind,due,o.reason,o.number,true,o.memoryId,minute=o.localMinute)
    }
    fun nextOccurrence(minute:Int,now:Long,zone:ZoneId):Long{
        val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(date:java.time.LocalDate)=date.atTime(minute/60,minute%60).atZone(zone).toInstant().toEpochMilli()
        return at(today).takeIf{it>now}?:at(today.plusDays(1))
    }
    fun followup(db:SQLiteDatabase,turn:ChatTurn,minutes:Int,now:Long,policyVersion:Long?=null){
        if(minutes !in 5..180 || setting(db,FOLLOW,1)==0)return
        val eligible=if(policyVersion==null)
            db.rawQuery("""SELECT 1 FROM companion_state WHERE role=? AND policy='enabled' AND
            (SELECT MAX(id) FROM messages WHERE friend_id=? AND mine=1)=CAST(? AS INTEGER)""",arrayOf(turn.friendId,turn.friendId,turn.userMessageId.toString())).use{it.moveToFirst()}
        else db.rawQuery("""SELECT 1 FROM companion_state WHERE role=? AND policy='enabled' AND policy_version=? AND
            (SELECT MAX(id) FROM messages WHERE friend_id=? AND mine=1)=CAST(? AS INTEGER)""",arrayOf(turn.friendId,policyVersion.toString(),turn.friendId,turn.userMessageId.toString())).use{it.moveToFirst()}
        if(!eligible)return
        db.execSQL("UPDATE companion_opportunities SET state='cancelled' WHERE role=? AND kind='followup' AND state IN ('queued','running')",arrayOf(turn.friendId))
        val due=now+minutes*60_000L
        val quiet=QuietHours.read(db);val zone=ZoneId.systemDefault()
        add(db,turn.friendId,"followup",if(quiet.contains(due,zone))quiet.nextMorning(due,zone) else due,"接着上次聊的话自然问候")
    }
}
