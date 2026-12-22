package app.lianxu.independent

import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

internal data class VectorBackfillState(
    val running:Boolean=false,
    val indexed:Int=0,
    val indexable:Int=0,
    val oversized:Int=0,
    val addedThisRun:Int=0,
    val storageBytes:Long=0L,
    val modelLabel:String="",
    val configured:Boolean=false,
    val error:String=""
) {
    val pending:Int get()=(indexable-indexed).coerceAtLeast(0)
    val fraction:Float get()=if(!configured)0f else if(indexable<=0)1f else (indexed.toFloat()/indexable).coerceIn(0f,1f)
    internal fun withStatus(status:VectorIndexStatus)=copy(
        indexed=status.indexed,indexable=status.indexable,oversized=status.oversized,
        storageBytes=status.storageBytes,modelLabel=status.modelLabel,configured=status.configured
    )
    internal fun fromStatus(status:VectorIndexStatus)=VectorBackfillState(
        indexed=status.indexed,indexable=status.indexable,oversized=status.oversized,
        storageBytes=status.storageBytes,modelLabel=status.modelLabel,configured=status.configured
    )
}

internal data class BackfillItem(val id:String,val version:Int,val fingerprint:String)
internal data class BackfillPlan(val status:VectorIndexStatus,val items:List<BackfillItem>)
internal data class BackfillBatchOutcome(
    val remaining:List<BackfillItem>,
    val added:Int=0,
    val addedBytes:Long=0L,
    val failed:Boolean=false,
    val timeout:Boolean=false,
    val stopped:Boolean=false
)

/** Tells background auto-index to yield immediately while a manual backfill is active for that role. */
internal object VectorBackfillCoordinator {
    private val active=ConcurrentHashMap<String,Long>()
    fun begin(role:String):Long { val token=System.nanoTime();active[role]=token;return token }
    fun end(role:String,token:Long){active.remove(role,token)}
    fun isActive(role:String)=active.containsKey(role)
}

internal fun vectorStorageLabel(bytes:Long):String {
    val mb=bytes/(1024.0*1024.0)
    return if(bytes>0&&mb<0.05)"约 <0.1 MB" else String.format(java.util.Locale.US,"约 %.1f MB",mb)
}
internal fun vectorPercent(indexed:Int,indexable:Int):Int =
    if(indexable<=0)100 else ((indexed.toDouble()/indexable)*100).roundToInt().coerceIn(0,100)
internal fun vectorCount(value:Int)=String.format(java.util.Locale.US,"%,d",value)
internal fun encodedVectorBytes(dimensions:Int):Long=((dimensions.toLong()*8+2)/3)*4
internal fun isBackfillTimeout(error:Throwable):Boolean =
    generateSequence(error){it.cause}.any{it is SocketTimeoutException||it is kotlinx.coroutines.TimeoutCancellationException||it.javaClass.simpleName.contains("Timeout",true)}
