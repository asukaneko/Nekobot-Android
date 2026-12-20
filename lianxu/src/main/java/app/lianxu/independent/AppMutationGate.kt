package app.lianxu.independent

/** Short local mutations/commit checks share this gate; never held while calling a provider. */
object AppMutationGate {
    private val lock=Any()
    /** Global configuration/data generation used by existing guards and config stamps. */
    private var revision=0L
    /** Data-only generation: model configuration edits/selection changes do not advance it. */
    private var dataRevision=0L
    fun epoch():Long=synchronized(lock){revision}
    fun dataEpoch():Long=synchronized(lock){dataRevision}
    fun <T> read(action:()->T):T=synchronized(lock){action()}
    /** Model/config writes advance only the global generation. */
    fun <T> write(action:()->T):T=synchronized(lock){action().also{revision++}}
    /** Data writes (messages/roles/restores/clears) advance both generations on success. */
    fun <T> writeData(action:()->T):T=synchronized(lock){action().also{revision++;dataRevision++}}
}
