package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import java.util.UUID

internal data class InnerEvidence(val ref:SourceRef,val hash:String)
internal data class InnerEvent(val id:String,val segment:String,val slot:Int,val kind:String,val topic:String?,val op:String,
    val root:String?,val previous:String?,val actor:String,val tone:String?,val line:String,val at:Long,val recorded:Long,
    val evidence:List<InnerEvidence> = emptyList())
internal data class InnerView(val atmosphere:InnerEvent?,val thoughts:List<InnerEvent>,val traces:List<InnerEvent>){
    val current get()=listOfNotNull(atmosphere)+thoughts
}
internal enum class InnerPurpose { NOW, CHAT, WAKE }

internal object InnerEvents {
    const val DAY=86400000L
    val tones=setOf("MISSING","HAPPY","CALM","HURT","ANGRY","KNOT")
    fun schema(db:SQLiteDatabase){
        db.execSQL("""CREATE TABLE IF NOT EXISTS inner_events(role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,event_id TEXT NOT NULL,segment_id TEXT NOT NULL,
            slot INTEGER NOT NULL,kind TEXT NOT NULL,topic TEXT,op TEXT NOT NULL,target_event_id TEXT,prev_event_id TEXT,
            actor TEXT NOT NULL,tone TEXT,line TEXT NOT NULL,occurred_at INTEGER NOT NULL,recorded_at INTEGER NOT NULL,
            PRIMARY KEY(role,event_id),UNIQUE(role,segment_id,slot))""")
        db.execSQL("CREATE INDEX IF NOT EXISTS inner_kind ON inner_events(role,kind,occurred_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS inner_target ON inner_events(role,target_event_id)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS inner_evidence(role TEXT NOT NULL,event_id TEXT NOT NULL,user_message_id INTEGER NOT NULL,
            source_revision INTEGER NOT NULL,message_id INTEGER NOT NULL,side TEXT NOT NULL,source_hash TEXT NOT NULL,
            PRIMARY KEY(role,event_id,message_id),FOREIGN KEY(role,event_id) REFERENCES inner_events(role,event_id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS inner_source ON inner_evidence(role,user_message_id,source_revision)")
        val hasColumn=db.rawQuery("PRAGMA table_info(companion_receipts)",null).use{c->generateSequence{if(c.moveToNext())c.getString(1)else null}.any{it=="inner_care_event_id"}}
        if(!hasColumn)db.execSQL("ALTER TABLE companion_receipts ADD COLUMN inner_care_event_id TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS inner_use ON companion_receipts(role,inner_care_event_id)")
        db.execSQL("CREATE TABLE IF NOT EXISTS inner_legacy(role TEXT PRIMARY KEY REFERENCES friends(id) ON DELETE CASCADE,cutoff INTEGER NOT NULL,hidden INTEGER NOT NULL DEFAULT 0)")
    }
    fun markLegacy(db:SQLiteDatabase,role:String){
        val sources=db.rawQuery("SELECT proposal FROM companion_sources WHERE role=? AND committed=1",arrayOf(role)).use{c->
            generateSequence{if(c.moveToNext())c.getString(0)else null}.any{runCatching{com.google.gson.JsonParser.parseString(it).asJsonObject["relationInput"]?.isJsonObject==true}.getOrDefault(false)}
        }
        val history=RelationStorage.read(db,role)
        if(sources || history!=RelationHistory())db.execSQL("INSERT OR IGNORE INTO inner_legacy(role,cutoff) SELECT ?,MAX(?,COALESCE(MAX(created),0)) FROM messages WHERE friend_id=?",arrayOf<Any>(role,AppServices.companionClock(),role))
    }
    fun insert(db:SQLiteDatabase,role:String,e:InnerEvent){
        db.insertOrThrow("inner_events",null,ContentValues().apply{
            put("role",role);put("event_id",e.id);put("segment_id",e.segment);put("slot",e.slot);put("kind",e.kind);put("topic",e.topic)
            put("op",e.op);put("target_event_id",e.root);put("prev_event_id",e.previous);put("actor",e.actor);put("tone",e.tone)
            put("line",e.line);put("occurred_at",e.at);put("recorded_at",e.recorded)
        })
        for(p in e.evidence)db.execSQL("INSERT INTO inner_evidence VALUES(?,?,?,?,?,'user',?)",
            arrayOf<Any>(role,e.id,p.ref.turnId,p.ref.version,p.ref.turnId,p.hash))
    }
    // Only evidence referenced by events is read. A broken LEFT JOIN invalidates the whole event.
    fun validRows(db:SQLiteDatabase,role:String, quotes:MutableMap<SourceRef,DiaryQuote>?=null):List<InnerEvent>{
        val invalid=mutableSetOf<String>()
        val proofs=mutableMapOf<String,MutableList<InnerEvidence>>()
        db.rawQuery("""SELECT e.event_id,e.user_message_id,e.source_revision,e.source_hash,m.body,m.created
            FROM inner_evidence e LEFT JOIN chat_turns t ON t.friend_id=e.role AND t.user_message_id=e.user_message_id AND t.source_revision=e.source_revision
            LEFT JOIN message_state u ON u.message_id=t.user_message_id LEFT JOIN message_state a ON a.message_id=t.assistant_message_id
            LEFT JOIN companion_blocks b ON b.role=e.role AND b.source_id IN(t.user_message_id,t.assistant_message_id)
            LEFT JOIN messages m ON m.id=t.user_message_id AND m.friend_id=e.role AND m.mine=1 AND m.id=e.message_id AND e.side='user'
            AND COALESCE(u.deleted,0)=0 AND COALESCE(a.deleted,0)=0 AND b.source_id IS NULL WHERE e.role=?""",arrayOf(role)).use{c->
            while(c.moveToNext()){
                val id=c.getString(0)
                if(c.isNull(4)||RelationshipBackup.hash(c.getString(4))!=c.getString(3))invalid+=id
                else {
                    val ref=SourceRef(role,c.getLong(1),c.getLong(2))
                    proofs.getOrPut(id){mutableListOf()}+=InnerEvidence(ref,c.getString(3))
                    quotes?.put(ref,DiaryQuote(c.getString(4),c.getLong(5)))
                }
            }
        }
        return db.rawQuery("SELECT event_id,segment_id,slot,kind,topic,op,target_event_id,prev_event_id,actor,tone,line,occurred_at,recorded_at FROM inner_events WHERE role=? ORDER BY occurred_at,event_id",arrayOf(role)).use{c->buildList{
            while(c.moveToNext()){
                val id=c.getString(0);val p=proofs[id].orEmpty()
                if(id !in invalid && (p.isNotEmpty() || c.getString(8)=="user"))add(InnerEvent(id,c.getString(1),c.getInt(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7),c.getString(8),c.getString(9),c.getString(10),c.getLong(11),c.getLong(12),p))
            }
        }}
    }
    fun project(rows:List<InnerEvent>,purpose:InnerPurpose,now:Long):InnerView{
        val removed=rows.filter{it.actor=="user" && it.op=="correct"}.mapNotNull{it.previous}.toSet()
        val heads=linkedMapOf<String,InnerEvent>()
        for(e in rows.sortedWith(compareBy({it.at},{it.id}))){
            if(e.id in removed || e.op=="correct")continue
            val root=e.root
            if(root==null)heads[e.id]=e
            else {
                val prior=heads[root] ?: continue
                if(prior.id==e.previous)heads[root]=e.copy(evidence=(prior.evidence+e.evidence).distinct())
            }
        }
        val latest=heads.values.sortedWith(compareByDescending<InnerEvent>{it.at}.thenByDescending{it.id})
        return InnerView(latest.firstOrNull{it.kind=="atmosphere" && now-it.at in 0 until DAY},
            latest.filter{it.kind=="thought" && it.op!="settle" && (it.topic!="spark" || purpose==InnerPurpose.NOW && now-it.at in 0 until 2*DAY)},
            if(purpose==InnerPurpose.NOW)latest.filter{it.kind=="moment" || it.op=="settle"}else emptyList())
    }
    fun view(db:SQLiteDatabase,role:String,purpose:InnerPurpose,now:Long):InnerView =
        if(db.inTransaction())project(validRows(db,role),purpose,now) else db.transaction{project(validRows(db,role),purpose,now)}
    fun chatReferences(view:InnerView,query:String,now:Long):List<Pair<InnerEvent,String>> {
        val related=view.thoughts.map { it to MemoryRecall.relevance(query,it.line) }.filter{it.second>=AdaptiveContext.MIN_RELEVANCE}
            .sortedByDescending{it.second}.take(2).map{it.first}
        return (listOfNotNull(view.atmosphere)+related).map { it to material(it,now) }
    }
    fun material(event:InnerEvent,now:Long)="[段后回味 · 截至${ExperiencePresentation.at(event.at,now)}，非实时事实，以最新原话为准]\n${event.line}"
    fun edit(db:SQLiteDatabase,role:String,id:String,op:String,now:Long):Boolean{
        require(op=="correct"||op=="settle")
        val rows=validRows(db,role)
        val view=project(rows,InnerPurpose.NOW,now)
        val visible=view.current+view.traces
        val prior=visible.find{it.id==id} ?: if(op=="correct" && visible.any{it.root==id})
            rows.firstOrNull{it.id==id && it.root==null} ?: return false
        else return false
        if(op=="settle" && prior !in view.thoughts)return false
        val key=UUID.randomUUID().toString()
        insert(db,role,prior.copy(id=key,segment=key,slot=0,op=op,root=prior.root?:prior.id,previous=id,
            actor="user",at=maxOf(now,prior.at+1),recorded=now,evidence=emptyList(),line=if(op=="settle")prior.line else ""))
        return true
    }
}

internal suspend fun CompanionRepository.innerWorld(role:String,purpose:InnerPurpose=InnerPurpose.NOW)=ProcessingRepository(store).read{db->
    InnerEvents.view(db,role,purpose,clock())
}
internal suspend fun CompanionRepository.editInner(role:String,id:String,op:String)=ProcessingRepository(store).tx{db->
    InnerEvents.edit(db,role,id,op,clock())
}.also{if(it)CompanionRuntime.changed()}
internal suspend fun CompanionRepository.legacyInner(role:String,includeHidden:Boolean=false)=ProcessingRepository(store).read{db->
    db.rawQuery("SELECT cutoff,hidden FROM inner_legacy WHERE role=?",arrayOf(role)).use{c->
        if(c.moveToFirst() && (includeHidden||c.getInt(1)==0))relationship(db,role,c.getLong(0),readOnly=true) else null
    }
}
internal suspend fun CompanionRepository.hideLegacyInner(role:String,hidden:Boolean)=ProcessingRepository(store).tx{db->
    db.execSQL("UPDATE inner_legacy SET hidden=? WHERE role=?",arrayOf<Any>(if(hidden)1 else 0,role))
}.also{CompanionRuntime.changed()}
