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

    private fun write(id:String,attempt:Int,state:String,operation:String?=null,memoryId:String?=null,
                      retracts:Boolean=false,detail:String=""):ChatToolActivity =
        ChatToolActivity(id,attempt,"正在记住",state,detail=detail,kind=ChatToolActivity.WRITE,tool="agent_memory_update",
            operation=operation,memoryId=memoryId,retracts=retracts)

    @Test fun recoveredFailedWriteIsHiddenOnlyWhenItsRetriedOperationLanded(){
        val digest="a".repeat(64)
        val failed=write("failed",1,"failed",operation=ChatToolActivity.RETRIED_WRITE_PREFIX+digest,detail="操作未完成，角色会根据结果继续回应")
        val landed=write("landed",1,"success",operation=digest,memoryId="memory-1")
        val writes=replyReceiptWrites(listOf(failed,landed))
        assertEquals(listOf("landed"),writes.map{it.id})
        val receipt=ReplyReceipt(emptyList(),writes,emptyList(),emptyList())
        assertEquals("记下了 1 件事",receipt.summary)
        assertEquals("没记住",failed.label())
        assertTrue((ChatToolActivity.RETRIED_WRITE_PREFIX+digest).length<=200)

        val other=write("other",1,"success",operation="b".repeat(64),memoryId="memory-2")
        val differentFact=replyReceiptWrites(listOf(failed,other))
        assertEquals(listOf("failed","other"),differentFact.map{it.id})
        assertEquals("没记住",differentFact.first().label())
        assertNotEquals("记下了 1 件事",ReplyReceipt(emptyList(),differentFact,emptyList(),emptyList()).summary)

        val oldData=write("old",1,"failed",operation=null,detail="操作未完成，角色会根据结果继续回应")
        val oldWithSuccess=replyReceiptWrites(listOf(oldData,landed))
        assertEquals(listOf("old","landed"),oldWithSuccess.map{it.id})
        assertEquals("没记住",oldWithSuccess.first().label())

        val pending=write("pending",1,"failed",operation=ChatToolActivity.RETRIED_WRITE_PREFIX+digest,detail="操作未完成，角色会根据结果继续回应")
        val staged=write("staged",1,"staged",operation=digest)
        assertEquals(listOf("pending"),replyReceiptWrites(listOf(pending,staged).filter{it.belowReply()}).map{it.id})

        val retracted=write("retracted",1,"failed",operation=ChatToolActivity.RETRIED_WRITE_PREFIX+digest,retracts=true)
        assertEquals(listOf("retracted","landed"),replyReceiptWrites(listOf(retracted,landed)).map{it.id})
        val retractedSuccess=write("gone",1,"retracted",operation=digest,retracts=true)
        assertEquals(listOf("failed","gone"),replyReceiptWrites(listOf(failed,retractedSuccess)).map{it.id})

        val wrongAttempt=write("wrong-attempt",2,"failed",operation=ChatToolActivity.RETRIED_WRITE_PREFIX+digest)
        assertEquals(listOf("wrong-attempt","landed"),replyReceiptWrites(listOf(wrongAttempt,landed)).map{it.id})
    }

    @Test fun pendingTopSlotStillShowsFailedWriteAsNotRememberedAndNeverPreReportsSuccess(){
        val digest="c".repeat(64)
        val failed=write("failed",1,"failed",operation=ChatToolActivity.RETRIED_WRITE_PREFIX+digest,detail="操作未完成，角色会根据结果继续回应")
        val staged=write("staged",1,"staged",operation=digest)
        val top=topSlotToolActivities(listOf(failed,staged))
        assertEquals(listOf("failed","staged"),top.map{it.id})
        assertEquals("没记住",top[0].label())
        assertEquals("正在记住",top[1].label())
        assertFalse(top[1].canOpenMemory)
        val landed=write("landed",1,"success",operation=digest,memoryId="memory-1")
        val backup=ChatToolJournal.forBackup(com.google.gson.Gson().toJson(listOf(failed,landed)),setOf("memory-1"))
        ChatToolJournal.validateBackup(backup,setOf("memory-1"))
        val rows=ChatToolJournal.rows(backup)
        val rawFailed=rows.first{it.id=="failed"}
        assertEquals("failed",rawFailed.state)
        assertEquals(ChatToolActivity.RETRIED_WRITE_PREFIX+digest,rawFailed.operation)
        assertTrue(rawFailed.detail.isNotBlank())
        assertEquals("没记住",rawFailed.label())
    }

    @Test fun parameterErrorMarkerIsFilteredWithoutHidingRetractFailureOrPending() {
        val paramError=write("param-error",1,"failed",operation=ChatToolActivity.PARAM_ERROR_WRITE,detail="操作未完成，角色会根据结果继续回应")
        assertTrue(replyReceiptWrites(listOf(paramError)).isEmpty())
        val pure=ReplyReceipt(emptyList(),replyReceiptWrites(listOf(paramError)),emptyList(),emptyList())
        assertTrue("pure parameter errors leave no receipt chip",pure.isEmpty)
        assertEquals("没记住",paramError.label())

        val landed=write("landed",1,"success",operation="d".repeat(64),memoryId="memory-1")
        val withSuccess=ReplyReceipt(emptyList(),replyReceiptWrites(listOf(paramError,landed)),emptyList(),emptyList())
        assertEquals(listOf("landed"),withSuccess.writes.map{it.id})
        assertEquals("记下了 1 件事",withSuccess.summary)

        val failedRetract=write("retract-failed",1,"failed",retracts=true,detail="操作未完成，角色会根据结果继续回应")
        assertEquals(listOf("retract-failed","landed"),replyReceiptWrites(listOf(failedRetract,landed)).map{it.id})
        assertEquals("没撤掉",failedRetract.label())

        val pending=write("pending",1,"failed",operation="e".repeat(64),detail="这条还在待确认，没有写成记忆")
        val pendingReceipt=ReplyReceipt(emptyList(),replyReceiptWrites(listOf(paramError,pending)),emptyList(),emptyList())
        assertEquals(listOf("pending"),pendingReceipt.writes.map{it.id})
        assertEquals("这条还在待确认，没有写成记忆",pendingReceipt.writes.single().detail)
        assertEquals("没记住",pendingReceipt.writes.single().label())
    }

    @Test fun oldReceivedReplyJsonWithoutNewFieldsDecodesToDefaults(){
        val reply=ReceivedChatReply(
            listOf("一"),"","ctx","refs","cfg",
            CompanionSnapshot("a",0,0,"",emptyList(),"","disabled"),
            ReceivedImageEffects(false,"",emptyMap(),emptyList(),emptyList(),null),
            ReceivedMemoryEffects(emptyMap(),0,""),false,
            absorbedBeforeIds=listOf("act-1"),recoveredWrites=mapOf("failed" to "digest"))
        val gson=com.google.gson.Gson()
        val tree=gson.toJsonTree(reply).asJsonObject
        assertTrue(tree.has("absorbedBeforeIds"));assertTrue(tree.has("recoveredWrites"))
        tree.remove("absorbedBeforeIds");tree.remove("recoveredWrites")
        val decoded=gson.fromJson(tree,ReceivedChatReply::class.java)
        assertEquals(listOf("一"),decoded.bubbles)
        assertNull(decoded.absorbedBeforeIds)
        assertNull(decoded.recoveredWrites)
        val full=gson.fromJson(gson.toJson(reply),ReceivedChatReply::class.java)
        assertEquals(listOf("act-1"),full.absorbedBeforeIds)
        assertEquals(mapOf("failed" to "digest"),full.recoveredWrites)
    }
}
