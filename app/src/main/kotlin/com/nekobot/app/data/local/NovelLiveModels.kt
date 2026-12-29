package com.nekobot.app.data.local

import android.content.Context
import android.net.Uri
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class LiveClip(val name: String, val file: File)

internal class NovelLiveModel(
    val folder: File,
    val name: String,
    val moc: File,
    val textures: List<File>,
    val expressions: List<LiveClip>,
    val motions: List<LiveClip>,
    val lips: List<String>,
    val eyes: List<String>
) {
    val id get() = folder.name
    val idles = motions.indices.filter { i ->
        val name = motions[i].name
        name.contains("idle", true) || "待机" in name || "待機" in name
    }
    val idle get() = idles.firstOrNull() ?: -1
}

/** 只从当前模型目录解析资源。网页只接收编号，不能自行请求本机文件。 */
internal fun readLiveModel(folder: File): NovelLiveModel {
    val files = folder.walkTopDown().filter { it.isFile && "__MACOSX" !in it.path && !it.name.startsWith("._") }
        .sortedBy { it.path }.toList()
    val manifest = files.single { it.name.endsWith(".model3.json", true) }
    fun json(file: File): JsonObject {
        require(file.length() in 1..8_388_608)
        return file.reader().use { JsonParser.parseReader(it).asJsonObject }
    }
    val directory = requireNotNull(manifest.parentFile)
    val root = json(manifest)
    val refs = root.getAsJsonObject("FileReferences")
    fun asset(path: String): File {
        val file = File(directory, path.replace('\\', '/')).canonicalFile
        require(file.startsWith(folder.canonicalFile) && file.isFile)
        return file
    }
    val moc = asset(refs["Moc"].asString)
    require(moc.length() in 64..67_108_864)
    moc.inputStream().use { input ->
        require("MOC3".all { input.read() == it.code })
    }
    val images = refs.getAsJsonArray("Textures").map { asset(it.asString) }
    require(images.size in 1..16)
    fun clips(expressions: Boolean): List<LiveClip> {
        val suffix = if (expressions) ".exp3.json" else ".motion3.json"
        val clips = linkedMapOf<File, LiveClip>()
        fun add(path: String, label: String?) {
            val file = runCatching { asset(path) }.getOrNull() ?: return
            val base = file.name.dropLast(suffix.length.coerceAtMost(file.name.length))
            val name = if (label.isNullOrBlank() || label == base) base else "$label · $base"
            clips[file] = LiveClip(name.take(120), file)
        }
        if (expressions) {
            refs.getAsJsonArray("Expressions")?.forEach {
                val item = it.asJsonObject
                add(item["File"].asString, item["Name"]?.asString)
            }
        } else {
            refs.getAsJsonObject("Motions")?.entrySet()?.forEach { (group, items) ->
                items.asJsonArray.forEach { add(it.asJsonObject["File"].asString, group) }
            }
        }
        // 一些导出包把动作和表情放在子目录中，却没有登记到清单。
        files.filter { it.name.endsWith(suffix, true) && it.canonicalFile !in clips }.forEach {
            add(it.relativeTo(directory).path, null)
        }
        require(clips.size <= 512)
        return clips.values.filter { it.file.length() in 1..8_388_608 }
    }
    fun group(name: String): List<String> = root.getAsJsonArray("Groups")?.firstOrNull {
        it.asJsonObject["Name"]?.asString == name
    }?.asJsonObject?.getAsJsonArray("Ids")?.map { it.asString }.orEmpty()
    return NovelLiveModel(folder, manifest.name.dropLast(".model3.json".length), moc, images,
        clips(true), clips(false), group("LipSync"), group("EyeBlink"))
}

internal fun extractLiveModel(input: InputStream, folder: File, checkActive: () -> Unit = {}): NovelLiveModel {
    val base = folder.canonicalFile
    require(base.mkdir())
    try {
        ZipInputStream(input.buffered()).use { zip ->
            val buffer = ByteArray(65536)
            var remaining = 256L * 1024 * 1024
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.replace('\\', '/')
                require(++count <= 2048 && path.length <= 512 && path.count { it == '/' } <= 24)
                require(!path.startsWith('/') && ".." !in path.split('/'))
                val file = File(base, path).canonicalFile
                require(file.startsWith(base) && file != base)
                val keep = !entry.isDirectory && file.extension.lowercase() in setOf("json", "moc3", "png", "jpg", "jpeg", "webp")
                val output = if (keep) {
                    file.parentFile?.mkdirs()
                    require(file.createNewFile())
                    file.outputStream()
                } else null
                output.use {
                    while (true) {
                        checkActive()
                        val size = zip.read(buffer)
                        if (size < 0) break
                        remaining -= size
                        require(remaining >= 0)
                        it?.write(buffer, 0, size)
                    }
                }
            }
            if (count == 0) throw ZipException()
        }
        return readLiveModel(base)
    } catch (e: Exception) {
        base.deleteRecursively()
        throw e
    }
}

internal class NovelLiveModels(context: Context) {
    private val prefs = context.getSharedPreferences("novel_live", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val root = File(context.filesDir, "novel_live")

    fun id(key: String): String? = prefs.getString(key, null)
    fun name(key: String): String? = prefs.getString("name.$key", null)
    // 旧版只允许关闭角色卡模型，会话导入的模型始终显示。
    fun liveEnabled(key: String, hasCard: Boolean) = prefs.getBoolean(
        "live.$key", id(key) != null || (hasCard && prefs.getBoolean("useCard.$key", true))
    )
    fun setLiveEnabled(key: String, enabled: Boolean) {
        prefs.edit().putBoolean("live.$key", enabled).apply()
    }

    suspend fun load(id: String) = withContext(Dispatchers.IO) {
        readLiveModel(File(root, UUID.fromString(id).toString()))
    }
    suspend fun import(uri: Uri): NovelLiveModel {
        val folder = File(root, UUID.randomUUID().toString())
        try {
            return withContext(Dispatchers.IO) {
                if (uri.scheme != "content") throw FileNotFoundException()
                root.mkdirs()
                (resolver.openInputStream(uri) ?: throw FileNotFoundException()).use { input ->
                    extractLiveModel(input, folder) { ensureActive() }
                }
            }
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
    }

    fun bind(key: String, model: NovelLiveModel?): String? {
        val old = id(key)
        prefs.edit().putString(key, model?.id).putString("name.$key", model?.name).apply()
        return old?.takeUnless { it == model?.id }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        File(root, UUID.fromString(id).toString()).deleteRecursively()
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$id.") }.forEach { edit.remove(it) }
        edit.apply()
    }

    fun mapping(id: String, cue: String, kind: String): Int = prefs.getInt("$id.$cue.$kind", -1)
    fun map(id: String, cue: String, face: Int, motion: Int) {
        prefs.edit().putInt("$id.$cue.face", face).putInt("$id.$cue.move", motion).apply()
    }
}
