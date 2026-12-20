package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** 零数据库迁移：「发原图」按次授权随偏好表保存到 chat-image-original-v1:<turnId> = "1"。 */
internal object ChatImageOriginals {
    const val PREFIX="chat-image-original-v1:"
    fun key(turnId:String)=PREFIX+turnId
    fun set(db:SQLiteDatabase,turnId:String){db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",key(turnId));put("value","1")},SQLiteDatabase.CONFLICT_REPLACE)}
    fun isSet(db:SQLiteDatabase,turnId:String):Boolean=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key(turnId))).use{it.moveToFirst()&&it.getString(0)=="1"}
    /** 某条用户消息对应的轮次是否显式勾选了「发原图」。 */
    fun isSetForMessage(db:SQLiteDatabase,friendId:String,userMessageId:Long):Boolean{
        val turnId=db.rawQuery("SELECT id FROM chat_turns WHERE friend_id=? AND user_message_id=?",arrayOf(friendId,userMessageId.toString())).use{if(it.moveToFirst())it.getString(0)else return false}
        return isSet(db,turnId)
    }
}
