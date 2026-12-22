package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import com.google.gson.JsonArray
import com.google.gson.JsonObject

internal object StickerBackup {
    fun export(store:Store,db:SQLiteDatabase,root:JsonObject,files:MutableMap<String,BackupAssetSource>){
        val library=JsonArray()
        val hashes=linkedSetOf<String>()
        if(root["scope"].asString=="all"){
            db.rawQuery("SELECT id,hash,label,origin,version,created FROM sticker_library ORDER BY rank,id",null).use { rows->
                while(rows.moveToNext()){
                    val hash=rows.getString(1)
                    library.add(JsonObject().apply {
                        addProperty("id",rows.getString(0));addProperty("hash",hash);addProperty("label",rows.getString(2))
                        addProperty("origin",rows.getString(3));addProperty("version",rows.getLong(4));addProperty("created",rows.getLong(5))
                    })
                    hashes+=hash
                }
            }
        }
        root["roles"].asJsonArray.forEach{r->
            val tables=r.asJsonObject["tables"].asJsonObject
            val rows=tables["message_stickers"].asJsonArray
            if(rows.isEmpty)tables.remove("message_stickers") else rows.forEach{hashes+=it.asJsonObject["hash"].asString}
        }
        if(hashes.isEmpty())return
        val assets=JsonObject()
        for(hash in hashes){
            val f=Stickers.file(store,hash);require(f.isFile)
            val name="assets/"+files.size+".bin"
            files[name]=BackupAssetSource(f.length()){f.inputStream()}
            assets.addProperty(hash,name)
        }
        root.add("stickers",JsonObject().apply{add("assets",assets);add("library",library)})
    }

    fun validate(store:Store,root:JsonObject,files:Map<String,ByteArray>,used:MutableSet<String>,valid:()->Unit){
        val required=mutableSetOf<String>()
        for(role in root["roles"].asJsonArray){
            val r=role.asJsonObject;val tables=r["tables"].asJsonObject
            val rows=tables["message_stickers"]?.asJsonArray?:continue
            val messages=tables["messages"].asJsonArray.associate{it.asJsonObject.let{m->m["id"].asLong to m["mine"].asInt}}
            val seen=hashSetOf<Long>()
            val assistantTurns=tables["chat_turns"].asJsonArray.map { it.asJsonObject }
                .filter { !it["assistant_message_id"].isJsonNull }.associate { it["assistant_message_id"].asLong to it["id"].asString }
            val research by lazy { ResearchBackup.attachmentLayouts(tables, r["assets"].asJsonArray, files) }
            val bodies=tables["messages"].asJsonArray.associate { it.asJsonObject.let { m -> m["id"].asLong to m["body"].asString } }
            for(value in rows){
                val v=value.asJsonObject
                require(v.keySet()==setOf("message_id","position","friend_id","mine","hash","label","origin","text_only"))
                val message=v["message_id"].asLong;val position=v["position"].asInt
                val mine=v["mine"].asInt
                require(seen.add(message) && messages[message]==mine && mine in 0..1)
                if(mine==1) require(position==0) else {
                    val turn=assistantTurns[message]
                    val layout=if (turn != null) r["preferences"].asJsonObject[OrderedChatReply.PREFIX+turn]?.asString
                        else research.getValue(message)
                    val parts=OrderedChatReply.decode(bodies.getValue(message),layout)
                    require(position in 0..32000 && v["label"].asString.isNotBlank())
                    if(parts!=null) require(parts.getOrNull(position)?.sticker==true)
                }
                require(v["friend_id"].asString==r["character"].asJsonObject["id"].asString && v["text_only"].asInt in 0..1)
                label(v);required+=v["hash"].asString
            }
        }
        val block=root["stickers"]?.asJsonObject
        if(block==null){require(required.isEmpty());return}
        require(block.keySet()==setOf("assets","library"))
        val library=block["library"].asJsonArray
        require(root["scope"].asString=="all" || library.isEmpty)
        val ids=hashSetOf<String>();val hashes=hashSetOf<String>()
        for(value in library){
            val v=value.asJsonObject
            require(v.keySet()==setOf("id","hash","origin","label","version","created"))
            require(v["id"].asString.length in 1..80 && ids.add(v["id"].asString) && hashes.add(v["hash"].asString))
            require(RoleArchive.integer(v["version"])>0 && RoleArchive.integer(v["created"])>=0);label(v);required+=v["hash"].asString
        }
        val assets=block["assets"].asJsonObject
        require(assets.keySet()==required)
        for((hash,entry) in assets.entrySet()){
            valid();val name=entry.asString;require(used.add(name) && files.containsKey(name))
            require(BackupAssetIO.length(files,name) in 1..StickerMedia.MAX_BYTES)
            BackupAssetIO.open(files,name).use{input->Stickers.stage(store,input,valid){_,actual,_->require(actual==hash){"表情原件校验失败"}}}
        }
    }
    private fun label(v:JsonObject){
        val value=RoleArchive.text(v,"label",240,true)
        require(v["origin"].asString in if(value.isBlank())setOf("") else setOf("manual","model"))
    }
    fun restore(store:Store,db:SQLiteDatabase,root:JsonObject,files:Map<String,ByteArray>,replaceAll:Boolean,newFiles:MutableSet<String>,valid:()->Unit){
        if(replaceAll)db.delete("sticker_library",null,null)
        val block=root["stickers"]?.asJsonObject?:return
        for((hash,entry) in block["assets"].asJsonObject.entrySet()){
            valid();BackupAssetIO.open(files,entry.asString).use{input->Stickers.stage(store,input,valid){tmp,actual,info->
                require(actual==hash)
                // Record the missing file under the write lock, before publication can fail halfway.
                if (!Stickers.file(store,hash).exists()) newFiles.add(hash)
                Stickers.publish(store,db,tmp,hash,info)
            }}
        }
        var rank=db.rawQuery("SELECT COALESCE(MAX(rank),-1) FROM sticker_library",null).use{it.moveToFirst();it.getLong(0)}
        for(row in block["library"].asJsonArray){
            val v=row.asJsonObject
            val id=v["id"].asString
            val collision=db.rawQuery("SELECT 1 FROM sticker_library WHERE id=? AND hash<>?",arrayOf(id,v["hash"].asString)).use{it.moveToFirst()}
            db.execSQL("INSERT OR IGNORE INTO sticker_library VALUES(?,?,?,?,?,?,?)",arrayOf<Any>(if(collision)java.util.UUID.randomUUID().toString() else id,v["hash"].asString,++rank,v["label"].asString,v["origin"].asString,v["version"].asLong,v["created"].asLong))
        }
    }

    fun discardUncommittedFiles(store: Store, newFiles: Set<String>) {
        if (newFiles.isEmpty()) return
        val db = store.writableDatabase
        Stickers.transaction(db) {
            // A prior reference, or another writer that committed after rollback, owns the original.
            db.compileStatement("SELECT EXISTS(SELECT 1 FROM sticker_assets WHERE hash=?)").use { live ->
                for (hash in newFiles) {
                    live.bindString(1,hash)
                    if (live.simpleQueryForLong() == 0L) java.nio.file.Files.deleteIfExists(Stickers.file(store,hash).toPath())
                }
            }
        }
    }
}
