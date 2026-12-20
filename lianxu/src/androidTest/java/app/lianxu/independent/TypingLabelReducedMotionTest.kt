@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TypingLabelReducedMotionTest {
    @get:Rule val ui=createComposeRule(effectContext=object:MotionDurationScale { override val scaleFactor=0f })

    @Test fun reducedMotionKeepsTheEllipsizedInkStillInBothThemes() {
        var dark by mutableStateOf(false)
        var plain by mutableStateOf(false)
        val text="对方正在输入一条很长的消息…"
        ui.setContent {
            LianxuTheme(dark) {
                val modifier=Modifier.width(88.dp).background(Paper).testTag("label")
                val style=MaterialTheme.typography.titleSmall
                if(plain) Text(text,modifier,style=style.copy(color=if(dark) Muted else Color(0xFF695B4E)),
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                else TypingLabel(modifier,style,text)
            }
        }
        ui.mainClock.autoAdvance=false
        try {
            val label=ui.onNodeWithTag("label")
            fun image()=label.captureToImage().asAndroidBitmap()
            for(night in listOf(false,true)) {
                ui.runOnUiThread { dark=night;plain=false }
                ui.mainClock.advanceTimeByFrame()
                label.assertTextEquals(text)
                val layouts=mutableListOf<TextLayoutResult>()
                label.performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layouts)}
                assertTrue(layouts.single().isLineEllipsized(0))
                val initial=image()
                ui.mainClock.advanceTimeBy(1072)
                val mid=image()
                ui.runOnUiThread { plain=true }
                ui.mainClock.advanceTimeByFrame()
                val reference=image()
                try {
                    assertTrue("减弱动效时字形应静止",initial.sameAs(mid))
                    assertTrue("应使用与普通文字相同的字形和墨色",mid.sameAs(reference))
                } finally { initial.recycle();mid.recycle();reference.recycle() }
            }
        } finally { ui.mainClock.autoAdvance=true }
    }
}
