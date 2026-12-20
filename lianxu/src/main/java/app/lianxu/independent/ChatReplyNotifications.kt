package app.lianxu.independent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

internal object ChatReplyNotifications {
    fun matchesRole(tag: String?, role: String?, expected: String) = tag == TAG && role == expected

    fun cancelForRole(context: Context, roleId: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter {
            matchesRole(it.tag, it.notification.extras.getString(CompanionNotifications.ROLE), roleId)
        }.forEach { manager.cancel(it.tag, it.id) }
    }

    const val TAG = "lianxu-chat-reply"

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
        val message = store.message(messageId)?.takeIf { it.friendId == role } ?: return LocalResult.NO_SAVED_MESSAGE
        val name = store.friends().find { it.id == role }?.name
        val notification = MessageNotifications.build(store, message, name, pending)
        return withContext(Dispatchers.Main.immediate) {
            if (reading?.invoke(role) == true) LocalResult.VISIBLE else {
                manager.notify(TAG, messageId.toInt(), notification)
                LocalResult.SUBMITTED
            }
        }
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
