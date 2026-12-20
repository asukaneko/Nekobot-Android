package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import java.time.Instant
import java.time.ZoneId

internal data class QuietHours(val enabled:Boolean=true,val start:Int=1380,val end:Int=480) {
    init { require(start in 0..1439 && end in 0..1439 && start!=end) }
    fun contains(at:Long,zone:ZoneId):Boolean {
        val local=Instant.ofEpochMilli(at).atZone(zone)
        val minute=local.hour*60+local.minute
        return enabled && (if(start<end) minute in start until end else minute>=start || minute<end)
    }
    fun nextMorning(at:Long,zone:ZoneId):Long {
        val local=Instant.ofEpochMilli(at).atZone(zone)
        val minute=if(enabled)end else 0
        val today=local.toLocalDate().atTime(minute/60,minute%60)
        return (if(today.atZone(zone).toInstant().toEpochMilli()>at)today else today.plusDays(1)).atZone(zone).toInstant().toEpochMilli()
    }
    fun encode()="${if(enabled)1 else 0},$start,$end"
    companion object {
        const val KEY="proactive-quiet-hours"
        fun decode(raw:String):QuietHours {
            val fields=raw.split(',')
            require(fields.size==3 && fields[0] in setOf("0","1"))
            return QuietHours(fields[0]=="1",fields[1].toInt(),fields[2].toInt())
        }
        fun read(db:SQLiteDatabase)=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(KEY)).use{if(it.moveToFirst())decode(it.getString(0)) else QuietHours()}
    }
}
internal data class DailyPlanSettings(val enabled: Boolean = true, val minute: Int = 480, val maxPerDay: Int = 0) {
    init { require(minute in 0..1439 && maxPerDay in ALLOWED_CAPS) }
    fun encode() = "${if (enabled) 1 else 0},$minute,$maxPerDay"
    companion object {
        const val KEY = "proactive-daily-plan-v1"
        val ALLOWED_CAPS = setOf(0, 1, 2, 3, 5)
        fun decode(raw: String): DailyPlanSettings {
            val parts = raw.split(',')
            require(parts.size == 3 && parts[0] in setOf("0", "1"))
            return DailyPlanSettings(parts[0] == "1", parts[1].toInt(), parts[2].toInt())
        }
        fun read(db: SQLiteDatabase) = db.rawQuery("SELECT value FROM preferences WHERE key=?", arrayOf(KEY)).use {
            if (it.moveToFirst()) decode(it.getString(0)) else DailyPlanSettings()
        }
    }
}
internal suspend fun ProcessingRepository.saveQuietHours(value:QuietHours)=tx{db->
    db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(QuietHours.KEY,value.encode()))
}

internal data class ContactPace(val lastUser:Long,val streak:Int,val today:Int,val lastProactive:Long=0L){
    val wakeAfter:Long get()=maxOf(lastUser,lastProactive).let{if(it>0) it+900_000 else 0}
    fun skip(at:Long,maxPerDay:Int=0)=(maxPerDay>0 && today>=maxPerDay) || lastUser>0 && at-lastUser<900_000
    fun facts(at:Long,maxPerDay:Int=0)="上次用户发言："+(if(lastUser>0)ProactiveMaterial.ago(at-lastUser)+"前" else "尚无记录")+"。此后连续主动发出 $streak 条"+(if(streak>0 && lastProactive>0)"（最近一条在 "+ProactiveMaterial.ago(at-lastProactive)+"前）" else "")+"，今天共主动 $today 条。"+(if(maxPerDay>0)"每日上限 $maxPerDay 条。" else "当天次数不限。")
    companion object {
        fun read(db:SQLiteDatabase,role:String,at:Long):ContactPace {
            val last=db.rawQuery("""SELECT m.id,m.created FROM messages m LEFT JOIN message_state s ON s.message_id=m.id
                WHERE m.friend_id=? AND m.mine=1 AND COALESCE(s.deleted,0)=0 ORDER BY m.id DESC LIMIT 1""",arrayOf(role)).use{if(it.moveToFirst())it.getLong(0) to it.getLong(1) else 0L to 0L}
            val day=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            return db.rawQuery("""SELECT COUNT(CASE WHEN m.id>? THEN 1 END),COALESCE(SUM(CASE WHEN m.created>=? THEN 1 ELSE 0 END),0),COALESCE(MAX(m.created),0)
                FROM companion_receipts r JOIN messages m ON m.id=r.message_id LEFT JOIN message_state s ON s.message_id=m.id
                WHERE r.role=? AND r.opportunity_id IS NOT NULL AND COALESCE(s.deleted,0)=0""",arrayOf(last.first.toString(),day.toString(),role)).use{it.moveToFirst();ContactPace(last.second,it.getInt(0),it.getInt(1),it.getLong(2))}
        }
    }
}
