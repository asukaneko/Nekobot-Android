package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class V140ReceiptAndMemoryPolishTest {
    private fun pill(id:String,count:Int,created:Long=0,after:Long=1)=MemoryPill(id,"a",after,count,created)

    @Test fun zeroBatchBeforePositiveIsDroppedAndPositivesSortByCreatedThenBatchId(){
        val zero=pill("00-zero",0,1)
        val five=pill("zz-five",5,2)
        assertEquals(listOf(five),visibleReceiptBatches(listOf(zero,five),false))
        val b=pill("b",2,20)
        val a=pill("a",1,10)
        val c=pill("c",3,10)
        assertEquals(listOf("a","c","b"),visibleReceiptBatches(listOf(b,c,a,zero),false).map{it.batchId})
    }

    @Test fun otherActivityHidesZeroBatchesWhilePureZeroKeepsSinglePill(){
        val zero=pill("zero",0,1)
        assertTrue(visibleReceiptBatches(listOf(zero),true).isEmpty())
        assertEquals(listOf(zero),visibleReceiptBatches(listOf(zero),false))
        assertEquals(listOf("b"),visibleReceiptBatches(listOf(pill("b",0,1),pill("a",0,2)),false).map{it.batchId})
        assertTrue(visibleReceiptBatches(emptyList(),false).isEmpty())
    }

    @Test fun failureTextPointsToMemoryManagement(){
        val failure=MemoryBatchRepository.Failure("batch-12345678","NETWORK","",3,1,2,1000)
        val text=memoryFailureText(failure)
        assertTrue("可在「记忆管理」手动重试。" in text)
        assertFalse("总结记忆与维护" in text)
    }
}
