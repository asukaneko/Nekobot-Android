package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/**
 * 暂存当场就告诉模型这条会怎么落地：直写、待确认、撤回还是改状态。
 * 待确认不能变成“已经记住”，撤回不能说成写入，锁定与人工保护一律先问人。
 */
class MemoryStagePlanTest {
    @Test fun anOrdinaryNewFactIsWrittenWithTheReply(){
        assertEquals(MemoryStagePlan.WRITE,memoryStagePlan("add",locked=false,manual=false,doubt="",life=null))
        assertTrue(memoryStageWritesDirectly("update",locked=false,manual=false,doubt="",life=MemoryLife.ACTIVE))
        assertTrue(MemoryStagePlan.WRITE.note.contains("写入"))
        assertFalse(MemoryStagePlan.WRITE.note.contains("待确认"))
    }
    @Test fun doubtAndProtectionAreAnnouncedAsPendingConfirmation(){
        for(plan in listOf(
            memoryStagePlan("add",locked=false,manual=false,doubt="日期没听清",life=null),
            memoryStagePlan("update",locked=true,manual=false,doubt="",life=MemoryLife.ACTIVE),
            memoryStagePlan("update",locked=false,manual=true,doubt="",life=MemoryLife.ACTIVE),
            memoryStagePlan("cancel",locked=true,manual=false,doubt="",life=MemoryLife.ACTIVE),
            memoryStagePlan("retract",locked=false,manual=true,doubt="",life=MemoryLife.ACTIVE),
            // 已失效的旧记忆不再直接改写，先交给人确认。
            memoryStagePlan("update",locked=false,manual=false,doubt="",life=MemoryLife.CANCELLED))){
            assertEquals(MemoryStagePlan.PENDING,plan)
            assertTrue(plan.note.contains("待确认"))
            assertFalse("待确认不能说成已经记住",plan.note.contains("已经记住") && !plan.note.contains("不算"))
        }
        assertFalse(memoryStageWritesDirectly("add",locked=false,manual=false,doubt="拿不准",life=null))
        assertFalse(memoryStageWritesDirectly("add",locked=true,manual=false,doubt="",life=null))
    }
    @Test fun aRetractIsToldAsAWithdrawalAndNeverAsANewWrite(){
        val plan=memoryStagePlan("retract",locked=false,manual=false,doubt="",life=MemoryLife.ACTIVE)
        assertEquals(MemoryStagePlan.RETRACT,plan)
        assertTrue(plan.note.contains("撤掉"))
        assertTrue("原聊天仍保留要写在同一条说明里",plan.note.contains("原聊天保留"))
        assertFalse(plan.note.contains("写入"))
        // 取消与完成只改状态，不说成重新记住。
        val update=memoryStagePlan("cancel",locked=false,manual=false,doubt="",life=MemoryLife.ACTIVE)
        assertEquals(MemoryStagePlan.UPDATE,update)
        assertTrue(update.note.contains("更新"))
        assertEquals(MemoryStagePlan.UPDATE,memoryStagePlan("complete",locked=false,manual=false,doubt="",life=MemoryLife.ACTIVE))
    }
    @Test fun everyPlanCarriesOneShortNote(){
        val notes=MemoryStagePlan.entries.map{it.note}
        assertEquals("每条说明只说一次，不重复叠甲",notes.size,notes.distinct().size)
        assertTrue(notes.all{it.length in 10..60})
        assertTrue("说明里要有正向做法",notes.all{it.contains("最终回复保存时")||it.contains("等你确认")})
    }
}
