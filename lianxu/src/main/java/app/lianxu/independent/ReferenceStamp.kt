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
        return "v2:$from:$until:"+digest(repo,db,role)
    }

    fun current(repo:ProcessingRepository,db:SQLiteDatabase,role:String,stamp:String):Boolean {
        val parts=stamp.split(':',limit=4)
        if(parts.size!=4 || parts[0]!="v2")return false
        val now=System.currentTimeMillis()
        return now>= (parts[1].toLongOrNull()?:return false) && now<(parts[2].toLongOrNull()?:return false) &&
            digest(repo,db,role)==parts[3]
    }

    // Upgrade a persisted pre-v2 reply once, inside its restore transaction. Match the old
    // delimiters exactly, streaming each source instead of joining a character's entire history.
    fun restore(repo:ProcessingRepository,db:SQLiteDatabase,role:String,saved:String):String? {
        if(saved.startsWith("v2:"))return saved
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

    private fun digest(repo:ProcessingRepository,db:SQLiteDatabase,role:String):String {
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
        bytes(repo.memoryRules(db).toString().toByteArray())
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
