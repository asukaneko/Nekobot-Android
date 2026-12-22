package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceDisplayExcerptTest {
    @Test fun hidesMarkdownWithoutChangingTheSourceReadByTheModel() {
        val raw = "搜索摘要（未读原文）： ### 标题\n\n**加粗** 和 __加粗__、*斜体* / _斜体_\n" +
            "| 名称 | 说明 |\n|:---|---:|\n| `example.com` | 用于文档 |\n\n最后一行"
        val item = ResearchEvidence("示例域名", "https://www.example.com/article", raw)
        assertEquals("搜索摘要（未读原文）：标题\n加粗 和 加粗、斜体 / 斜体\n名称 · 说明\nexample.com · 用于文档\n最后一行",
            sourceDisplayExcerpt(item.excerpt))
        assertEquals(raw, item.excerpt)
    }

    @Test fun retainsProvenanceAndMeaningfulPunctuationInPlainText() {
        val text = "已读公开字幕：只读到字幕文字。\nC#、snake_case 和 2*3*4 均为原文。"
        assertEquals(text, sourceDisplayExcerpt(text))
        assertEquals("资料\n域名", sourceDisplayExcerpt("## 资料\n\n|---|\n`域名`"))
        assertEquals("__init__", sourceDisplayExcerpt("`__init__`"))
        assertEquals("甲 · 乙\nA · B\nx | y", sourceDisplayExcerpt("甲 | 乙\n--- | ---\nA | B\n\nx | y"))
    }
}
