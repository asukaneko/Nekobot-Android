package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class StreamVisibleTextTest {
    @Test fun everyTagBoundaryAndHiddenBlankLineStaysOutOfPreview(){
        val raw="前<ThInK>第一段\n\n第二段</THink>后\n\n下一段<3"
        for(split in 0..raw.length){
            val filter=StreamVisibleText()
            assertEquals("前后\n\n下一段<3",filter.append(raw.take(split))+filter.append(raw.drop(split))+filter.finish())
        }
        val stopped=StreamVisibleText();assertEquals("已说",stopped.append("已说<th"));assertEquals("",stopped.append("ink>不要展示\n\n"))
    }

}
