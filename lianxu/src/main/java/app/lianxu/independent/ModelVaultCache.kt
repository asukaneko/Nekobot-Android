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
    private val listeners=mutableMapOf<String,MutableSet<() -> Unit>>()
    internal fun addListener(namespace:String,listener:()->Unit){synchronized(listeners){listeners.getOrPut(namespace){mutableSetOf()}.add(listener)}}
    internal fun removeListener(namespace:String,listener:()->Unit){synchronized(listeners){listeners[namespace]?.let{set->set.remove(listener);if(set.isEmpty())listeners.remove(namespace)}}}
    private fun notifyChanged(namespace:String){
        val copy=synchronized(listeners){listeners[namespace]?.toList().orEmpty()}
        copy.forEach{runCatching{it()}}
    }
    fun version(namespace:String):Long=versions[namespace]?:0L
    fun configVersion(namespace:String,id:String):Long=(configVersions["$namespace:$id"]?:0L)+(bulkVersions[namespace]?:0L)
    fun configChanged(namespace:String,id:String){val key="$namespace:$id";configVersions[key]=(configVersions[key]?:0L)+1L}
    fun allConfigsChanged(namespace:String){bulkVersions[namespace]=(bulkVersions[namespace]?:0L)+1L;notifyChanged(namespace)}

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

    fun selectionChanged(namespace:String){versions[namespace]=version(namespace)+1L;notifyChanged(namespace)}
    fun invalidate(namespace:String){snapshots.remove(namespace);selectionChanged(namespace);notifyChanged(namespace)}
    /** Rebind only the immutable config instances in the cached snapshot; secrets and config versions stay intact. */
    fun rebindConfigs(namespace:String, directoryPath:String, transform:(ModelConfig)->ModelConfig){
        val snapshot=snapshots[namespace]?.takeIf{it.directoryPath==directoryPath}?:return
        snapshots[namespace]=snapshot.copy(configs=snapshot.configs.map(transform))
    }

    internal fun loadCount(namespace:String):Int=loads[namespace]?:0
    internal fun resetForTest(){snapshots.clear();loads.clear();versions.clear();configVersions.clear();bulkVersions.clear();ModelCatalogCache.resetForTest()}
}
