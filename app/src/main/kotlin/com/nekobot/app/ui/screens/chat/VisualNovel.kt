package com.nekobot.app.ui.screens.chat

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.UpdateSessionRequest
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nekobot.app.R
import com.nekobot.app.data.model.Message
import com.nekobot.app.ui.components.NekoSheet
import com.nekobot.app.ui.components.NekoSheetHeader
import kotlinx.coroutines.delay

internal val novelInk = Color(0xFF10151D)
internal val novelGold = Color(0xFFFFD79D)
internal val novelPaper = Color(0xFFFFFAF2)

@Composable
internal fun VisualNovel(
    lines: List<NovelLine>,
    title: String,
    scene: String,
    background: String?,
    choices: List<PlotChoice>,
    choicesLoading: Boolean,
    canReply: Boolean,
    busy: Boolean,
    waiting: Boolean,
    hasOlder: Boolean,
    loadingOlder: Boolean,
    loadOlder: () -> Unit,
    onSend: (String, String?) -> Boolean,
    onContinue: ((Message) -> Unit)?,
    onStop: () -> Unit,
    onExit: () -> Unit,
    session: Session,
    sessionKey: String,
    saving: Boolean = false,
    onSettings: (UpdateSessionRequest) -> Unit = {},
    onRegenerate: () -> Unit = {},
    ttsStates: Map<String, MessageTtsUiState> = emptyMap(),
    onSpeak: (Message) -> Unit = {},
    onPrepareLive: (suspend () -> NovelLiveTurn)? = null
) {
    // 跟读时锚点为空。回看时锚定消息 ID，历史前插与新回复都不改变读到的位置。
    var anchor by rememberSaveable { mutableStateOf<String?>(null) }
    var history by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var auto by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    val index = anchor?.let { id -> lines.indexOfLast { it.key == id }.takeIf { it >= 0 } } ?: lines.lastIndex
    val line = lines.getOrNull(index)
    val latest = index == lines.lastIndex
    // 从发送成功到用户气泡入列之间，画面可能仍停在上一条角色对白。
    var sent by remember(line?.key) { mutableStateOf(false) }
    val characterSpeaking = line?.message?.isUser == false && !sent
    val image = stringResource(R.string.chat_media_image)
    val paragraphs = remember(line?.message?.content, image) { novelParagraphs(line?.message?.displayContent.orEmpty(), image) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var call by remember(sessionKey) { mutableStateOf<NovelLiveCall?>(null) }
    val active = lifecycle == Lifecycle.State.RESUMED && !history && !settings && !hidden && call == null
    val speech = rememberNovelSpeech(active) { text -> draft = if (draft.isBlank()) text else "$draft $text" }
    val tts = session.ttsOn
    val voice = line?.message?.id?.let(ttsStates::get)
    val voiceState = voice?.status
    val audio = line?.message?.audioUrl?.takeIf { characterSpeaking && it.isNotBlank() && voiceState != MessageTtsStatus.Stale }
    val latestAudio = lines.lastOrNull()?.takeUnless { it.message.isUser }?.let { it.key to it.message.audioUrl }
    var previousAudio by remember { mutableStateOf(latestAudio) }
    var requestedVoice by remember { mutableStateOf<String?>(null) }
    var lastPageCount by remember { mutableIntStateOf(0) }
    var pageNumber by rememberSaveable { mutableIntStateOf(0) }
    var pageKey by rememberSaveable { mutableStateOf<String?>(null) }
    val currentKey = line?.let { it.key + "/" + it.message.variantIndex }

    var voiceEnded by remember(currentKey) { mutableStateOf(false) }

    val liveCall = call
    fun hangUp() {
        call = null
        pageKey = currentKey
        pageNumber = Int.MAX_VALUE
        voiceEnded = true
    }
    val livePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            Toast.makeText(context, R.string.chat_voice_permission_required, Toast.LENGTH_SHORT).show()
        } else if (canReply && !busy && !speech.listening && onPrepareLive != null) {
            auto = false
            anchor = null
            requestedVoice = null
            speech.stopPlayback()
            call = NovelLiveCall(context, scope)
        }
    }
    if (liveCall != null) {
        var started by remember(liveCall) { mutableStateOf(false) }
        DisposableEffect(liveCall) { onDispose { liveCall.release() } }
        LaunchedEffect(liveCall, lifecycle, canReply) {
            when {
                !canReply || onPrepareLive == null -> hangUp()
                lifecycle == Lifecycle.State.RESUMED -> {
                    started = true
                    liveCall.connect(onPrepareLive)
                }
                // 权限回调可能先于首次恢复前台到达，此时等到 RESUMED 再打开麦克风。
                started || lifecycle < Lifecycle.State.STARTED -> hangUp()
            }
        }
    }

    // 音频覆盖整条消息。从中间页点重播时，先回到音频开头对应的页面。
    fun playVoice(url: String) {
        pageKey = currentKey
        pageNumber = 0
        voiceEnded = false
        speech.play(url) { voiceEnded = true }
    }

    LaunchedEffect(line?.key, tts, latestAudio, audio, voiceState) {
        val fresh = latestAudio != previousAudio
        previousAudio = latestAudio
        if (active && tts && voiceState == MessageTtsStatus.Error && (fresh || requestedVoice != null)) {
            android.widget.Toast.makeText(context, voice?.error ?: context.getString(R.string.tts_synthesis_failed),
                android.widget.Toast.LENGTH_SHORT).show()
        }
        if (!tts || requestedVoice != line?.key || voiceState == MessageTtsStatus.Error) requestedVoice = null
        if (active && tts && audio != null && (latest && fresh || requestedVoice != null)) {
            requestedVoice = null
            playVoice(audio)
        } else if (!tts || audio == null) speech.stopPlayback()
    }
    fun goTo(target: Int, page: Int = 0) {
        val next = lines.getOrNull(target) ?: return
        anchor = if (target == lines.lastIndex) null else next.key
        pageKey = next.key + "/" + next.message.variantIndex
        pageNumber = page
        // 手动翻页后让读者停在所选页，避免旧音频再把页面带走。
        voiceEnded = false
        speech.stopPlayback()
    }

    Dialog(
        onDismissRequest = {
            when {
                liveCall != null -> hangUp()
                hidden -> hidden = false
                settings -> settings = false
                speech.recording -> speech.cancel()
                else -> onExit()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            // 让滑入时露出的聊天页保持原亮度，避免叠加系统弹窗动画。
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
            onDispose {}
        }
        var entered by rememberSaveable { mutableStateOf(false) }
        val entrance = remember { Animatable(if (entered || !appearanceMotionAllowed()) 1f else 0f) }
        LaunchedEffect(Unit) {
            if (entrance.value < 1f) entrance.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
            entered = true
        }
        Box(Modifier.fillMaxSize().graphicsLayer {
            translationX = size.width * (1f - entrance.value)
        }.background(novelInk)) {
            // 设置期间锁定预览对象，避免群聊新消息到达时给另一位角色换图。
            val previewLine = remember(settings) { line }
            var starting by remember { mutableStateOf(false) }
            var waitForModel by remember(currentKey) { mutableStateOf(true) }
            LaunchedEffect(starting, currentKey) {
                if (starting) {
                    delay(2400)
                    waitForModel = false
                }
            }
            var beat by remember(currentKey) { mutableStateOf(LiveBeat()) }
            var trigger by remember(currentKey) { mutableStateOf("") }
            NovelStage(sessionKey, if (settings) previewLine else line, background, hidden, settings,
                liveCall?.beat ?: beat, liveCall?.beat?.offset?.toString() ?: trigger,
                liveCall?.speaking ?: characterSpeaking,
                if (liveCall != null) liveCall::mouthOpening else speech::mouthOpening,
                session, canReply && !saving && !busy,
                onSettings, onStarting = { starting = it }) { settings = false }
            if (!settings) BoxWithConstraints(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)).padding(horizontal = 8.dp)) {
                val focus = remember { FocusRequester() }
                val keyboard = LocalSoftwareKeyboardController.current
                val focusManager = LocalFocusManager.current
                val density = LocalDensity.current
                val wide = maxWidth > maxHeight
                val typing = WindowInsets.ime.getBottom(density) > 0
                val split = liveCall == null && wide && maxWidth >= 560.dp && canReply && session.plotMode == true
                val panelWidth = minOf(if (split) maxWidth * .53f else maxWidth, 768.dp)
                val textWidth = with(density) { (panelWidth - 32.dp).roundToPx().coerceAtLeast(1) }
                val textStyle = TextStyle(color = novelPaper, fontSize = 18.sp, lineHeight = 29.sp)
                val measurer = rememberTextMeasurer()
                val lineHeight = with(density) { textStyle.lineHeight.toDp() }
                val rows = minOf(if (wide) 3 else 5, ((maxHeight - 208.dp) / lineHeight).toInt().coerceAtLeast(1))
                val content = if (liveCall == null) paragraphs else listOf(liveCall.subtitle)
                val pages = remember(content, textWidth, rows, measurer) {
                    novelPages(content) { text ->
                        val layout = measurer.measure(AnnotatedString(text), textStyle,
                            maxLines = rows, constraints = Constraints(maxWidth = textWidth), skipCache = true)
                        layout.getLineEnd(layout.lineCount - 1)
                    }
                }
                if (liveCall != null) {
                    NovelCallPanel(liveCall, session.characterName ?: session.senderName ?: title,
                        pages.lastOrNull(), textStyle, rows,
                        Modifier.align(Alignment.BottomCenter).width(panelWidth),
                        retry = { call = NovelLiveCall(context, scope) }, hangUp = ::hangUp)
                    return@BoxWithConstraints
                }
                val page = if (currentKey == pageKey) pageNumber.coerceIn(0, pages.lastIndex.coerceAtLeast(0)) else 0
                val body = pages.getOrNull(page) ?: stringResource(R.string.novel_start)
                val role = line?.message?.isUser == false && pages.isNotEmpty()
                val narration = remember(pages) { novelNarration(pages) }
                val timing = remember(body, role, narration, page) {
                    NovelTiming(body, role, narration.getOrNull(page) ?: BooleanArray(body.length))
                }
                val voiceRange = remember(pages, page) { voicePageRange(pages, page) }
                SideEffect { lastPageCount = pages.size }
                val atEnd = latest && page >= pages.lastIndex
                var revealed by remember(currentKey, page, body) { mutableStateOf(voiceEnded) }

                val composing = atEnd && canReply && !busy
                val plot = session.plotMode == true && line?.message?.isUser == false
                fun submit(text: String, id: String?) {
                    if (text.isBlank() || !composing || speech.listening) return
                    if (onSend(text, id)) {
                        sent = true
                        speech.stopPlayback()
                        draft = ""
                        anchor = null
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                }
                fun advance() {
                    when {
                        !revealed -> revealed = true
                        page < pages.lastIndex -> goTo(index, page + 1)
                        !latest -> goTo(index + 1)
                        composing && !speech.listening -> {
                            auto = false
                            focus.requestFocus()
                            keyboard?.show()
                        }
                    }
                }

                // 同一条消息内，语音和打字机共用分页时间轴。解码器可能稍后才报告总时长。
                LaunchedEffect(active, speech.playing, currentKey, pages, page, voiceEnded) {
                    if (!active || !role) return@LaunchedEffect
                    if (voiceEnded) {
                        // 尾页很短时，播放结束回调可能比最后一次进度采样先到。
                        pageKey = currentKey
                        pageNumber = pages.lastIndex
                        revealed = true
                        return@LaunchedEffect
                    }
                    if (page >= pages.lastIndex) return@LaunchedEffect
                    while (speech.playing) {
                        val position = speech.progress()
                        if (position != null && position >= voiceRange.endInclusive) {
                            pageKey = currentKey
                            pageNumber = page + 1
                            return@LaunchedEffect
                        }
                        delay(32)
                    }
                }

                LaunchedEffect(active, speech.playing, auto, currentKey, page, body, revealed, atEnd, index) {
                    if (!active || !revealed) return@LaunchedEffect
                    if (speech.playing) {
                        // 未知时长的音频沿用逐字节奏，缓冲后若取得时长则交回语音进度控制。
                        if (page < pages.lastIndex && speech.progress() == null) {
                            delay(novelReadDelay(body))
                            if (speech.playing && speech.progress() == null) {
                                pageKey = currentKey
                                pageNumber = page + 1
                            }
                        }
                        return@LaunchedEffect
                    }
                    if (!auto || voiceEnded && page < pages.lastIndex) return@LaunchedEffect
                    if (atEnd) auto = false
                    else {
                        delay(novelReadDelay(body))
                        advance()
                    }
                }
                if (hidden) {
                    Box(Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.novel_show)) { hidden = false })
                } else {
                    Box(Modifier.fillMaxSize().testTag("novel-stage").clickable(
                        onClickLabel = stringResource(if (!revealed) R.string.novel_reveal else if (atEnd) R.string.novel_reply else R.string.novel_next)
                    ) { advance() })
                    if (!typing) Row(Modifier.fillMaxWidth().align(Alignment.TopCenter), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onExit) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.novel_exit), tint = novelPaper)
                        }
                        Text(if (latest && scene.isNotBlank()) scene else title, Modifier.weight(1f),
                            color = novelPaper, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (canReply && onPrepareLive != null) {
                            IconButton(enabled = !busy && !speech.listening && !choicesLoading, onClick = {
                                livePermission.launch(Manifest.permission.RECORD_AUDIO)
                            }) {
                                Icon(Icons.Outlined.Call, stringResource(R.string.live_start), tint = novelGold)
                            }
                        }
                        IconButton(onClick = { history = true; auto = false }) {
                            Icon(Icons.Outlined.History, stringResource(R.string.novel_history), tint = novelPaper)
                        }
                        IconButton(onClick = { settings = true; auto = false }) {
                            Icon(Icons.Outlined.Tune, stringResource(R.string.novel_settings), tint = novelPaper)
                        }
                        IconButton(onClick = { hidden = true }) {
                            Icon(Icons.Outlined.VisibilityOff, stringResource(R.string.novel_hide), tint = novelPaper)
                        }
                    }
                    val showChoices = composing && plot && !typing && draft.isEmpty() && !speech.listening &&
                        !choicesLoading && choices.isNotEmpty() && choices.none { it.selected }
                    if (showChoices && split) {
                        NovelOptions(choices, Modifier.align(Alignment.CenterEnd).width(maxWidth * .44f)
                            .padding(top = 48.dp, bottom = 8.dp)) { submit(it.title, it.id) }
                    }
                    val showKeyboardPreview = typing && composing && !wide
                    Column(Modifier.align(if (split && !typing) Alignment.BottomStart else Alignment.BottomCenter)
                        .width(if (typing) maxWidth else panelWidth).imePadding().padding(bottom = 8.dp)
                        .graphicsLayer {
                            translationY = 24.dp.toPx() * (1f - entrance.value)
                            alpha = entrance.value
                        }) {
                        if (showChoices && !split) {
                            val available = this@BoxWithConstraints.maxHeight - lineHeight * rows - 218.dp
                            NovelOptions(choices, Modifier.heightIn(max = available.coerceAtLeast(48.dp))) {
                                submit(it.title, it.id)
                            }
                        }
                        if (!typing || !composing) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 44.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(line?.speaker ?: title, Modifier.widthIn(max = panelWidth * .48f), color = novelGold,
                                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(12.dp))
                                Box(Modifier.size(6.dp).rotate(45f).background(novelGold))
                                HorizontalDivider(Modifier.weight(1f), color = novelGold.copy(alpha = 0.44f))
                                if (pages.size > 1) Text("${page + 1} / ${pages.size}", Modifier.padding(start = 12.dp),
                                    color = novelPaper.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium)
                                val speakable = tts && canReply && !busy && line?.message?.isUser == false &&
                                    !line.message.id.isNullOrBlank()
                                if (voiceState == MessageTtsStatus.Generating && tts) {
                                    CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = novelGold, strokeWidth = 2.dp)
                                } else if (audio != null || speakable) {
                                    IconButton(enabled = !speech.listening, onClick = {
                                        auto = false
                                        when {
                                            speech.playing -> speech.stopPlayback()
                                            audio != null -> playVoice(audio)
                                            else -> {
                                                requestedVoice = line.key
                                                onSpeak(line.message)
                                            }
                                        }
                                    }) {
                                        Icon(if (speech.playing) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                            stringResource(if (speech.playing) R.string.chat_stop else R.string.novel_voice), tint = novelGold)
                                    }
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                .height(lineHeight * rows + 8.dp).padding(top = 4.dp)) {
                                key(currentKey, page, body) {
                                    val reading = active && !(role && starting && waitForModel && !speech.playing)
                                    NovelDialogue(body, textStyle, revealed, reading, timing, speech, voiceRange,
                                        perform = { next ->
                                            beat = next
                                            // 进入新对白时已处于默认姿态，避免打字开始时再次播放。
                                            trigger = if (next.offset == 0) "" else "$currentKey/$page/${next.offset}"
                                        },
                                        finish = { revealed = true })
                                }
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    auto = false
                                    when {
                                        page > 0 -> goTo(index, page - 1)
                                        index > 0 -> goTo(index - 1, Int.MAX_VALUE)
                                        hasOlder -> history = true
                                    }
                                }, enabled = page > 0 || index > 0 || hasOlder) {
                                    Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.novel_previous),
                                        tint = novelPaper.copy(alpha = if (page > 0 || index > 0 || hasOlder) 1f else .32f))
                                }
                                TextButton(onClick = { auto = !auto }, enabled = !atEnd || auto,
                                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Icon(if (auto) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null,
                                        Modifier.size(18.dp), tint = if (auto) novelGold else novelPaper.copy(alpha = if (atEnd) .4f else 1f))
                                    Text(stringResource(if (auto) R.string.novel_pause else R.string.novel_auto),
                                        color = if (auto) novelGold else novelPaper.copy(alpha = if (atEnd) .4f else 1f), maxLines = 1)
                                }
                                if (!atEnd) IconButton(onClick = { auto = false; advance() }) {
                                    Icon(Icons.Outlined.ChevronRight, stringResource(R.string.novel_next), tint = novelPaper)
                                }
                                Spacer(Modifier.weight(1f))
                                when {
                                    !atEnd -> TextButton(onClick = { auto = false; goTo(lines.lastIndex, Int.MAX_VALUE) }) {
                                        Icon(Icons.Outlined.SkipNext, stringResource(R.string.chat_jump_to_latest), tint = novelGold)
                                        Text(stringResource(R.string.novel_latest), color = novelGold)
                                    }
                                    busy -> {
                                        Text(stringResource(if (waiting) R.string.novel_waiting else R.string.chat_typing),
                                            Modifier.weight(2f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            color = novelPaper, style = MaterialTheme.typography.labelMedium)
                                        IconButton(onClick = onStop) {
                                            Icon(Icons.Outlined.Stop, stringResource(R.string.chat_stop), tint = novelGold)
                                        }
                                    }
                                    composing && plot && choicesLoading -> LinearProgressIndicator(Modifier.weight(1f), color = novelGold)
                                }
                            }
                        }
                        if (showKeyboardPreview) Text(body, Modifier.fillMaxWidth().background(novelInk.copy(alpha = .84f))
                            .padding(12.dp), color = novelPaper, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (composing) {
                            NovelComposer(draft, { draft = it }, speech, focus, { submit(draft, null) },
                                onContinue = if (onContinue != null && line != null && !line.message.isUser &&
                                    !line.message.id.isNullOrBlank()) ({
                                    speech.stopPlayback()
                                    pageKey = currentKey
                                    pageNumber = lastPageCount
                                    onContinue(line.message)
                                }) else null,
                                onRegenerate = onRegenerate.takeIf { plot && !choicesLoading && !saving })
                        }
                    }
                }
            }
        }
        if (history) {
            NovelHistory(lines, hasOlder, loadingOlder, loadOlder, { history = false }) {
                goTo(it)
                history = false
            }
        }
    }
}

@Composable
private fun NovelDialogue(
    text: String, style: TextStyle, revealed: Boolean, active: Boolean,
    timing: NovelTiming, speech: NovelSpeech, voiceRange: ClosedFloatingPointRange<Double>,
    perform: (LiveBeat) -> Unit, finish: () -> Unit
) {
    var offset by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableIntStateOf(0) }
    var voiceCursor by remember(speech.playing) { mutableIntStateOf(0) }
    val playing = speech.playing
    DisposableEffect(timing) {
        speech.narrating = timing.ticks.firstOrNull()?.narrating == true
        onDispose { speech.narrating = false }
    }
    LaunchedEffect(revealed, active, playing, timing) {
        if (!active) return@LaunchedEffect
        val ticks = timing.ticks
        if (revealed && !playing) {
            speech.narrating = ticks.lastOrNull()?.narrating == true
            // 快进只落到最终表情，不连放未读的动作。
            if (cursor < ticks.size) {
                val face = ticks.lastOrNull { it.beat != null }?.beat?.face ?: LiveCue.NEUTRAL
                perform(LiveBeat(text.length, face, LiveCue.NEUTRAL))
                cursor = ticks.size
            }
            return@LaunchedEffect
        }
        if (cursor == 0) perform(LiveBeat())
        // 已读消息点重播时保留文字，仅让表演从头跟随语音。
        var index = if (playing) voiceCursor else cursor
        speech.narrating = ticks.getOrNull((index - 1).coerceAtLeast(0))?.narrating == true
        if (playing && index == 0) {
            // 等待解码器报告时长。直播或未知时长的音频仍按打字节奏播放。
            for (attempt in 0 until 20) {
                if (speech.progress() != null) break
                delay(25)
            }
        }
        while (index < ticks.size) {
            val position = if (playing) speech.progress() else null
            val elapsed = position?.let { voiceElapsed(it, voiceRange, timing.duration) }
            if (elapsed != null && elapsed >= 0 && elapsed < ticks[index].startMs) {
                delay(24)
                continue
            }
            // 快进或缓冲恢复时一次追上播放进度，只发送最后一个表演指令。
            var next = ticks[index++]
            var event = next.beat
            while (elapsed != null && index < ticks.size && ticks[index].startMs <= elapsed) {
                next = ticks[index++]
                next.beat?.let { event = it }
            }
            speech.narrating = next.narrating
            event?.let(perform)
            if (playing) voiceCursor = index
            if (!revealed) {
                offset = next.offset
                cursor = index
            }
            if (elapsed == null || elapsed < 0) {
                delay(((ticks.getOrNull(index)?.startMs ?: timing.duration) - next.startMs).toLong())
            }
        }
        if (!revealed) finish()
    }
    // 保留完整排版，只改变未读部分的透明度，单词和标点不会随打字跳行。
    Text(buildAnnotatedString {
        append(text)
        if (!revealed && offset < text.length) addStyle(SpanStyle(color = Color.Transparent), offset, text.length)
    }, style = style, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun NovelHistory(
    lines: List<NovelLine>, hasOlder: Boolean, loadingOlder: Boolean, loadOlder: () -> Unit,
    dismiss: () -> Unit, select: (Int) -> Unit
) {
    val image = stringResource(R.string.chat_media_image)
    NekoSheet(onDismissRequest = dismiss) {
        NekoSheetHeader(stringResource(R.string.novel_history), dismiss)
        val showOrder = lines.size > 1 || hasOlder
        val railWidth = if (showOrder) 60.dp else 0.dp
        val zone = remember { java.time.ZoneId.systemDefault() }
        Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            if (showOrder) {
                Row(Modifier.matchParentSize()) {
                    val ink = MaterialTheme.colorScheme.primary
                    Column(Modifier.width(railWidth).fillMaxHeight().padding(end = 12.dp, top = 12.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.novel_newest), color = ink, style = MaterialTheme.typography.labelSmall)
                        Canvas(Modifier.weight(1f).width(16.dp).padding(vertical = 6.dp)) {
                            val tip = Offset(center.x, size.height)
                            val stroke = 1.5.dp.toPx()
                            val wing = minOf(5.dp.toPx(), size.height)
                            drawLine(ink, Offset(center.x, 0f), tip, stroke)
                            drawLine(ink, tip, tip - Offset(wing, wing), stroke)
                            drawLine(ink, tip, tip - Offset(-wing, wing), stroke)
                        }
                        Text(stringResource(R.string.novel_older), color = ink, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().padding(start = railWidth)) {
                items(lines.size) { offset ->
                    val index = lines.lastIndex - offset
                    val line = lines[index]
                    Column(Modifier.fillMaxWidth().clickable { select(index) }.padding(vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(line.speaker, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                                color = if (line.message.isUser) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val stamp = remember(line.message.timestamp, zone) {
                                formatMessageTimestamp(line.message.timestamp, zone, "")
                            }
                            if (stamp.isNotEmpty()) Text(stamp, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(novelParagraphs(line.message.displayContent.take(240), image).joinToString("  "),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (hasOlder) item {
                    TextButton(onClick = loadOlder, enabled = !loadingOlder, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.chat_load_older_messages))
                    }
                }
            }
        }
    }
}
