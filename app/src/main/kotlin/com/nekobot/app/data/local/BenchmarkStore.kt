package com.nekobot.app.data.local

import com.google.gson.Gson
import com.nekobot.app.data.model.BenchmarkHistory
import com.nekobot.app.data.model.BenchmarkRound
import com.nekobot.app.data.model.BenchmarkScene
import com.nekobot.app.data.model.drawBenchmarkScenes
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal class BenchmarkStore(private val file: File) {
    private val gson = Gson()
    private val lastDraw = drawPath(file)

    // 在调用模型前记录题号。中断、放弃和重启都不影响避重，也不生成虚假成绩。
    @Synchronized
    fun draw(pool: List<BenchmarkScene>, blind: Boolean): List<BenchmarkScene> {
        val previous = if (lastDraw.exists()) {
            gson.fromJson(lastDraw.readText(), IntArray::class.java).toSet()
        } else {
            history().rounds.firstOrNull()?.scores.orEmpty().map { it.scene }.toSet()
        }
        val scenes = drawBenchmarkScenes(pool, blind, previousIds = previous)
        write(lastDraw, scenes.map { it.id })
        return scenes
    }

    @Synchronized
    fun history(): BenchmarkHistory {
        if (!file.exists()) return BenchmarkHistory()
        val json = file.readText()
        if (json.trimStart().startsWith("[")) {
            val rounds = gson.fromJson(json, Array<BenchmarkRound>::class.java)
            return BenchmarkHistory.fromRounds(rounds.toList()).also { write(file, it) }
        }
        return requireNotNull(gson.fromJson(json, BenchmarkHistory::class.java))
    }

    @Synchronized
    fun save(round: BenchmarkRound): BenchmarkHistory {
        val current = history()
        val next = current.append(round)
        // 积分与明细一次原子替换，避免重启后漏算或重复结算。
        if (next !== current) write(file, next)
        return next
    }

    private fun write(target: File, data: Any) {
        val temp = File.createTempFile("benchmark", ".tmp", target.parentFile)
        try {
            temp.writeText(gson.toJson(data))
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    fun clear() {
        Files.deleteIfExists(lastDraw.toPath())
        Files.deleteIfExists(file.toPath())
    }

    companion object {
        fun drawPath(history: File) = File(history.parentFile, history.name + ".draw")
        fun path(directory: File, dbName: String) = File(directory, "roleplay_benchmark_${dbName.removeSuffix(".db")}.json")
    }
}
