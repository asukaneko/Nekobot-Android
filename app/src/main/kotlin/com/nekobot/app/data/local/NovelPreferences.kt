package com.nekobot.app.data.local

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class NovelLayer(
    val image: String? = null,
    val scale: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val opacity: Float = 1f,
    val cutout: Boolean = false
)

/** 画面仅保存在当前设备，按数据源、会话和群聊发言者隔离。 */
internal class NovelPreferences(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("novel", Context.MODE_PRIVATE)
    private val folder = File(app.filesDir, "novel")

    var tutorialSeen: Boolean
        get() = prefs.getBoolean("tutorial", false)
        set(value) = prefs.edit().putBoolean("tutorial", value).apply()

    fun sessionKey(source: PrefsManager, id: String): String {
        val profile = if (source.isLocalMode) source.activeDbName else source.serverUrl + "\u0000" + source.username
        return key(source.appMode.name, profile, id)
    }

    fun key(vararg parts: String) = UUID.nameUUIDFromBytes(parts.joinToString("\u0000").toByteArray()).toString()
    fun plotInitialized(id: String) = prefs.getBoolean("plot.$id", false)
    fun markPlotInitialized(id: String) = prefs.edit().putBoolean("plot.$id", true).apply()

    fun read(key: String) = NovelLayer(
        prefs.getString("$key.image", null)?.let { File(folder, it).toURI().toString() },
        prefs.getFloat("$key.scale", 1f), prefs.getFloat("$key.x", 0f), prefs.getFloat("$key.y", 0f),
        prefs.getFloat("$key.alpha", 1f), prefs.getBoolean("$key.cutout", false)
    )

    // 旧版模型和图片共用变换。首次使用时继承旧值，此后各自保存，图片文件仍由原图层管理。
    fun readLive(key: String, portrait: NovelLayer): NovelLayer {
        if (!prefs.contains("$key.scale")) {
            save(key, portrait.copy(image = null, cutout = false))
        }
        return read(key)
    }

    fun save(key: String, layer: NovelLayer) {
        val old = prefs.getString("$key.image", null)
        val name = layer.image?.substringAfterLast('/')
        prefs.edit().putString("$key.image", name).putFloat("$key.scale", layer.scale)
            .putFloat("$key.x", layer.x).putFloat("$key.y", layer.y)
            .putFloat("$key.alpha", layer.opacity).putBoolean("$key.cutout", layer.cutout).apply()
        if (old != null && old != name) File(folder, old).delete()
    }

    // 独立副本避免相册临时授权过期，也不修改原图。
    suspend fun replace(key: String, layer: NovelLayer, uri: Uri): NovelLayer? = withContext(Dispatchers.IO) {
        val file = File(folder, UUID.randomUUID().toString())
        try {
            folder.mkdirs()
            require(uri.scheme == "content")
            app.contentResolver.openInputStream(uri)!!.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(16384)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= 40L * 1024 * 1024)
                        out.write(buffer, 0, count)
                    }
                }
            }
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, info)
            require(info.outWidth > 0 && info.outHeight > 0)
            layer.copy(image = file.toURI().toString()).also { save(key, it) }
        } catch (e: Exception) {
            file.delete()
            null
        }
    }
}
