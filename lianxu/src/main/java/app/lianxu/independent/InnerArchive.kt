package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject

/** Only portable, source-backed chains enter either kind of records archive. */
internal object InnerArchive {
    private fun JsonObject.rows(table:String)=getAsJsonArray(table)?.map{it.asJsonObject}.orEmpty()
    private fun JsonObject.text(key:String)=get(key)?.takeUnless{it.isJsonNull}?.asString

    fun prepare(db:SQLiteDatabase,role:String,tables:JsonObject){
        val deleted=tables.rows("message_state").filter{it["deleted"].asInt==1}.mapTo(mutableSetOf()){it["message_id"].asLong}
        if(deleted.isNotEmpty())tables.rows("messages").filter{it["id"].asLong in deleted}.forEach{it.addProperty("body","")}
        val rows=InnerEvents.validRows(db,role)
        val allowed=mutableSetOf<String>()
        for(e in rows){
            if(e.root==null || e.root in allowed && e.previous in allowed)allowed+=e.id
        }
        val hidden=redacted(rows.filter{it.id in allowed})
        tables.getAsJsonArray("inner_events").asList().removeAll{it.asJsonObject["event_id"].asString !in allowed}
        tables.rows("inner_events").filter{it["event_id"].asString in hidden}.forEach{it.addProperty("line","")}
        tables.getAsJsonArray("inner_evidence").asList().removeAll{it.asJsonObject["event_id"].asString !in allowed}
        tables.rows("companion_receipts").filter{it.text("inner_care_event_id") !in allowed}.forEach{it.add("inner_care_event_id",JsonNull.INSTANCE)}
    }
    private fun redacted(rows:List<InnerEvent>):Set<String>{
        val hidden=rows.filter{it.op=="correct"}.mapNotNull{it.previous}.toMutableSet()
        rows.forEach{if(it.previous in hidden)hidden+=it.id}
        return hidden
    }
    /** Verify again on remapped database rows, inside the restore transaction. */
    fun verify(db:SQLiteDatabase,role:String,tables:JsonObject){
        val rows=InnerEvents.validRows(db,role)
        require(rows.size==tables.rows("inner_events").size){"内心记录来源失效"}
        tables.rows("inner_legacy").forEach{require(it["hidden"].asInt in 0..1 && it["cutoff"].asLong>=0)}
        val hidden=redacted(rows)
        val seen=mutableMapOf<String,InnerEvent>()
        for(e in rows){
            require(e.id.isNotBlank() && e.segment.isNotBlank() && e.at>=0 && e.recorded>=0)
            val parent=e.previous?.let{seen.getValue(it)}
            require((parent==null)==(e.root==null))
            if(parent!=null)require(parent.kind==e.kind && e.root==(parent.root?:parent.id))
            require(e.actor in setOf("model","user"))
            val corrected=e.id in hidden
            require(if(corrected || e.op=="correct")e.line.isEmpty() else e.line.isNotBlank())
            require(e.line.codePointCount(0,e.line.length)<=if(e.kind=="atmosphere")35 else 160)
            if(e.actor=="user"){
                require(parent!=null && e.op in setOf("settle","correct") && e.evidence.isEmpty())
                if(e.op=="settle")require(e.kind=="thought")
            }else {
                require(e.evidence.isNotEmpty())
                when(e.kind){
                    "atmosphere"->require(e.slot==0 && (e.tone==null || e.tone in InnerEvents.tones) && e.op=="set" && parent==null && e.topic==null)
                    "moment"->require(e.slot==3 && e.op=="set" && parent==null && e.topic==null && e.tone==null)
                    "thought"->{
                        require(e.slot in 1..2 && e.topic in setOf("spark","care","knot","promise") && e.tone==null)
                        require(if(parent==null)e.op=="create" else e.op in setOf("update","promote","settle"))
                        if(parent!=null)require(if(e.op=="promote")parent.topic=="spark" && e.topic!="spark" else e.topic==parent.topic)
                    }
                    else->error("未识别的内心事件")
                }
            }
            seen[e.id]=e
        }
        db.rawQuery("SELECT inner_care_event_id FROM companion_receipts WHERE role=? AND inner_care_event_id IS NOT NULL",arrayOf(role)).use{c->
            while(c.moveToNext())require(seen[c.getString(0)]?.let{it.kind=="thought" && it.topic!="spark" && it.op !in setOf("correct","settle")}==true)
        }
    }
}
