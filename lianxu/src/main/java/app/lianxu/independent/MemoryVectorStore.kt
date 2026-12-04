package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import java.nio.ByteBuffer
import java.util.Base64

/** Rebuildable cache. A SQLite row contains exactly one embedding. */
internal object MemoryVectorStore {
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
}
