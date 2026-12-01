package com.nekobot.app.ui.screens.chat

import java.util.concurrent.ConcurrentHashMap

/**
 * 跳转前暂存的第一条消息。
 *
 * 新建会话的页面（例如 Agent 欢迎页）在真正创建会话后把用户输入放进这里，
 * 会话页首屏加载完成时取走并发送，避免「先建会话再跳转」把刚输入的内容丢掉。
 * 只存在内存里：它表达的本来就是「这一次跳转要带过去的一句话」。
 */
object ChatPendingPrompt {

    /**
     * 一次跳转要带过去的内容：文字 + 已上传到工作区的附件。
     *
     * 附件在欢迎页就被上传（见 [uploadStagedChatAttachments]），
     * 因此这里只保存最终描述，不含暂存文件路径。
     */
    data class Prompt(
        val text: String,
        val attachments: List<Map<String, Any>> = emptyList()
    )

    private val pending = ConcurrentHashMap<String, Prompt>()

    fun put(sessionId: String, text: String, attachments: List<Map<String, Any>> = emptyList()) {
        val id = sessionId.trim()
        val content = text.trim()
        if (id.isEmpty()) return
        // 纯附件消息同样有效（例如「读一下这份文件」）
        if (content.isEmpty() && attachments.isEmpty()) return
        pending[id] = Prompt(content, attachments)
    }

    /** 取走并删除：同一条输入只会发送一次。 */
    fun take(sessionId: String): Prompt? = pending.remove(sessionId.trim())
}
