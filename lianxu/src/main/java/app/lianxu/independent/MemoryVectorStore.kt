package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.sqrt

/** Rebuildable cache. A SQLite row contains exactly one embedding. */
internal data class VectorIndexStatus(
    val configured:Boolean=false,
    val indexed:Int=0,
    val indexable:Int=0,
    val oversized:Int=0,
    val storageBytes:Long=0L,
    val modelLabel:String=""
) {
    val pending:Int get()=(indexable-indexed).coerceAtLeast(0)
    val fraction:Float get()=if(!configured||indexable<=0)if(configured)1f else 0f else (indexed.toFloat()/indexable).coerceIn(0f,1f)
}

internal object MemoryVectorStore {
    data class VectorPage(val rows:List<Pair<String,String>>,val nextAfter:String?=null)
    fun create(db:SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS memory_vectors(
            friend_id TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,
            memory_id TEXT NOT NULL, model TEXT NOT NULL, fingerprint TEXT NOT NULL,
            vector TEXT NOT NULL, PRIMARY KEY(friend_id,memory_id))""")
    }

    fun fingerprints(db:SQLiteDatabase, role:String, model:String):Map<String,String> =
        db.rawQuery("SELECT memory_id,fingerprint FROM memory_vectors WHERE friend_id=? AND model=?",arrayOf(role,model)).use { c ->
            buildMap { while(c.moveToNext()) put(c.getString(0),c.getString(1)) }
        }

    fun fingerprints(db:SQLiteDatabase, role:String, model:String, ids:Collection<String>):Map<String,String> {
        val wanted=ids.distinct();if(wanted.isEmpty())return emptyMap()
        return db.rawQuery("SELECT memory_id,fingerprint FROM memory_vectors WHERE friend_id=? AND model=? AND memory_id IN (${wanted.joinToString{"?"}})",
            (listOf(role,model)+wanted).toTypedArray()).use { c ->
            buildMap { while(c.moveToNext()) put(c.getString(0),c.getString(1)) }
        }
    }

    /** Primary-key lookup for one cached vector; fingerprint mismatch returns null. */
    fun get(db:SQLiteDatabase,role:String,model:String,memoryId:String,expectedFingerprint:String):String? =
        db.rawQuery("SELECT fingerprint,vector FROM memory_vectors WHERE friend_id=? AND memory_id=? AND model=?",
            arrayOf(role,memoryId,model)).use { c ->
            if(c.moveToFirst()&&c.getString(0)==expectedFingerprint)c.getString(1) else null
        }

    /**
     * Short read-only page keyed by memory_id cursor. Filters expected fingerprints while the caller's
     * short lock is held, returns raw Base64 vectors so decoding happens strictly outside the lock.
     */
    fun page(db:SQLiteDatabase,role:String,model:String,after:String?,expected:Map<String,String>,limit:Int=32):VectorPage {
        if(expected.isEmpty())return VectorPage(emptyList())
        var last:String?=null;var count=0
        val rows=ArrayList<Pair<String,String>>()
        db.rawQuery("SELECT memory_id,fingerprint,vector FROM memory_vectors WHERE friend_id=? AND model=? AND memory_id>? ORDER BY memory_id LIMIT ?",
            arrayOf(role,model,after.orEmpty(),limit.toString())).use { c ->
            while(c.moveToNext()) {
                val id=c.getString(0);last=id;count++
                if(expected[id]==c.getString(1))rows+=id to c.getString(2)
            }
        }
        return VectorPage(rows,if(count>=limit)last else null)
    }

    fun decodeVector(raw:String):DoubleArray? {
        val bytes=runCatching{Base64.getDecoder().decode(raw)}.getOrNull()?:return null
        if(bytes.isEmpty()||bytes.size%8!=0)return null
        val values=DoubleArray(bytes.size/8)
        return runCatching{ByteBuffer.wrap(bytes).asDoubleBuffer().get(values);values}.getOrNull()?.takeIf(MemoryVectorIndex::valid)
    }

    fun read(db:SQLiteDatabase, role:String, model:String, expected:Map<String,String>,checkActive:()->Unit={}):Map<String,DoubleArray> {
        if(expected.isEmpty()) return emptyMap()
        return db.rawQuery("SELECT memory_id,fingerprint,vector FROM memory_vectors WHERE friend_id=? AND model=?",arrayOf(role,model)).use { c ->
            buildMap {
                while(c.moveToNext()) {
                    checkActive()
                    val id=c.getString(0)
                    if(expected[id]!=c.getString(1)) continue
                    val bytes=Base64.getDecoder().decode(c.getString(2))
                    val values=DoubleArray(bytes.size / 8)
                    ByteBuffer.wrap(bytes).asDoubleBuffer().get(values)
                    if(bytes.size%8==0 && MemoryVectorIndex.valid(values)) put(id,values)
                }
            }
        }
    }

    fun put(db:SQLiteDatabase, role:String, memory:String, model:String, fingerprint:String, vector:DoubleArray) {
        val bytes=ByteBuffer.allocate(vector.size * 8)
        bytes.asDoubleBuffer().put(vector)
        db.execSQL("INSERT OR REPLACE INTO memory_vectors(friend_id,memory_id,model,fingerprint,vector) VALUES(?,?,?,?,?)",
            arrayOf(role,memory,model,fingerprint,Base64.getEncoder().encodeToString(bytes.array())))
    }

    /**
     * Score cached vectors one row at a time so a large memory set never keeps every
     * decoded embedding resident at once. Caller must already hold the query vector.
     */
    fun scoreStream(db:SQLiteDatabase, role:String, model:String, expected:Map<String,String>, queryVector:DoubleArray, checkActive:()->Unit={}):Map<String,Double> {
        if(expected.isEmpty()||!MemoryVectorIndex.valid(queryVector)) return emptyMap()
        val queryNorm=sqrt(queryVector.sumOf{it*it})
        if(!queryNorm.isFinite()||queryNorm<=0.0) return emptyMap()
        return db.rawQuery("SELECT memory_id,fingerprint,vector FROM memory_vectors WHERE friend_id=? AND model=?",arrayOf(role,model)).use { c ->
            val scores=linkedMapOf<String,Double>()
            while(c.moveToNext()) {
                checkActive()
                val id=c.getString(0)
                if(expected[id]!=c.getString(1)) continue
                val bytes=try{Base64.getDecoder().decode(c.getString(2))}catch(_:IllegalArgumentException){continue}
                if(bytes.size!=queryVector.size*8) continue
                val buffer=ByteBuffer.wrap(bytes).asDoubleBuffer()
                var dot=0.0;var norm2=0.0;var nonzero=false;var finite=true
                for(i in 0 until queryVector.size){
                    val value=buffer.get()
                    if(!value.isFinite()){finite=false;break}
                    if(value!=0.0)nonzero=true
                    dot+=value*queryVector[i];norm2+=value*value
                }
                if(!finite||!nonzero||!norm2.isFinite()||norm2<=0.0) continue
                val norm=sqrt(norm2)
                if(!norm.isFinite()||norm<=0.0) continue
                scores[id]=(dot/(norm*queryNorm)).coerceIn(0.0,1.0)
            }
            scores
        }
    }
}
