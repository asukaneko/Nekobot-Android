package app.lianxu.independent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.*
import android.os.Bundle
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object MessageNotifications {
    const val TEST_TAG = "lianxu-banner-test"
    const val TEST_ID = 10086
    const val TEST_TITLE = "恋叙 · 横幅测试"
    const val TEST_BODY = "看到顶部弹出这条消息，就说明悬浮横幅已经生效啦。"

    fun postTestBanner(context: android.content.Context): Boolean {
        if (!BannerNotificationStatus.read(context).canTest) return false
        val manager=context.getSystemService(NotificationManager::class.java)
        val open=LianxuActivity.createIntent(context).apply {
            flags=android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending=PendingIntent.getActivity(context,TEST_ID,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice=Notification.Builder(context,CompanionNotifications.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email).setLargeIcon(avatar(null))
            .setContentTitle(TEST_TITLE).setContentText(TEST_BODY).setStyle(Notification.BigTextStyle().bigText(TEST_BODY))
            .setAutoCancel(true).setOnlyAlertOnce(false).setContentIntent(pending)
            .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE).build()
        return try { manager.notify(TEST_TAG,TEST_ID,notice); true } catch (_:SecurityException) { false }
    }

    fun ensureChannel(manager: NotificationManager) {
        manager.createNotificationChannel(NotificationChannel(CompanionNotifications.CHANNEL, "角色新消息",
            NotificationManager.IMPORTANCE_HIGH).apply {
            description = "角色发来新消息时在顶部弹出横幅提醒"
            enableVibration(true)
            setShowBadge(true)
        })
        runCatching { manager.deleteNotificationChannel("lianxu_companion_messages") }
    }

    fun preview(text: String, image: Boolean) =
        text.replace(Regex("""(?:\r?\n[ \t]*){2,}"""), "\n").trim().ifEmpty {
            if (image) "发来了一张图片" else "收到新消息"
        }

    const val MAX_BUBBLES=8
    private const val SUMMARY_TAG="lianxu-role-summary:"

    fun bubbles(message:Message,layout:String?):List<String> {
        val parts=OrderedChatReply.forMessage(message,layout)
        val texts=parts?.map{if(it.sticker)requireNotNull(message.sticker).summary else it.text}
            ?:listOfNotNull("发来了一张图片".takeIf{message.image!=null})+ChatBubbleSegments.split(message.text)
        val visible=texts.ifEmpty{listOf(preview(message.searchText,message.image!=null))}
        return if(visible.size<=MAX_BUBBLES)visible
            else visible.take(MAX_BUBBLES-1)+visible.drop(MAX_BUBBLES-1).joinToString("\n")
    }

    internal fun isChild(tag:String?,base:String)=tag==base || tag?.startsWith("$base-bubble-")==true
    internal fun isMessage(notice:StatusBarNotification)=
        isChild(notice.tag,ChatReplyNotifications.TAG)||isChild(notice.tag,CompanionNotifications.TAG)
    internal fun role(notice:StatusBarNotification)=notice.notification.extras.getString(CompanionNotifications.ROLE)
    internal fun messageId(notice:StatusBarNotification)=
        notice.notification.extras.getLong(CompanionNotifications.MESSAGE,notice.id.toLong())

    private fun isPaced(notice:StatusBarNotification)=notice.tag?.startsWith(ChatReplyNotifications.PACED_TAG)==true

    // Paced notifications keep their original user-message anchor. The reply ID may be created later.
    suspend fun targetMessageId(store:Store,notice:StatusBarNotification):Long {
        val anchor=messageId(notice)
        if(!isPaced(notice))return anchor
        return withContext(Dispatchers.IO){
            store.readableDatabase.rawQuery("SELECT assistant_message_id FROM chat_turns WHERE user_message_id=? AND friend_id=?",
                arrayOf(anchor.toString(),role(notice).orEmpty())).use { cursor ->
                if(cursor.moveToFirst()&&!cursor.isNull(0))cursor.getLong(0) else anchor
            }
        }
    }

    private fun group(role:String)="lianxu-role-$role"
    private fun childTag(base:String,index:Int)=if(index==0)base else "$base-bubble-$index"

    data class Batch(val children:List<Notification>,val summary:Notification)

    suspend fun build(store: Store, message: Message, name: String?, pending: PendingIntent):Batch = withContext(Dispatchers.IO) {
        val layout=store.readableDatabase.rawQuery("""SELECT p.value FROM chat_turns t JOIN preferences p
            ON p.key=?||t.id WHERE t.friend_id=? AND t.assistant_message_id=?""",
            arrayOf(OrderedChatReply.PREFIX,message.friendId,message.id.toString())).use{if(it.moveToFirst())it.getString(0)else null}
        val bodies=bubbles(message,layout)
        val bitmap = roleAvatar(store,message.friendId)
        fun notification(body:String)=builder(store.applicationContext,message.friendId,message.id,name,pending,bitmap,body)
        val children=bodies.mapIndexed{index,body->notification(body)
            .setWhen(message.created+index)
            .setSortKey(sortKey(message.id,index))
            .setGroupAlertBehavior(if(index==bodies.lastIndex)Notification.GROUP_ALERT_CHILDREN else Notification.GROUP_ALERT_SUMMARY)
            .build()}
        val summary=notification("角色发来新消息").setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).setWhen(message.created+bodies.lastIndex).build()
        Batch(children,summary)
    }

    suspend fun roleAvatar(store:Store,role:String):Bitmap? = runCatching {
        val bytes = RoleAssets(ProcessingRepository(store)).avatar(role)?.bytes
        avatar(bytes?.let { decodeAvatar(it, 128) })
    }.getOrNull()

    fun sortKey(id:Long,index:Int)=id.toString().padStart(19,'0')+"-"+index.toString().padStart(2,'0')

    fun builder(context:Context,role:String,id:Long,name:String?,pending:PendingIntent,bitmap:Bitmap?,body:String)=
        Notification.Builder(context, CompanionNotifications.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setLargeIcon(bitmap)
            .setContentTitle(name?.takeIf { it.isNotBlank() } ?: "恋叙")
            .setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(true).setGroup(group(role))
            .addExtras(Bundle().apply {
                putString(CompanionNotifications.ROLE,role)
                putLong(CompanionNotifications.MESSAGE,id)
            })

    @Synchronized fun postPaced(manager:NotificationManager,role:String,tag:String,id:Int,child:Notification,summary:Notification?) {
        val summaryTag=SUMMARY_TAG+role
        if(summary!=null && manager.activeNotifications.none{it.tag==summaryTag})manager.notify(summaryTag,0,summary)
        manager.notify(tag,id,child)
    }

    @Synchronized fun post(manager:NotificationManager,base:String,message:Message,batch:Batch) {
        val role=message.friendId
        val id=message.id.toInt()
        val active=manager.activeNotifications
        if(batch.children.size>1 || active.any{isMessage(it)&&role(it)==role&&messageId(it)!=message.id})
            manager.notify(SUMMARY_TAG+role,0,batch.summary)
        val tags=batch.children.indices.map{childTag(base,it)}
        batch.children.forEachIndexed{index,notice->manager.notify(tags[index],id,notice)}
        active.filter{isChild(it.tag,base)&&messageId(it)==message.id&&it.tag !in tags}
            .forEach{manager.cancel(it.tag,it.id)}
    }

    fun cancelForRole(context:Context,role:String) {
        val manager=context.getSystemService(NotificationManager::class.java)
        cancel(manager){role(it)==role}
    }

    suspend fun cancelMessages(store:Store,role:String,ids:Set<Long>) {
        val manager=store.applicationContext.getSystemService(NotificationManager::class.java)
        val pacedAnchors=manager.activeNotifications.filter { isPaced(it)&&role(it)==role }.distinctBy(::messageId)
            .filter { targetMessageId(store,it) in ids }.mapTo(hashSetOf(),::messageId)
        cancel(manager){role(it)==role&&(messageId(it) in ids || isPaced(it)&&messageId(it) in pacedAnchors)}
    }

    @Synchronized fun cancel(manager:NotificationManager,remove:(StatusBarNotification)->Boolean) {
        val (removed,remaining)=manager.activeNotifications.filter(::isMessage).partition(remove)
        removed.forEach{manager.cancel(it.tag,it.id)}
        val roles=remaining.mapNotNull(::role).toSet()
        // Removing an Android group summary can remove its children as well. Only remove empty groups.
        manager.activeNotifications.filter{it.tag?.startsWith(SUMMARY_TAG)==true&&role(it) !in roles}
            .forEach{manager.cancel(it.tag,it.id)}
    }

    private fun avatar(source: Bitmap?): Bitmap {
        val out = createBitmap(128, 128)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val bounds = RectF(0f, 0f, 128f, 128f)
        if (source != null) {
            paint.shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                val scale = 128f / minOf(source.width, source.height)
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((128 - source.width * scale) / 2, (128 - source.height * scale) / 2)
                })
            }
            canvas.drawRoundRect(bounds, 33f, 33f, paint)
        } else {
            paint.color = Color.rgb(255,248,240)
            canvas.drawRoundRect(bounds, 33f, 33f, paint)
            canvas.withClip(Path().apply { addRoundRect(bounds, 33f, 33f, Path.Direction.CW) }) {
                paint.color = Color.rgb(216,199,168)
                canvas.drawCircle(64f, 49f, 28f, paint)
                canvas.drawPath(Path().apply {
                    moveTo(23f,128f)
                    cubicTo(23f,74f,41f,74f,64f,74f)
                    cubicTo(87f,74f,105f,74f,105f,128f)
                    close()
                }, paint)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = Color.rgb(201,176,138)
            bounds.inset(1f,1f)
            canvas.drawRoundRect(bounds,33f,33f,paint)
        }
        return out
    }
}
