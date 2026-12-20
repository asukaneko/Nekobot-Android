package app.lianxu.independent

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.nio.ByteBuffer
import java.security.MessageDigest

/** A received reply carries the digest and the wall-clock interval in which its references were valid. */
internal object ReferenceStamp {
    fun read(repo:ProcessingRepository,db:SQLiteDatabase,role:String,now:Long=System.currentTimeMillis(),
             memories:List<StoredMemory> = repo.memories(db,role),
             candidates:List<ProcessingRepository.Candidate> = repo.candidates(db,role)):String {
        var from=Long.MIN_VALUE
        var until=Long.MAX_VALUE
        fun expires(at:Long?) {
            if(at!=null) { if(at<=now)from=maxOf(from,at) else until=minOf(until,at) }
        }
        memories.forEach{expires(it.expiresAt)}
        candidates.forEach{expires(it.proposed.expiresAt)}
        return "v3:$from:$until:"+digest(repo,db,role,false)
    }

    fun current(repo:ProcessingRepository,db:SQLiteDatabase,role:String,stamp:String):Boolean {
        val parts=stamp.split(':',limit=4)
        if(parts.size!=4 || parts[0] !in setOf("v2","v3"))return false
        val now=System.currentTimeMillis()
        // Old v2 receipts keep their strict full-rules digest (including the two tool switches).
        return now>= (parts[1].toLongOrNull()?:return false) && now<(parts[2].toLongOrNull()?:return false) &&
            digest(repo,db,role,parts[0]=="v2")==parts[3]
    }

    /** Explicit validity deadline carried by a v2/v3 receipt, without touching SQLite. */
    fun until(stamp:String):Long? {
        val parts=stamp.split(':',limit=4)
        if(parts.size!=4 || parts[0] !in setOf("v2","v3"))return null
        return parts[2].toLongOrNull()?.takeIf{it!=Long.MAX_VALUE}
    }

    // Upgrade a persisted pre-v3 reply once, inside its restore transaction. v2 keeps strict
    // full-rules verification; older hashes match the original delimiters exactly.
    fun restore(repo:ProcessingRepository,db:SQLiteDatabase,role:String,saved:String):String? {
        if(saved.startsWith("v3:"))return saved
        if(saved.startsWith("v2:"))return if(current(repo,db,role,saved)) read(repo,db,role) else null
        val hash=MessageDigest.getInstance("SHA-256")
        fun add(text:String){hash.update(text.toByteArray())}
        fun <T> joined(values:List<T>,text:(T)->String){
            values.forEachIndexed{i,value->if(i>0)add(", ");add(text(value))}
        }
        add(repo.memoryRules(db).toString());add(repo.policy(db,role).first.coreGoal.toString())
        val now=System.currentTimeMillis()
        val values=repo.memories(db,role);val pending=repo.candidates(db,role)
        val upgraded=read(repo,db,role,now,values,pending)
        joined(values){it.json().toString()};joined(pending){it.id+it.proposed.json()}
        joined(repo.usableMemories(db,role,values,pending)){it.id+"@"+it.version}
        if(!preferenceChunks(db,MemoryAssociations.key(role)){hash.update(it)})add("[]")
        var first=true
        db.rawQuery("""SELECT t.user_message_id FROM chat_turns t ${ProcessingRepository.SOURCE_JOINS}
            WHERE ${ProcessingRepository.VALID_SOURCE} AND t.user_message_id>0 ORDER BY t.user_message_id""",arrayOf(role)).use{c->
            while(c.moveToNext()){
                val id=c.getLong(0)
                repo.sources(db,role,id-1,id).forEach{source->
                    if(!first)add(", ");first=false;add(source.json().toString())
                }
            }
        }
        val legacy=hash.digest().hexDigest()
        return if(saved==legacy)upgraded else null
    }

    private fun digest(repo:ProcessingRepository,db:SQLiteDatabase,role:String,includeToolSwitches:Boolean):String {
        val hash=MessageDigest.getInstance("SHA-256")
        val number=ByteBuffer.allocate(8)
        fun integer(n:Long){number.putLong(0,n);hash.update(number.array())}
        fun bytes(value:ByteArray){integer(value.size.toLong());hash.update(value)}
        fun rows(sql:String){
            db.rawQuery(sql,arrayOf(role)).use{c->
                integer(c.columnCount.toLong())
                while(c.moveToNext()){
                    hash.update(1.toByte())
                    for(i in 0 until c.columnCount){
                        val type=c.getType(i)
                        hash.update(type.toByte())
                        when(type){
                            Cursor.FIELD_TYPE_NULL->Unit
                            Cursor.FIELD_TYPE_INTEGER->integer(c.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT->integer(c.getDouble(i).toBits())
                            Cursor.FIELD_TYPE_BLOB->bytes(c.getBlob(i))
                            Cursor.FIELD_TYPE_STRING->bytes(c.getString(i).toByteArray())
                        }
                    }
                }
                hash.update(0.toByte())
            }
        }
        val ruleState=repo.memoryRules(db)
        // v2 hashed the original Pair.toString() (rules + rules version); v3 strips only the two switches.
        val rulesText=if(includeToolSwitches) ruleState.toString()
            else ruleState.first.copy(proactiveRecall=false,immediateWrite=false).toString()
        bytes(rulesText.toByteArray())
        integer(repo.policy(db,role).first.coreGoal.toLong())
        // The ledger increments source_revision on edits to either side. Only eligible sources
        // enter the stamp, so persisting a prefix on the pending reply cannot invalidate itself.
        rows("""SELECT t.id,t.user_message_id,t.assistant_message_id,t.source_revision,t.source_zone,u.created,a.created,
                COALESCE(us.revision,1),COALESCE(ats.revision,1),
                EXISTS(SELECT 1 FROM memory_retired r WHERE r.friend_id=t.friend_id AND r.source_user_id=t.user_message_id AND r.source_version=t.source_revision)
            FROM chat_turns t JOIN messages u ON u.id=t.user_message_id LEFT JOIN messages a ON a.id=t.assistant_message_id
            ${ProcessingRepository.SOURCE_JOINS} WHERE ${ProcessingRepository.VALID_SOURCE} AND t.user_message_id>0 ORDER BY t.user_message_id""")
        rows("SELECT id,version,valid,json FROM memory_current WHERE friend_id=? ORDER BY id")
        rows("SELECT id,target_id,json FROM memory_candidates WHERE friend_id=? AND resolved=0 ORDER BY created,id")
        val eligible="""WITH eligible AS (SELECT t.friend_id,t.user_message_id,t.source_revision FROM chat_turns t
            ${ProcessingRepository.SOURCE_JOINS} WHERE ${ProcessingRepository.VALID_SOURCE} AND t.user_message_id>0)"""
        rows("""$eligible SELECT i.message_id,i.path,i.mime,i.hash,i.width,i.height,i.revision,i.storage_kind
            FROM chat_images i JOIN eligible e ON e.friend_id=i.friend_id AND e.user_message_id=i.message_id ORDER BY i.message_id""")
        rows("""$eligible SELECT o.id,o.message_id,o.source_revision,o.image_hash,o.question_message_id,o.question_revision,o.body
            FROM image_observations o JOIN eligible q ON q.friend_id=o.friend_id AND q.user_message_id=o.question_message_id AND q.source_revision=o.question_revision
            JOIN chat_images i ON i.friend_id=o.friend_id AND i.message_id=o.message_id AND i.hash=o.image_hash
            JOIN eligible origin ON origin.friend_id=o.friend_id AND origin.user_message_id=o.message_id AND origin.source_revision=o.source_revision
            ORDER BY o.question_message_id,o.created,o.id""")
        preferenceChunks(db,MemoryAssociations.key(role)){hash.update(it)}
        return hash.digest().hexDigest()
    }
}
