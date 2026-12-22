package app.lianxu.independent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

internal object ChatReplyNotifications {
    /** Test-only switch to simulate a disabled notification channel; production leaves it null. */
    @Volatile internal var pacedNotificationGateForTest: (() -> Boolean)? = null

    fun matchesRole(tag: String?, role: String?, expected: String) = MessageNotifications.isChild(tag,TAG) && role == expected

    fun cancelForRole(context: Context, roleId: String) = MessageNotifications.cancelForRole(context,roleId)

    const val TAG = "lianxu-chat-reply"
    const val PACED_TAG = "$TAG-bubble-paced:"

    /** Keep the notification IDs and click intent stable while the durable reply is being delivered. */
    class Paced(private val store:Store,private val turn:ChatTurn) {
        private val context=store.applicationContext
        private val manager=context.getSystemService(NotificationManager::class.java)
        private val role=turn.friendId
        private val tag="$PACED_TAG${turn.id}:${turn.attempt}:"
        private val id=turn.userMessageId.toInt()
        private val startedAt=System.currentTimeMillis()
        private var appearance:Pair<String?,android.graphics.Bitmap?>?=null
        var submitted=false
            private set

        /** Returns true only when a notification was actually posted (so its bubble is now user-visible). */
        suspend fun post(index:Int,body:String,more:Boolean,stillAway:suspend()->Boolean):Boolean {
            if(pacedNotificationGateForTest?.invoke()==false)return false
            if(!manager.areNotificationsEnabled())return false
            MessageNotifications.ensureChannel(manager)
            if(manager.getNotificationChannel(CompanionNotifications.CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)return false
            val (name,bitmap)=appearance ?: withContext(Dispatchers.IO) {
                store.friends().find { it.id==role }?.name to MessageNotifications.roleAvatar(store,role)
            }.also { appearance=it }
            if(!stillAway())return false
            val pending=intent(turn.userMessageId)
            fun builder(text:String)=MessageNotifications.builder(context,role,turn.userMessageId,name,pending,bitmap,text)
                .setWhen(startedAt+index)
            val child=builder(body).setSortKey(MessageNotifications.sortKey(turn.userMessageId,index))
                .setGroupAlertBehavior(if(submitted)Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_CHILDREN).build()
            val grouped=more || manager.activeNotifications.any { MessageNotifications.isMessage(it)&&MessageNotifications.role(it)==role }
            val summary=if(grouped) builder("角色发来新消息").setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).build() else null
            MessageNotifications.postPaced(manager,role,tag+index,id,child,summary)
            submitted=true
            return true
        }

        fun finish(messageId:Long) {
            // FLAG_UPDATE_CURRENT updates the intent shared by the children and summary without re-enqueuing them.
            intent(messageId)
        }

        private fun intent(messageId:Long):PendingIntent {
            val open=LianxuActivity.createIntent(context).apply {
                data=Uri.Builder().scheme("lianxu").authority("chat-reply").appendPath(tag).build()
                flags=Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(CompanionNotifications.ROLE,role)
                putExtra(CompanionNotifications.MESSAGE,messageId)
            }
            return PendingIntent.getActivity(context,id,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }

    suspend fun post(store: Store, turn: ChatTurn, messageId: Long, reading: ((String) -> Boolean)?): LocalResult {
        return post(store,turn.friendId,turn.id,messageId,reading)
    }

    suspend fun post(store:Store,role:String,anchor:String,messageId:Long,reading:((String)->Boolean)?):LocalResult {
        val context = store.applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return LocalResult.APP_DISABLED
        val channel = CompanionNotifications.CHANNEL
        MessageNotifications.ensureChannel(manager)
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return LocalResult.CHANNEL_DISABLED

        val open = LianxuActivity.createIntent(context).apply {
            data = Uri.Builder().scheme("lianxu").authority("chat-reply").appendPath(anchor).build()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(CompanionNotifications.ROLE, role)
            putExtra(CompanionNotifications.MESSAGE, messageId)
        }
        val pending = PendingIntent.getActivity(context, messageId.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val message = store.message(messageId)?.takeIf { it.friendId == role && !it.deleted } ?: return LocalResult.NO_SAVED_MESSAGE
        val name = store.friends().find { it.id == role }?.name
        val notification = MessageNotifications.build(store, message, name, pending)
        val result=withContext(Dispatchers.Main.immediate) {
            if (reading?.invoke(role) == true) LocalResult.VISIBLE else {
                MessageNotifications.post(manager,TAG,message,notification)
                LocalResult.SUBMITTED
            }
        }
        if(result==LocalResult.SUBMITTED && store.message(messageId)!=message){
            MessageNotifications.cancelMessages(store,role,setOf(messageId))
            return LocalResult.NO_SAVED_MESSAGE
        }
        return result
    }
}


/** Keep visibility checks on both sides of the durable message lookup, as on the UI path. */
internal suspend fun savedReplyNotification(turn: ChatTurn, reading: ((String) -> Boolean)?,
    savedId: suspend () -> Long?, post: suspend (Long) -> LocalResult, onPostError: (Exception) -> Unit) {
    LocalStep.SAVED_REPLY.observe(turn, result = { it }) {
        if (reading == null) return@observe LocalResult.VISIBILITY_UNAVAILABLE
        if (reading(turn.friendId)) return@observe LocalResult.VISIBLE
        try {
            val id = savedId() ?: return@observe LocalResult.NO_SAVED_MESSAGE
            if (reading(turn.friendId)) LocalResult.VISIBLE else post(id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            onPostError(e)
            LocalResult.forFailure(e)
        }
    }
}
