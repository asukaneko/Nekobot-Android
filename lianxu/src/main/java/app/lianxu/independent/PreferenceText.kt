package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import java.io.ByteArrayOutputStream

/** Keep each cursor row small, including when SQLite stores an entire graph as one TEXT. */
internal fun preferenceText(db:SQLiteDatabase,key:String):String? {
    val out=ByteArrayOutputStream()
    return if(preferenceChunks(db,key){out.write(it)})out.toString("UTF-8") else null
}

internal fun preferenceChunks(db:SQLiteDatabase,key:String,consume:(ByteArray)->Unit):Boolean {
    val sql="""WITH RECURSIVE parts(pos,size) AS (
        SELECT 1,length(CAST(value AS BLOB)) FROM preferences WHERE key=?
        UNION ALL SELECT pos+131072,size FROM parts WHERE pos+131072<=size)
        SELECT substr(CAST(p.value AS BLOB),pos,131072) FROM parts JOIN preferences p ON p.key=? ORDER BY pos"""
    return db.rawQuery(sql,arrayOf(key,key)).use{c->
        if(!c.moveToFirst())false else {
            do{if(!c.isNull(0))consume(c.getBlob(0))}while(c.moveToNext())
            true
        }
    }
}
