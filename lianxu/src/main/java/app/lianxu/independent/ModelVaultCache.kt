package app.lianxu.independent

import androidx.compose.runtime.mutableStateMapOf

/** Process-wide decrypted model configs and keys; wiped when settings change or the process dies. */
internal object ModelVaultCache {
    data class Snapshot(val directoryPath:String,val configs:List<ModelConfig>,val secrets:Map<String,String>,val readError:Boolean=false) {
        override fun toString()="Snapshot(directoryPath=$directoryPath, configs=${configs.size}, secrets=redacted)"
    }
    private val snapshots=mutableMapOf<String,Snapshot>()
    private val loads=mutableMapOf<String,Int>()
    private val versions=mutableStateMapOf<String,Long>()
    private val configVersions=mutableMapOf<String,Long>()
    private val bulkVersions=mutableMapOf<String,Long>()
    fun version(namespace:String):Long=versions[namespace]?:0L
    fun configVersion(namespace:String,id:String):Long=(configVersions["$namespace:$id"]?:0L)+(bulkVersions[namespace]?:0L)
    fun configChanged(namespace:String,id:String){val key="$namespace:$id";configVersions[key]=(configVersions[key]?:0L)+1L}
    fun allConfigsChanged(namespace:String){bulkVersions[namespace]=(bulkVersions[namespace]?:0L)+1L}

    fun peek(namespace:String,directoryPath:String):Snapshot?=snapshots[namespace]?.takeIf{it.directoryPath==directoryPath}

    fun getOrLoad(namespace:String,directoryPath:String,onMainThread:Boolean,load:()->Snapshot):Snapshot {
        peek(namespace,directoryPath)?.let{return it}
        check(!onMainThread){"model vault must not decrypt on the main thread"}
        val snapshot=load()
        require(snapshot.directoryPath==directoryPath)
        snapshots[namespace]=snapshot
        loads[namespace]=(loads[namespace]?:0)+1
        return snapshot
    }

    fun selectionChanged(namespace:String){versions[namespace]=version(namespace)+1L}
    fun invalidate(namespace:String){snapshots.remove(namespace);selectionChanged(namespace)}

    internal fun loadCount(namespace:String):Int=loads[namespace]?:0
    internal fun resetForTest(){snapshots.clear();loads.clear();versions.clear();configVersions.clear();bulkVersions.clear()}
}
