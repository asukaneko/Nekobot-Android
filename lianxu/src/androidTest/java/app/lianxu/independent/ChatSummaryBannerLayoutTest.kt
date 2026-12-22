package app.lianxu.independent

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ChatSummaryBannerLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun longTitleAndActionsFitNarrowScreenInBothThemes() {
        var dark by mutableStateOf(false)
        val guard = ChatSummaryGuard.evaluate(MemoryRules(20,10),105,
            MemoryBatchRepository.Failure("id","MODEL_PAYMENT","",3,11,20,1),false,true,false)
        ui.setContent {
            LianxuTheme(dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.3f)) {
                    Column(Modifier.width(320.dp)) {
                        ChatSummaryBanner(guard,{},{},{})
                        ChatSummarySendHint(guard)
                    }
                }
            }
        }
        for (theme in listOf(false,true)) {
            ui.runOnIdle { dark = theme }
            val first = ui.onNodeWithTag("chat-summary-retry").assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
            val second = ui.onNodeWithTag("chat-summary-model").assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
            assertTrue(first.right <= second.left && second.right <= 320.dp)
            for (text in listOfNotNull(guard.title,guard.label,guard.description,guard.primary,"检查总结模型")) {
                val layouts = mutableListOf<TextLayoutResult>()
                ui.onNodeWithText(text,useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
                val layout = layouts.single()
                for (line in 0 until layout.lineCount) {
                    assertFalse("$text is ellipsized",layout.isLineEllipsized(line))
                    assertTrue("$text exceeds width: ${layout.getLineRight(line)} / ${layout.size.width}",
                        layout.getLineRight(line) <= layout.size.width + 1f)
                }
                assertTrue("$text exceeds height",layout.getLineBottom(layout.lineCount - 1) <= layout.size.height + 1f)
                assertEquals(text.length,layout.getLineEnd(layout.lineCount - 1))
            }
            ui.onNodeWithTag("chat-summary-send-guard").assertIsDisplayed()
        }
    }
}
