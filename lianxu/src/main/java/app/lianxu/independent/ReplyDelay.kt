package app.lianxu.independent

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest

internal object ReplyDelay {
    const val KEY = "reply-delay-seconds"
    const val WAIT_PREFIX = "local-reply-wait:"
    const val BATCH_PREFIX = "local-reply-batch:"
    const val DEFAULT = 2
    const val MAX_SECONDS = 30

    fun parse(value: String) = value.toIntOrNull()?.takeIf { it in 0..MAX_SECONDS }
    suspend fun seconds(store: Store) = parse(store.preference(KEY, "")) ?: DEFAULT
}

/** Leaving the chat releases this input even if its database write is still queued. */
internal class ReplyWait {
    private enum class State { COUNTDOWN, PAUSED, RELEASED }
    private val state = MutableStateFlow(State.COUNTDOWN to 0L)

    fun pause(value: Boolean) {
        val (old, generation) = state.value
        val next = if (value) State.PAUSED else State.COUNTDOWN
        if (old != State.RELEASED && old != next) state.value = next to generation + 1
    }
    fun release() { state.value = State.RELEASED to state.value.second }

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun await(seconds: Int) {
        if (seconds == 0) return
        state.mapLatest { (phase, _) ->
            when (phase) {
                State.COUNTDOWN -> delay(seconds * 1000L)
                State.PAUSED -> awaitCancellation()
                State.RELEASED -> Unit
            }
        }.first()
    }
}
