package com.nekobot.app.ui.screens.aiconfig

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.nekobot.app.R
import com.nekobot.app.data.model.BenchmarkVote
import com.nekobot.app.data.model.BenchmarkModel
import com.nekobot.app.data.model.BenchmarkReply
import com.nekobot.app.data.model.BenchmarkHistory
import com.nekobot.app.data.model.BenchmarkScene
import com.nekobot.app.data.model.blindPair
import com.nekobot.app.data.model.scoreRound
import com.nekobot.app.ui.BaseViewModel
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class BenchmarkPage { BOARD, SETUP, RUN, RATE, RESULTS }

internal class RoleplayBenchmarkViewModel : BaseViewModel() {
    private val repository = unified
    var page by mutableStateOf(BenchmarkPage.BOARD)
        private set
    var models by mutableStateOf(emptyList<BenchmarkModel>())
        private set
    var history by mutableStateOf(BenchmarkHistory())
        private set
    var selected by mutableStateOf(listOf<BenchmarkModel>())
        private set
    var blind by mutableStateOf(true)
    var scenes by mutableStateOf(emptyList<BenchmarkScene>())
        private set
    var pairs by mutableStateOf(emptyList<List<BenchmarkReply>>())
        private set
    var votes by mutableStateOf(emptyMap<Int, BenchmarkVote>())
        private set
    var sceneIndex by mutableStateOf(0)
        private set
    var completed by mutableStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Int?>(null)
        private set
    private var job: Job? = null
    private var tag = ""
    private val partial = mutableMapOf<BenchmarkModel, String>()

    init { reload() }

    private fun work(error: Int, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        job = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure = error
            } finally {
                busy = false
            }
        }
    }

    fun reload() = work(R.string.bench_storage_error) {
        models = repository.benchmarkModels()
        history = repository.benchmarkHistory()
    }

    fun setup() {
        if (busy) return
        selected = if (models.size == 2) models else emptyList()
        page = BenchmarkPage.SETUP
    }

    fun toggle(model: BenchmarkModel) {
        if (model in selected) selected -= model
        else if (selected.size < 2) selected += model
    }

    fun start(tasks: List<BenchmarkScene>) {
        if (busy || page != BenchmarkPage.SETUP || selected.size != 2) return
        tag = "benchmark-" + UUID.randomUUID()
        // 仅在开始新一轮时抽题，重组、切换评分页和失败重试均复用本轮场景。
        page = BenchmarkPage.RUN
        generate(tasks)
    }

    fun generate(pool: List<BenchmarkScene>) {
        if (page != BenchmarkPage.RUN) return
        work(R.string.bench_request_error) {
            if (scenes.isEmpty()) {
                try {
                    scenes = repository.drawBenchmark(pool, blind)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failure = R.string.bench_storage_error
                    return@work
                }
            }
            // 保留已成功的回答，重试只补缺失项。展示顺序和调用顺序独立随机。
            for (scene in scenes.drop(pairs.size)) {
                for (model in selected.shuffled()) {
                    if (model in partial) continue
                    partial[model] = repository.benchmarkReply(model, scene, tag)
                    completed++
                }
                pairs = pairs + listOf(blindPair(scene, partial))
                partial.clear()
            }
            page = BenchmarkPage.RATE
            if (!blind) persist()
        }
    }

    fun vote(sceneId: Int, choice: BenchmarkVote) {
        if (busy || page != BenchmarkPage.RATE || !blind || scenes[sceneIndex].id != sceneId) return
        votes = votes + (sceneId to choice)
        if (sceneIndex < scenes.lastIndex) move(1)
    }

    fun move(delta: Int) {
        if (!busy && sceneIndex + delta in scenes.indices) sceneIndex += delta
    }

    fun submit() {
        if (blind && scenes.any { it.id !in votes }) return
        if (page == BenchmarkPage.RATE) work(R.string.bench_storage_error) { persist() }
    }

    private suspend fun persist() {
        val round = scoreRound(tag, pairs, if (blind) votes else null)
        try {
            history = repository.saveBenchmark(round)
            sceneIndex = 0
            page = BenchmarkPage.RESULTS
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failure = R.string.bench_storage_error
        }
    }

    fun clear() = work(R.string.bench_storage_error) {
        repository.clearBenchmark()
        history = BenchmarkHistory()
    }

    fun board() {
        if (busy && page != BenchmarkPage.RUN) return
        if (page == BenchmarkPage.RUN) {
            job?.cancel()
            repository.cancelStatelessRequests(tag)
        }
        failure = null
        sceneIndex = 0
        completed = 0
        scenes = emptyList()
        pairs = emptyList()
        votes = emptyMap()
        partial.clear()
        page = BenchmarkPage.BOARD
    }

    override fun onCleared() {
        if (page == BenchmarkPage.RUN) repository.cancelStatelessRequests(tag)
        super.onCleared()
    }
}
