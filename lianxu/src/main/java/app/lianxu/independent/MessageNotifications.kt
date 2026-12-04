package app.lianxu.independent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.graphics.*
import android.os.Bundle
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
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
        val open=android.content.Intent(context,LianxuActivity::class.java).apply {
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

    suspend fun build(store: Store, message: Message, name: String?, pending: PendingIntent) = withContext(Dispatchers.IO) {
        val body = preview(message.searchText, message.image != null)
        val bitmap = runCatching {
            val bytes = RoleAssets(ProcessingRepository(store)).avatar(message.friendId)?.bytes
            avatar(bytes?.let { decodeAvatar(it, 128) })
        }.getOrNull()
        Notification.Builder(store.applicationContext, CompanionNotifications.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setLargeIcon(bitmap)
            .setContentTitle(name?.takeIf { it.isNotBlank() } ?: "恋叙")
            .setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(true).setWhen(message.created)
            .addExtras(Bundle().apply { putString(CompanionNotifications.ROLE, message.friendId) }).build()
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
