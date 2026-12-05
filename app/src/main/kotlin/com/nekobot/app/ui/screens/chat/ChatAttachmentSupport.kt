package com.nekobot.app.ui.screens.chat

import android.provider.OpenableColumns
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.repository.Resource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 聊天输入区与「新建 Agent 会话」页共用的附件工具。
 *
 * 用法一致：选中的文件先落到应用私有暂存目录（见 [PendingAttachmentStore]），
 * 点发送时才统一上传到会话工作区，避免选中即上传留下半成品文件。
 */

/** 单次批量选择附件的数量上限（文件/图片选择器共用）。 */
internal const val MAX_CHAT_ATTACHMENT_PICK = 20

/** 按扩展名猜 MIME：选择器只给文件名时也能让工作区与预览识别类型。 */
internal fun chatGuessAttachmentMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "txt" -> "text/plain"
    "json" -> "application/json"
    "xml" -> "application/xml"
    "html", "htm" -> "text/html"
    "pdf" -> "application/pdf"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "mp4" -> "video/mp4"
    "mp3" -> "audio/mpeg"
    "m4a" -> "audio/mp4"
    else -> "application/octet-stream"
}

/** 读取选择器返回的 Uri：显示名 + 字节内容，任一步失败返回 null。 */
internal fun chatReadUriFile(
    context: android.content.Context,
    uri: android.net.Uri
): Pair<String, ByteArray>? = runCatching {
    val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else uri.lastPathSegment
    } ?: uri.lastPathSegment ?: "file"
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    name to bytes
}.getOrNull()

/**
 * 附件上传结果。
 *
 * 部分失败时仍返回成功的那部分：调用方可以只发成功的附件，
 * 也可以像聊天输入区那样在 [allUploaded] 为 false 时保留草稿。
 */
internal data class ChatAttachmentUploadResult(
    val attachments: List<Map<String, Any>>,
    val failedCount: Int
) {
    val allUploaded: Boolean get() = failedCount == 0
}

/**
 * 把暂存附件逐个上传到会话工作区，返回可直接随消息发送的附件描述。
 *
 * 本地模式额外解析工作区绝对路径，供文件卡片与附件解析使用。
 */
internal suspend fun uploadStagedChatAttachments(
    context: android.content.Context,
    sessionId: String,
    source: List<Map<String, Any>>
): ChatAttachmentUploadResult {
    if (source.isEmpty()) return ChatAttachmentUploadResult(emptyList(), 0)
    val uploaded = mutableListOf<Map<String, Any>>()
    var failedCount = 0
    for (attachment in source) {
        val name = attachment["name"] as? String ?: continue
        val path = attachment["path"] as? String
        val file = path?.let { java.io.File(it) }?.takeIf { it.isFile }
        if (file == null) {
            failedCount++
            continue
        }
        try {
            val mime = attachment["type"] as? String ?: chatGuessAttachmentMime(name)
            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
            val part = MultipartBody.Part.createFormData(
                "file",
                name,
                bytes.toRequestBody(mime.toMediaTypeOrNull())
            )
            when (val result = ServiceContainer.unified.uploadWorkspaceFile(sessionId, part)) {
                is Resource.Success -> {
                    val baseAttachment = buildWorkspaceChatAttachment(
                        uploadResult = result.data,
                        sessionId = sessionId,
                        originalName = name,
                        fallbackMime = mime
                    )
                    val uploadedName = baseAttachment["name"]?.toString() ?: name
                    val uploadedMime = baseAttachment["type"]?.toString() ?: mime
                    val localFile = if (ServiceContainer.prefs.isLocalMode) {
                        resolveLocalWorkspaceFile(context, sessionId, uploadedName)
                    } else {
                        null
                    }
                    uploaded += buildWorkspaceChatAttachment(
                        uploadResult = result.data,
                        sessionId = sessionId,
                        originalName = uploadedName,
                        fallbackMime = uploadedMime,
                        localPath = localFile?.absolutePath
                    )
                }
                is Resource.Error -> failedCount++
                Resource.Loading -> Unit
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failedCount++
        }
    }
    return ChatAttachmentUploadResult(uploaded, failedCount)
}
