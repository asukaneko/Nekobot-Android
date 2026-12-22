package app.lianxu.independent

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.TimeUnit
import java.io.IOException

internal object ChatVoiceDelivery {
    val pending = MutableStateFlow(emptySet<String>())
    /** Same pending keys grouped by role; kept in step with [pending] under the object lock. */
    val pendingByRole = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val revision = MutableStateFlow(0L)
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val tails = mutableMapOf<String, CompletableDeferred<Unit>>()
    private val activeIds = mutableSetOf<String>()
    val definition = OrderedChatReply.definition
    fun key(role:String,turn:String,attempt:Int,text:String) = stableDigest(listOf(role,turn,attempt.toString(),text).joinToString("\u0000"))
    fun file(context:Context,id:String) = File(File(context.cacheDir,"lianxu-reply-audio"),"$id.mp3")

    private fun addPending(role:String,id:String) {
        pending.update { it+id }
        pendingByRole.update { current ->
            current + (role to ((current[role] ?: emptySet()) + id))
        }
    }
    private fun removePending(role:String,id:String) {
        pending.update { it-id }
        pendingByRole.update { current ->
            val left=(current[role] ?: emptySet()) - id
            if(left.isEmpty()) current-role else current+(role to left)
        }
    }
    /** Pre-register a whole batch before any synthesis coroutine starts, so the UI never sees a text frame. */
    @Synchronized fun registerPending(context:Context,role:String,ids:Collection<String>) {
        val missing=ids.distinct().filterNot { file(context,it).isFile }
        if(missing.isEmpty())return
        missing.forEach { addPending(role,it) }
    }

    private fun safeReason(stage: VoiceStage, e: Exception): VoiceReason = when {
        e is BreezeBlueSpeechException -> when (e.code) {
            401 -> VoiceReason.HTTP_401
            403 -> VoiceReason.HTTP_403
            404 -> VoiceReason.HTTP_404
            429 -> VoiceReason.HTTP_429
            in 500..599 -> VoiceReason.HTTP_5XX
            else -> VoiceReason.entries.firstOrNull { it.name == e.reason.name } ?: VoiceReason.UNKNOWN
        }
        e is java.net.SocketTimeoutException -> VoiceReason.TIMEOUT
        e is IOException -> VoiceReason.IO
        stage == VoiceStage.DECODE -> VoiceReason.DECODER_ERROR
        else -> VoiceReason.UNKNOWN
    }

    fun submit(context:Context, role:String, id:String, valid:()->Boolean, trace:VoiceTrace?=null,
        visibility:(()->VoiceStatus)?=null, onFallback:(suspend()->Unit)?=null, synthesize:suspend()->ByteArray):Job? {
        return submitFile(file(context,id), role,id,valid,trace,visibility?.let { read ->
            suspend { withContext(Dispatchers.Main.immediate) { read() } }
        },decode={VoiceAudio.decode(it)},synthesize=synthesize,onFallback=onFallback)
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    @Synchronized internal fun submitFile(file:File, role:String, id:String, valid:()->Boolean,
        trace:VoiceTrace?, visibility:(suspend ()->VoiceStatus)?, decode:(File)->Unit, synthesize:suspend()->ByteArray):Job? =
        submitFile(file,role,id,valid,trace,visibility,decode,synthesize,null)

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    @Synchronized internal fun submitFile(file:File, role:String, id:String, valid:()->Boolean,
        trace:VoiceTrace?, visibility:(suspend ()->VoiceStatus)?, decode:(File)->Unit, synthesize:suspend()->ByteArray,
        onFallback:(suspend()->Unit)?):Job? {
        if(id in activeIds) return null
        val reported=java.util.concurrent.atomic.AtomicBoolean(false)
        fun outcome(status:VoiceStatus, reason:VoiceReason?=null) {
            if (trace == null || !reported.compareAndSet(false,true)) return
            ChatVoiceDiagnostics.outcome(trace,status,reason)
            if (visibility != null) scope.launch {
                val surface=try { visibility() } catch(e:CancellationException){throw e} catch(_:Exception){VoiceStatus.VISIBILITY_UNKNOWN}
                trace.record(VoiceStage.PRESENTATION,surface)
            }
        }
        if(file.isFile) {
            if(id in pending.value) { removePending(role,id);revision.update{it+1} }
            trace?.record(VoiceStage.CACHE,VoiceStatus.CACHE_HIT)
            outcome(VoiceStatus.AUDIO_READY)
            return null
        }
        activeIds+=id
        val previous=tails[role]
        val gate=CompletableDeferred<Unit>()
        tails[role]=gate
        trace?.record(VoiceStage.QUEUE, VoiceStatus.STARTED)
        addPending(role,id)
        val job=scope.launch(start=CoroutineStart.ATOMIC) {
            var temp: File?=null
            var stage=VoiceStage.QUEUE
            var started=System.nanoTime()
            var ready=false
            fun begin(next:VoiceStage) {
                stage=next; started=System.nanoTime()
                trace?.record(stage,VoiceStatus.STARTED)
            }
            fun end(status:VoiceStatus,reason:VoiceReason?=null) {
                trace?.record(stage,status,reason,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started))
            }
            suspend fun stillValid():Boolean {
                stage=VoiceStage.VALIDATE; started=System.nanoTime()
                currentCoroutineContext().ensureActive()
                if(valid()) return true
                end(VoiceStatus.CANCELLED,VoiceReason.STALE_TARGET_OR_MESSAGE)
                outcome(VoiceStatus.TEXT_FALLBACK,VoiceReason.STALE_TARGET_OR_MESSAGE)
                return false
            }
            try {
                previous?.join()
                currentCoroutineContext().ensureActive()
                if(!stillValid()) return@launch
                begin(VoiceStage.SYNTHESIS)
                val bytes=synthesize()
                end(VoiceStatus.SUCCEEDED)
                if(!stillValid()) return@launch
                begin(VoiceStage.TEMP_WRITE)
                val dir=requireNotNull(file.parentFile);dir.mkdirs()
                val f=File.createTempFile("reply-", ".tmp",dir);temp=f;f.writeBytes(bytes)
                end(VoiceStatus.SUCCEEDED)
                begin(VoiceStage.DECODE)
                decode(f)
                end(VoiceStatus.SUCCEEDED)
                if(stillValid()) {
                    begin(VoiceStage.CACHE)
                    currentCoroutineContext().ensureActive()
                    check(f.renameTo(file))
                    ready=true
                    end(VoiceStatus.SUCCEEDED)
                    outcome(VoiceStatus.AUDIO_READY)
                }
            } catch(e:CancellationException){
                end(VoiceStatus.CANCELLED)
                outcome(VoiceStatus.TEXT_FALLBACK)
                throw e
            } catch(e:Exception){
                val reason=if(stage==VoiceStage.CACHE && e is IllegalStateException) VoiceReason.RENAME_FAILED else safeReason(stage,e)
                end(VoiceStatus.FAILED,reason)
                outcome(VoiceStatus.TEXT_FALLBACK,reason)
            } finally {
                temp?.delete()
                try {
                    if(!ready)withContext(NonCancellable+Dispatchers.IO){runCatching{onFallback?.invoke()}}
                } finally {
                    synchronized(this@ChatVoiceDelivery){activeIds.remove(id);removePending(role,id);revision.update{it+1}}
                }
            }
        }
        job.invokeOnCompletion { _ ->
            if(!reported.get()) outcome(VoiceStatus.TEXT_FALLBACK)
            scope.launch {
                runCatching { previous?.join() }
                gate.complete(Unit)
                synchronized(this@ChatVoiceDelivery){
                    if(tails[role]===gate && gate.isCompleted) tails.remove(role)
                }
            }
        }
        job.start()
        return job
    }
}
