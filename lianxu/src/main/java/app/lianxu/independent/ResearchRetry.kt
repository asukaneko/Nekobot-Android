package app.lianxu.independent

import java.io.IOException
import kotlinx.coroutines.delay

internal sealed class ResearchConnectionFailure(message: String) : IOException(message)

/** Only adapters which can rule out duplicate charges may signal a replayable transport failure. */
internal class ResearchTransportFailure(message: String) : ResearchConnectionFailure(message)
internal class ResearchUncertainRequest : ResearchConnectionFailure("远端请求结果未知，已停止自动重发")

internal class ResearchRetry(private val wait: suspend (Long) -> Unit = { delay(it) }) {
    private var retries = 0

    suspend fun <T> read(checkCurrent: suspend () -> Unit, operation: suspend () -> T): T {
        while (true) {
            checkCurrent()
            try {
                return operation()
            } catch (e: ResearchTransportFailure) {
                if (retries == 5) throw e
                wait(250L shl retries++)
            }
        }
    }

    companion object {
        const val OFFLINE = "网络暂时连不上"
    }
}
