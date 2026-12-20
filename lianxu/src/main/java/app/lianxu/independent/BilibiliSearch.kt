package app.lianxu.independent

import com.fleeksoft.ksoup.Ksoup
import org.json.JSONTokener
import java.io.IOException

/** Reads the public search page's rendered links or its serialized video list. No page script is executed. */
internal object BilibiliSearch {
    fun parse(html: String): List<ResearchEvidence> {
        val doc = Ksoup.parse(html, "https://search.bilibili.com/")
        val rows = linkedMapOf<String, ResearchEvidence>()
        for (link in doc.select(".video-list-item a[href],.bili-video-card a[href],.video-list a[href]")) {
            val id = BilibiliAdapter.publicVideoId(link.absUrl("href")) ?: continue
            val title = link.attr("title").ifBlank { link.text() }
            if (title.isNotBlank()) rows.putIfAbsent(id, BilibiliAdapter.evidence(id, title, "公开视频搜索结果", "仅索引标题，未读取字幕或画面。"))
            if (rows.size == 3) break
        }
        if (rows.isNotEmpty()) return rows.values.toList()
        val state = doc.select("script").asSequence().map { it.data().trim() }
            .firstOrNull { it.startsWith("window.__pinia=(function(") }
        if (state != null) {
            val names = state.substringAfter("(function(").substringBefore(')').split(',')
            val valuesAt = state.lastIndexOf("}(")
            val marker = "result:[{type:"
            val listAt = state.indexOf(marker)
            if (valuesAt > 0 && listAt in 0 until valuesAt && names.size <= 4096) {
                val values = tokens(state, valuesAt + 2, ')').take(names.size + 1).toList()
                if (values.size != names.size) throw IOException("B 站搜索页面的数据格式已变化")
                val literals = names.zip(values).toMap()
                for (row in tokens(state, listAt + "result:[".length, ']')) {
                    if (!row.startsWith('{')) continue
                    val fields = tokens(row, 1, '}').associate { token ->
                        token.substringBefore(':').trim() to token.substringAfter(':', "").trim()
                    }
                    fun value(key: String): String {
                        val raw = fields[key] ?: return ""
                        val literal = literals[raw] ?: raw
                        return when {
                            literal.startsWith('"') -> JSONTokener(literal).nextValue() as? String ?: ""
                            literal.toLongOrNull() != null -> literal
                            else -> ""
                        }
                    }
                    if (value("type") != "video") continue
                    val id = value("bvid")
                    val title = Ksoup.parseBodyFragment(value("title")).text()
                    if (!BilibiliAdapter.bv.matches(id) || title.isBlank() || id in rows) continue
                    val detail = buildList {
                        add("BV 号 $id")
                        for ((key,label) in listOf("author" to "UP 主", "duration" to "时长", "play" to "播放", "like" to "点赞")) {
                            val v = value(key)
                            if (v.isNotBlank()) add("$label $v")
                        }
                        val desc = Ksoup.parseBodyFragment(value("description").take(1600)).text()
                        if (desc.isNotBlank()) add(desc)
                        add("未读取字幕或画面。")
                    }
                    rows[id] = BilibiliAdapter.evidence(id, title, "公开视频搜索结果", detail.joinToString("；"))
                    if (rows.size == 3) break
                }
            }
        }
        if (rows.isEmpty() && listOf("没有找到相关", "没有搜索结果", "未找到相关", "暂无搜索结果").none { it in doc.text() })
            throw IOException("B 站匿名搜索页没有提供可读取的视频结果")
        return rows.values.toList()
    }

    /** Split the immediate fields of a serialized array, argument list or record, respecting quoted delimiters. */
    private fun tokens(s: String, start: Int, end: Char) = sequence {
        var quoted = false
        var escaped = false
        var depth = 0
        var from = start
        for (i in start until s.length) {
            val c = s[i]
            if (quoted) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
            } else if (depth == 0 && (c == ',' || c == end)) {
                if (i > from) yield(s.substring(from, i).trim())
                if (c == end) return@sequence
                from = i + 1
            } else when (c) {
                '"' -> quoted = true
                '[', '{', '(' -> depth++
                ']', '}', ')' -> depth--
            }
            if (depth !in 0..100) throw IOException("B 站页面数据结构异常")
        }
        throw IOException("B 站页面数据不完整")
    }
}
