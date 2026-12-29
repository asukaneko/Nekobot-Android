package com.nekobot.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class NewFeatureLocaleResourcesTest {
    private val root = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val locales = listOf("values", "values-en", "values-ja", "values-ko", "values-zh-rTW")
    private val keys = listOf(
        "memory_selected_tags_count", "memory_tag_all_count", "memory_filter_matched", "memory_clear_filters",
        "memory_select_character", "memory_search_character_hint", "memory_filter_tags_title",
        "memory_search_tag_hint", "memory_clear_tags",
        "character_ai_web_search_label", "character_ai_web_search_hint", "character_ai_react_planning",
        "character_ai_react_searching", "character_ai_react_fetching", "character_ai_react_writing",
        "character_ai_generate_failed_short"
    )

    private fun read(locale: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        File(root, locale).listFiles { f -> f.extension == "xml" }.orEmpty().forEach { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                map[node.attributes.getNamedItem("name").nodeValue] = node.textContent
            }
        }
        return map
    }

    @Test
    fun newMemoryAndReActStringsExistInAllFiveLocalesWithMatchingArgs() {
        val base = read("values")
        val args = Regex("%\\d+\\$[sd]")
        for (locale in locales) {
            val strings = read(locale)
            for (key in keys) {
                val value = strings[key]
                assertNotNull("$locale missing $key", value)
                assertEquals(key, args.findAll(base[key].orEmpty()).map { it.value }.toList(),
                    args.findAll(value.orEmpty()).map { it.value }.toList())
            }
        }
    }
}
