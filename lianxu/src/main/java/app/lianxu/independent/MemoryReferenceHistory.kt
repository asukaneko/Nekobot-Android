package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

internal data class RetainedReferences(val writtenIds:List<String>,val recalledIds:List<String>)

internal fun parseReferenceHistory(raw:String?):Pair<List<String>,List<String>> {
    if(raw==null)return emptyList<String>() to emptyList()
    return runCatching{
        val j=JSONObject(raw);require(j.getInt("format")==1)
        fun list(name:String):List<String>{
            val a=j.optJSONArray(name)?:return emptyList()
            return (0 until a.length()).mapNotNull{a.optString(it).takeIf{value->value.isNotBlank()}}
        }
        list("writtenIds") to list("memoryIds")
    }.getOrDefault(emptyList<String>() to emptyList())
}

internal fun appendWrittenReferenceHistory(raw:String?,ids:List<String>):String {
    val fresh=ids.filter{it.isNotBlank()}.distinct()
    val (oldWritten,recalled)=parseReferenceHistory(raw)
    val written=(fresh+oldWritten.filterNot{it in fresh}).distinct()
    return JSONObject().put("format",1).put("memoryIds",JSONArray(recalled)).put("writtenIds",JSONArray(written)).toString()
}

internal fun categorizeRetained(visible:Set<Long>,read:(Long)->String?):RetainedReferences {
    val written=linkedSetOf<String>();val recalled=linkedSetOf<String>()
    for(message in visible.sortedDescending()){
        val (w,r)=parseReferenceHistory(read(message))
        w.forEach{written+=it};r.forEach{recalled+=it}
    }
    return RetainedReferences(written.toList(),recalled.toList())
}

/**
 * Reserve one slot for fresh written memory when ordinary recall already filled the limit.
 * The limit counts all recalled items (including associated ones), so full mixed recall cannot
 * both keep every direct/associated seat and add a written item beyond the cap.
 */
internal fun planRetainedSlots(recalled:List<PromptReference>,limit:Int,writtenIds:Set<String>,coreIds:Set<String>):Pair<List<PromptReference>,Int> {
    val initial=coreIds+recalled.map{it.memoryId}
    val adjusted=recalled.toMutableList()
    val reserve=if(limit>=1&&writtenIds.any{it !in initial})1 else 0
    while(reserve>0&&adjusted.size+reserve>limit){
        val drop=adjusted.indexOfLast{!it.associated&&it.memoryId !in writtenIds}
        if(drop>=0){adjusted.removeAt(drop);continue}
        val fallback=adjusted.indexOfLast{it.memoryId !in writtenIds}
        if(fallback>=0)adjusted.removeAt(fallback) else break
    }
    val slots=(limit-adjusted.size).coerceAtLeast(0)
    return adjusted to slots
}

/** Our CompanionReferences snapshot/retainedIds policy, adapted to the existing preference store. */
internal object MemoryReferenceHistory {
    private fun key(friend:String,message:Long)="memory-reference-v1:$friend:$message"
    private fun raw(db:SQLiteDatabase,friend:String,message:Long):String?=
        db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key(friend,message))).use{c->
            if(c.moveToFirst())c.getString(0) else null
        }
    private fun read(db:SQLiteDatabase,friend:String,message:Long)=parseReferenceHistory(raw(db,friend,message))
    fun retain(db:SQLiteDatabase,friend:String,visible:Set<Long>):List<String>{
        val retained=retainCategorized(db,friend,visible)
        return (retained.writtenIds+retained.recalledIds).distinct()
    }
    fun retainCategorized(db:SQLiteDatabase,friend:String,visible:Set<Long>):RetainedReferences=
        categorizeRetained(visible){message->raw(db,friend,message)}
    fun appendWritten(db:SQLiteDatabase,friend:String,message:Long,ids:List<String>){
        val fresh=ids.filter{it.isNotBlank()}.distinct()
        if(fresh.isEmpty())return
        val json=appendWrittenReferenceHistory(raw(db,friend,message),fresh)
        db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",key(friend,message));put("value",json)},SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun snapshot(db:SQLiteDatabase,friend:String,message:Long,ids:List<String>) {
        // Only fresh hits are saved: retained copies cannot extend their own lifetime forever.
        db.insertWithOnConflict("preferences",null,ContentValues().apply{
            put("key",key(friend,message))
            put("value",JSONObject().put("format",1).put("memoryIds",JSONArray(ids.distinct())).put("writtenIds",JSONArray()).toString())
        },SQLiteDatabase.CONFLICT_IGNORE)
    }
}
