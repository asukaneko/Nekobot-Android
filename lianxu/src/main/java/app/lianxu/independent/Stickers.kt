package app.lianxu.independent

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID

data class StickerEntry(val id:String,val hash:String,val info:StickerInfo,val label:String,val origin:String,val version:Long)
data class StickerSnapshot(val hash:String,val label:String,val origin:String,val textOnly:Boolean=false) {
    val summary get()=if(label.isEmpty()) "[表情]" else "[表情：$label]"
    val context get()=if(label.isEmpty()) "用户发了一张未标注表情包，画面内容未知" else "用户发了一张表情包，发送时标签：$label"
}
internal object Stickers {
    const val PIN_PREFIX="pending-sticker:"
    private val digestPattern=Regex("[a-f0-9]{64}")
    fun create(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sticker_assets(hash TEXT PRIMARY KEY NOT NULL,mime TEXT NOT NULL,bytes INTEGER NOT NULL,width INTEGER NOT NULL,height INTEGER NOT NULL,frames INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS sticker_library(id TEXT PRIMARY KEY NOT NULL,hash TEXT UNIQUE NOT NULL REFERENCES sticker_assets(hash),rank INTEGER NOT NULL,label TEXT NOT NULL,origin TEXT NOT NULL,version INTEGER NOT NULL,created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS message_stickers(message_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,position INTEGER NOT NULL,friend_id TEXT NOT NULL REFERENCES friends(id),mine INTEGER NOT NULL,hash TEXT NOT NULL REFERENCES sticker_assets(hash),label TEXT NOT NULL,origin TEXT NOT NULL,text_only INTEGER NOT NULL,PRIMARY KEY(message_id,position))")
        db.execSQL("CREATE INDEX IF NOT EXISTS sticker_by_hash ON message_stickers(hash)")
        db.execSQL("CREATE INDEX IF NOT EXISTS sticker_by_role ON message_stickers(friend_id,message_id)")
    }
    fun directory(store:Store)=File(store.applicationContext.filesDir,"lianxu-stickers/"+stableDigest(store.databaseName))
    fun file(store:Store,hash:String):File {
        require(digestPattern.matches(hash));return File(directory(store),hash)
    }
    fun <T> transaction(db:SQLiteDatabase,block:()->T):T {
        db.beginTransaction()
        try { val value=block();db.setTransactionSuccessful();return value }finally{db.endTransaction()}
    }
    fun stage(store:Store,input:InputStream,valid:()->Unit={},consume:(File,String,StickerInfo)->Unit) {
        val dir=directory(store);check(dir.mkdirs() || dir.isDirectory)
        val tmp=File.createTempFile("lianxu-sticker-import-",".tmp",store.applicationContext.cacheDir)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            FileOutputStream(tmp).use { out ->
                val buffer=ByteArray(65536);var total=0L
                while(true){valid();val n=input.read(buffer);if(n<0)break;total+=n
                    require(total<=StickerMedia.MAX_BYTES){"表情文件超过 20 MB"}
                    out.write(buffer,0,n);digest.update(buffer,0,n)
                }
            }
            consume(tmp,digest.digest().joinToString(""){"%02x".format(it)},StickerMedia.inspect(tmp))
        }finally{tmp.delete()}
    }
    /** Caller owns a SQLite write transaction. File publication precedes every committed reference. */
    fun publish(store:Store,db:SQLiteDatabase,tmp:File,hash:String,info:StickerInfo) {
        check(db.inTransaction())
        val target=file(store,hash);val size=tmp.length()
        if(!target.isFile || target.length()!=size || ImageSource(target).hash()!=hash) {
            // Hash checking and backup preview only read the staged file. A newly published original must be durable before its database reference commits.
            java.io.RandomAccessFile(tmp,"rw").use { it.fd.sync() }
            Files.move(tmp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            val dir=android.system.Os.open(target.parent,android.system.OsConstants.O_RDONLY,0)
            try { android.system.Os.fsync(dir) }finally { android.system.Os.close(dir) }
        }
        require(target.length()==size)
        db.execSQL("INSERT OR IGNORE INTO sticker_assets VALUES(?,?,?,?,?,?)",arrayOf<Any>(hash,info.mime,size,info.width,info.height,info.frames))
    }
    fun add(store:Store,input:InputStream):Boolean {
        var inserted=false
        stage(store,input){tmp,hash,info->
            val db=store.writableDatabase
            transaction(db){
                publish(store,db,tmp,hash,info)
                val changes=db.compileStatement("INSERT OR IGNORE INTO sticker_library SELECT ?,?,COALESCE(MIN(rank),0)-1,'','',1,? FROM sticker_library")
                changes.use { it.bindString(1,UUID.randomUUID().toString());it.bindString(2,hash);it.bindLong(3,System.currentTimeMillis());inserted=it.executeInsert()!=-1L }
            }
        }
        return inserted
    }
    fun list(db:SQLiteDatabase):List<StickerEntry> = db.rawQuery("SELECT l.id,l.hash,a.mime,a.width,a.height,a.frames,l.label,l.origin,l.version FROM sticker_library l JOIN sticker_assets a ON l.hash=a.hash ORDER BY rank,id",null).use { c->
        buildList { while(c.moveToNext())add(StickerEntry(c.getString(0),c.getString(1),StickerInfo(c.getString(2),c.getInt(3),c.getInt(4),c.getInt(5)),c.getString(6),c.getString(7),c.getLong(8))) }
    }
    fun update(db:SQLiteDatabase,item:StickerEntry,value:String,auto:Boolean=false):Boolean {
        val label=value.trim();require(label.length<=240)
        return db.compileStatement("UPDATE sticker_library SET label=?,origin=?,version=version+1 WHERE id=? AND version=?"+if(auto)" AND label=''" else "").use {
            it.bindString(1,label);it.bindString(2,if(label.isEmpty())"" else if(auto)"model" else "manual");it.bindString(3,item.id);it.bindLong(4,item.version);it.executeUpdateDelete()==1
        }
    }
    fun move(db:SQLiteDatabase,ids:Set<String>)=transaction(db){
        val ordered=list(db);val sorted=ordered.filter { it.id in ids }+ordered.filterNot { it.id in ids }
        sorted.forEachIndexed { i,e->db.execSQL("UPDATE sticker_library SET rank=? WHERE id=?",arrayOf<Any>(i,e.id)) }
    }
    fun remove(store:Store,ids:Set<String>) {
        val db=store.writableDatabase
        transaction(db){ids.forEach { db.delete("sticker_library","id=?",arrayOf(it)) }}
        collect(store)
    }
    fun collect(store:Store) {
        val db=store.writableDatabase
        transaction(db){
            // A terminal call can overlap a library removal before its receipt reaches disk.
            db.execSQL("""DELETE FROM preferences WHERE key GLOB '$PIN_PREFIX*' AND NOT EXISTS
                (SELECT 1 FROM chat_turns t WHERE t.state='PENDING' AND key='$PIN_PREFIX'||t.id||':'||t.attempt)""")
            db.execSQL("DELETE FROM sticker_assets WHERE NOT EXISTS(SELECT 1 FROM sticker_library WHERE hash=sticker_assets.hash) AND NOT EXISTS(SELECT 1 FROM message_stickers WHERE hash=sticker_assets.hash) AND NOT EXISTS(SELECT 1 FROM preferences WHERE key GLOB '$PIN_PREFIX*' AND value=sticker_assets.hash) AND NOT EXISTS(SELECT 1 FROM received_chat_replies WHERE instr(payload,sticker_assets.hash)>0)")
            val live=db.rawQuery("SELECT hash FROM sticker_assets",null).use { c->buildSet{while(c.moveToNext())add(c.getString(0))} }
            directory(store).listFiles()?.filter{digestPattern.matches(it.name)&&it.name !in live}?.forEach{it.delete()}
        }
    }
    fun attach(db:SQLiteDatabase,role:String,message:Long,item:StickerSnapshot) {
        require(db.rawQuery("SELECT 1 FROM sticker_library WHERE hash=?",arrayOf(item.hash)).use{it.moveToFirst()}){"表情已从收藏移出"}
        db.execSQL("INSERT INTO message_stickers VALUES(?,0,?,1,?,?,?,?)",arrayOf<Any>(message,role,item.hash,item.label,item.origin,if(item.textOnly)1 else 0))
    }
    fun resolve(store:Store,turn:ChatTurn,entry:StickerEntry):StickerSnapshot? {
        val original=file(store,entry.hash)
        if(!original.isFile || runCatching { ImageSource(original).hash() }.getOrNull()!=entry.hash) return null
        val db=store.writableDatabase
        return transaction(db) {
            val item=db.rawQuery("""SELECT l.label,l.origin FROM sticker_library l,chat_turns t
                WHERE l.id=? AND l.hash=? AND l.version=? AND t.id=? AND t.friend_id=? AND t.attempt=? AND t.state='PENDING'""",
                arrayOf(entry.id,entry.hash,entry.version.toString(),turn.id,turn.friendId,turn.attempt.toString())).use { c ->
                if(c.moveToFirst() && c.getString(0).isNotBlank()) StickerSnapshot(entry.hash,c.getString(0).trim(),c.getString(1)) else null
            }
            if(item!=null) db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(pinKey(turn),entry.hash))
            item
        }
    }
    fun pinKey(turn:ChatTurn)="$PIN_PREFIX${turn.id}:${turn.attempt}"
    fun attachAssistant(db:SQLiteDatabase,role:String,message:Long,position:Int,item:StickerSnapshot) {
        require(item.label.isNotBlank() && position>=0)
        db.execSQL("INSERT INTO message_stickers VALUES(?,?,?,0,?,?,?,0)",arrayOf<Any>(message,position,role,item.hash,item.label,item.origin))
    }
    fun snapshotColumns(alias:String) = "$alias.hash,$alias.label,$alias.origin,$alias.text_only"
    fun readSnapshot(cursor:Cursor,start:Int):StickerSnapshot? =
        if(cursor.isNull(start)) null else StickerSnapshot(
            cursor.getString(start),cursor.getString(start+1),cursor.getString(start+2),cursor.getInt(start+3)!=0
        )
    fun snapshot(db:SQLiteDatabase,id:Long):StickerSnapshot? = db.rawQuery("SELECT ${snapshotColumns("st")} FROM message_stickers st WHERE message_id=?",arrayOf(id.toString())).use { c ->
        if(c.moveToFirst())readSnapshot(c,0) else null
    }
    fun info(db:SQLiteDatabase,hash:String)=db.rawQuery("SELECT mime,width,height,frames FROM sticker_assets WHERE hash=?",arrayOf(hash)).use{c->check(c.moveToFirst());StickerInfo(c.getString(0),c.getInt(1),c.getInt(2),c.getInt(3))}
}
