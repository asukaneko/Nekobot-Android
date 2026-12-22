package app.lianxu.independent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local ownership. Starts, manual transactions and revocation share AppMutationGate. */
internal class MemorySummaryGuard(private val now:()->Long={System.nanoTime()/1_000_000}) {
    companion object {
        // Stores keep their guard alive while a host or its running summary still uses the database.
        private val databasePaths=java.util.WeakHashMap<MemorySummaryGuard,String>()
        @Synchronized fun forDatabase(path:String):MemorySummaryGuard =
            databasePaths.entries.firstOrNull{it.value==path}?.key
                ?:MemorySummaryGuard().also{databasePaths[it]=path}
    }
    class Ticket internal constructor(val friendId:String,val lease:ChatAttemptLease,val deadline:Long,val cancelled:()->Unit) {
        var timedOut=false;internal set
    }
    private val owners=mutableMapOf<String,Ticket>()
    private val state=MutableStateFlow<Set<String>>(emptySet())
    val roles=state.asStateFlow()
    /** 多批总结追平进度（仅内存，不落库）：key 为角色 id。 */
    data class Progress(
        val runId:String,
        val batchIndex:Int,
        val completedBatches:Int,
        val batchRounds:Int,
        val remainingAfterBatch:Int,
        val initialPendingRounds:Int,
    )
    private val progressState=MutableStateFlow<Map<String,Progress>>(emptyMap())
    val progress=progressState.asStateFlow()
    /** 发布追平进度；带 ticket 时先校验仍是持有者且租约有效，仅无进度或同 runId（或新持有者接管）时写入。 */
    fun updateProgress(friendId:String,value:Progress,ticket:Ticket?=null)=AppMutationGate.read {
        if(ticket!=null){
            if(owners[friendId]!==ticket||!ticket.lease.isActive())return@read
            // 当前持有者：无进度、同 run，或凭持有权接管旧进度，都可写入。
            progressState.value=progressState.value+(friendId to value)
            return@read
        }
        val existing=progressState.value[friendId]
        if(existing==null||existing.runId==value.runId)progressState.value=progressState.value+(friendId to value)
    }
    /** 仅当 runId 吻合才清除，严防旧协程 finally 误清新任务进度。 */
    fun clearProgress(friendId:String,runId:String)=AppMutationGate.read {
        if(progressState.value[friendId]?.runId==runId)progressState.value=progressState.value-friendId
    }
    private fun release(ticket:Ticket,cancel:Boolean,timeout:Boolean=false){
        if(owners[ticket.friendId]!==ticket)return
        ticket.timedOut=timeout;ticket.lease.cancel();owners.remove(ticket.friendId);state.value=owners.keys.toSet()
        if(cancel||timeout)progressState.value=progressState.value-ticket.friendId
        if(cancel)ticket.cancelled()
    }
    private fun expire(){owners.values.toList().filter{now()>=it.deadline}.forEach{release(it,true,true)}}
    fun begin(friendId:String,lease:ChatAttemptLease,timeout:Long,cancelled:()->Unit):Ticket?=AppMutationGate.read {
        expire();if(friendId in owners)null else Ticket(friendId,lease,now()+timeout,cancelled).also{owners[friendId]=it;state.value=owners.keys.toSet()}
    }
    fun current(ticket:Ticket):Boolean=AppMutationGate.read{expire();owners[ticket.friendId]===ticket&&ticket.lease.isActive()}
    fun requireEditable(friendId:String)=AppMutationGate.read{expire();rejectUnless(friendId !in owners,"MEMORY_SUMMARIZING")}
    fun requireAllEditable()=AppMutationGate.read{expire();rejectUnless(owners.isEmpty(),"MEMORY_SUMMARIZING")}
    fun stop(friendId:String)=AppMutationGate.read{owners[friendId]?.let{release(it,true)}}
    fun timeout(ticket:Ticket)=AppMutationGate.read{release(ticket,true,true)}
    fun finish(ticket:Ticket)=AppMutationGate.read{release(ticket,false)}
}
