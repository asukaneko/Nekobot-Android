package com.nekobot.app.ui.screens.chat

import com.nekobot.app.data.local.extractLiveModel
import com.nekobot.app.data.local.LiveClip
import java.io.File
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class NovelLiveTest {
    private fun archive(vararg entries: Pair<String, String>) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    @Test fun nestedManifestResolvesClipsAndLipGroup() {
        val base = Files.createTempDirectory("demo").toFile()
        try {
            val data = archive(
                "demo/data/model.model3.json" to """{"FileReferences":{"Moc":"model.moc3","Textures":["../atlas.png"],
                    "Expressions":[{"Name":"happy","File":"face.exp3.json"}],
                    "Motions":{"Idle":[{"File":"a.motion3.json"}]}},"Groups":[{"Name":"LipSync","Ids":["Mouth"]}]}""",
                "demo/data/model.moc3" to "MOC3".padEnd(100),
                "demo/atlas.png" to "demo", "demo/data/face.exp3.json" to "{}",
                "demo/data/a.motion3.json" to "{}", "demo/data/nod.motion3.json" to "{}"
            )
            val model = extractLiveModel(data, base.resolve("model"))
            assertEquals(0, model.idle)
            assertEquals(1, LiveCue.NOD.match(model.motions))
            assertEquals(0, LiveCue.JOY.match(model.expressions))
            assertEquals(listOf("Mouth"), model.lips)
        } finally {
            base.deleteRecursively()
        }
    }

    @Test fun invalidArchiveCannotEscapeOrLeavePartialModel() {
        val base = Files.createTempDirectory("demo").toFile()
        try {
            val target = base.resolve("model")
            val data = archive("inside.png" to "demo", "../outside.png" to "demo")
            assertTrue(runCatching { extractLiveModel(data, target) }.isFailure)
            assertFalse(target.exists())
            assertFalse(base.resolve("outside.png").exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test fun unreadableAndInvalidArchivesGiveDifferentErrors() {
        val base = Files.createTempDirectory("demo").toFile()
        try {
            val folder = base.resolve("model")
            val invalid = assertThrows(java.util.zip.ZipException::class.java) {
                extractLiveModel("invalid".byteInputStream(), folder)
            }
            assertFalse(folder.exists())
            assertNotEquals(liveImportError(invalid), liveImportError(SecurityException()))
            assertEquals(liveImportError(invalid), liveImportError(java.io.EOFException()))
        } finally {
            base.deleteRecursively()
        }
    }

    @Test fun dialogueSelectsCue() {
        assertEquals(LiveCue.NOD, novelCue("点了点头。"))
        assertEquals(LiveCue.JOY, novelCue("She smiled."))
        assertEquals(LiveCue.SHY, novelCue("脸红了。"))
        assertEquals(LiveCue.NEUTRAL, novelCue("商店已经关门了。"))
    }

    @Test fun orderedExpressionsAndGesturesFollowTheRelevantWords() {
        val text = "她微笑着点了点头，停顿片刻，又皱眉摇头。"
        val beats = liveBeats(text)
        assertEquals(listOf(LiveCue.NOD, LiveCue.PAUSE, LiveCue.SHAKE), beats.map { it.action })
        assertEquals(listOf(LiveCue.JOY, LiveCue.JOY, LiveCue.ANGER), beats.map { it.face })
        assertEquals(listOf("微笑着点了点头", "停顿", "皱眉摇头").map { text.indexOf(it) + it.length }, beats.map { it.offset })
        assertTrue(beats[1].holdMs >= 500)
    }

    @Test fun pausesAndRepeatedHintsAreBounded() {
        val beats = liveBeats("微笑，微笑，微笑……然后低下头。")
        assertEquals(listOf(LiveCue.JOY, LiveCue.PAUSE, LiveCue.DOWN), beats.map { it.action })
        val timing = NovelTiming("好……嗯", true)
        assertEquals(1, timing.ticks.count { it.beat?.action == LiveCue.PAUSE })
        assertTrue(timing.ticks.last().startMs in 430..650)
        assertTrue(NovelTiming("微笑点头", false).ticks.none { it.beat != null })
        assertEquals(2, NovelTiming("😊", true).ticks.single().offset)
    }

    @Test fun narrationMutesLipsWithoutDroppingExpressionsOrQuotedDialogue() {
        val text = "（微笑）「开场」【点头】『继续』(停顿)[眨眼]结束"
        val timing = NovelTiming(text, true)
        val spoken = timing.ticks.filterNot { it.narrating }.map { text[it.offset - 1] }.joinToString("")
        assertEquals("「开场」『继续』结束", spoken)
        assertTrue(timing.ticks.any { it.narrating && it.beat?.face == LiveCue.JOY })
        assertTrue(timing.ticks.any { it.narrating && it.beat?.action == LiveCue.NOD })
        assertTrue(NovelTiming("【渐暗（门开", true).ticks.all { it.narrating })
        assertTrue(NovelTiming("［灯光］〔字幕〕｛注释｝", true).ticks.all { it.narrating })
    }

    @Test fun narrationFollowsNestedQuotesAndPageBreaks() {
        val pages = listOf("（动作【细", "节】「第", "一句」转身）『下", "一句』")
        val masks = novelNarration(pages)
        val spoken = pages.mapIndexed { page, text ->
            text.filterIndexed { index, _ -> !masks[page][index] }
        }
        assertEquals(listOf("", "第", "一句『下", "一句』"), spoken)
        val text = "「开始（转身）继续」"
        val mask = novelNarration(listOf(text)).single()
        assertEquals("「开始继续」", text.filterIndexed { i, _ -> !mask[i] })
    }

    @Test fun negationsAndPlainConversationDoNotTriggerEmotions() {
        assertTrue(liveBeats("她没有点头，也并不开心。").isEmpty())
        assertTrue(liveBeats("She did not smile. The node is in danger.").isEmpty())
        assertEquals(LiveCue.CONFUSED, novelCue("还有别的选择吗？"))
        assertEquals(LiveCue.SHY, novelCue("她臉紅了！？"))
        assertEquals(LiveCue.WINK, novelCue("她眨了一只眼。"))
        assertEquals(LiveCue.THINK, novelCue("彼は考え込んだ。"))
        assertEquals(LiveCue.TILT, novelCue("고개를 갸웃했다."))
    }

    @Test fun motionMatchingRotatesAndHonorsManualChoices() {
        val clips = listOf("normal_01", "nod_01", "nod_02", "nod_03").map { LiveClip(it, File(it)) }
        val cycle = LiveClipCycle()
        assertEquals(-1, cycle.pick(LiveCue.NEUTRAL, clips, -1, motion = true))
        assertEquals(listOf(1, 2, 3, 1), List(4) { cycle.pick(LiveCue.NOD, clips, -1, motion = true) })
        assertEquals(0, cycle.pick(LiveCue.NOD, clips, 0, motion = true))
        assertEquals(-2, cycle.pick(LiveCue.NOD, clips, -2, motion = true))
        assertEquals(0, cycle.pick(LiveCue.NEUTRAL, clips, -1))
    }

    @Test fun audioClockMapsToPageAndKeepsPauseWeights() {
        val pages = listOf("ab", "cdefgh")
        val range = voicePageRange(pages, 1)
        assertEquals(0, voiceElapsed(.25, range, 1200))
        assertEquals(600, voiceElapsed(.625, range, 1200))
        assertEquals(1200, voiceElapsed(1.0, range, 1200))
        assertTrue(NovelTiming("a…b", true).duration > NovelTiming("a,b", true).duration)
    }

    @Test fun lipSyncFollowsPlaybackTimeAndSilenceAcrossBuffers() {
        val levels = NovelMouthLevels()
        levels.flush(16000, 1, 2)
        fun samples(n: Int, value: Short) {
            val bytes = ByteBuffer.allocate(2*n).order(ByteOrder.nativeOrder())
            repeat(n) { bytes.putShort(value) }
            bytes.rewind()
            levels.handleBuffer(bytes)
        }
        samples(480, 0)
        samples(153, 5200)
        samples(327, -5200)
        samples(960, 0)
        levels.flush(16000, 1, 2)
        assertEquals(0f, levels.opening(0), .001f)
        assertTrue(levels.opening(34) > .5f)
        assertEquals(0f, levels.opening(94), .001f)
    }
}
