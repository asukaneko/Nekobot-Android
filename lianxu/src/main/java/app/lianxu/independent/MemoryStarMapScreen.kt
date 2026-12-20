package app.lianxu.independent

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Static-mode test seam: avoids infinite frame clocks so Compose waitForIdle never stalls. */
internal object StarMapMotionConfig {
    @Volatile var forceStaticForTest: Boolean = false
    /** Test's animator duration scale can be 0; this seam lets tests exercise the real animated path. */
    @Volatile var forceMotionForTest: Boolean = false
    @Volatile var fixedPhaseMs: Long = 900L
}

// Realistic obsidian deep-space & astronomical spectral palette
private val SpaceObsidianTop = Color(0xFF030610)
private val SpaceObsidianMid = Color(0xFF070E22)
private val SpaceObsidianDeep = Color(0xFF0B1630)
private val SpaceObsidianEnd = Color(0xFF040713)

private val SpectralGold = Color(0xFFFFD692)      // Golden giant (Capella)
private val SpectralTeal = Color(0xFF98E6DE)      // Soft emission nebula aquamarine
private val SpectralBlue = Color(0xFFA2CCFF)      // Blue-white Vega / Rigel
private val SpectralRose = Color(0xFFF4B2C6)      // Dusty rose-gold Antares
private val SpectralSilver = Color(0xFFD2DCF2)    // Legacy neutral starlight

private val StarChampagne = Color(0xFFF9E4B7)
private val StarPortalCyan = Color(0xFF9EE0FF)
private val StarInk = Color(0xFFFAF7F0)
private val StarMuted = Color(0xFFB8CAE8)

private val StarTextShadow = Shadow(color = Color(0xE6000000), offset = Offset(0f, 2f), blurRadius = 12f)
private val StarGoldGlowShadow = Shadow(color = Color(0x88FFE0A2), offset = Offset.Zero, blurRadius = 12f)

private fun starCategoryColor(category: MemoryCategory): Color = when (category) {
    MemoryCategory.EXPERIENCE_MEMORY -> SpectralGold
    MemoryCategory.PREFERENCE_BOUNDARY -> SpectralTeal
    MemoryCategory.STATE_FACT -> SpectralBlue
    MemoryCategory.COMMITMENT_OPEN -> SpectralRose
    else -> SpectralSilver
}

private fun pageNebulaColors(page: StarMapPage, memoryById: Map<String, StoredMemory>): Pair<Color, Color> {
    val dominant = page.stars.mapNotNull { memoryById[it.memoryId]?.category }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    return when (dominant) {
        MemoryCategory.EXPERIENCE_MEMORY -> Color(0xFFFFDA9E) to Color(0xFF78A2F5)
        MemoryCategory.PREFERENCE_BOUNDARY -> Color(0xFFB0ECE6) to Color(0xFF609EF2)
        MemoryCategory.STATE_FACT -> Color(0xFFBAD9FF) to Color(0xFF70C4E0)
        MemoryCategory.COMMITMENT_OPEN -> Color(0xFFF8C2D4) to Color(0xFF947CEC)
        else -> Color(0xFFCCC0FF) to Color(0xFF6698F5)
    }
}

private fun pageHeroWhisper(page: StarMapPage, memoryById: Map<String, StoredMemory>, query: String = ""): String {
    val q = query.trim()
    val pageMemories = page.stars.mapNotNull { memoryById[it.memoryId] }
    if (q.isNotEmpty()) {
        val hit = pageMemories.firstOrNull { it.text.contains(q, ignoreCase = true) }
        if (hit != null) return "“${hit.text.replace('\n', ' ').trim()}”"
    }
    val hero = pageMemories.firstOrNull { it.core } ?: pageMemories.firstOrNull()
    return hero?.text?.replace('\n', ' ')?.trim()?.let { "“$it”" }.orEmpty()
}

private fun starHashValue(value: String): Int {
    var h = 0x811c9dc5.toInt()
    for (c in value) {
        h = h xor c.code
        h *= 0x01000193
    }
    return h
}

private fun starHashUnit(value: String): Float = ((starHashValue(value) and 0x7fffffff) % 10000) / 10000f

@Composable private fun rememberStarMapMotion(): Boolean {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor
    val systemEnabled = scale?.let { it > 0f } ?: ValueAnimator.areAnimatorsEnabled()
    return when {
        StarMapMotionConfig.forceStaticForTest -> false
        StarMapMotionConfig.forceMotionForTest -> true
        else -> systemEnabled
    }
}

@Composable private fun rememberStarMapPhase(motion: Boolean): Float {
    return if (motion) {
        val transition = rememberInfiniteTransition(label = "星图流转")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable<Float>(tween(22000, easing = LinearEasing), RepeatMode.Restart),
            label = "星图相位"
        ).value
    } else {
        (StarMapMotionConfig.fixedPhaseMs % 22000L).toFloat() / 22000f
    }
}

/** Realistic optical star: incandescent pure-white pinpoint core + inverse-square bloom + tapered gradient diffraction spikes. */
private fun DrawScope.drawOpticalStar(
    center: Offset,
    sizePx: Float,
    color: Color,
    hero: Boolean,
    brightness: Float
) {
    if (brightness <= 0.02f || sizePx <= 0.3f) return
    val b = brightness.coerceIn(0f, 1.35f)
    // 1. Wide whisper-faint atmospheric scatter halo
    val outerR = sizePx * (if (hero) 5.6f else 4.1f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = (.34f * b).coerceIn(0f, 1f)),
            0.30f to color.copy(alpha = (.13f * b).coerceIn(0f, 1f)),
            0.68f to color.copy(alpha = (.03f * b).coerceIn(0f, 1f)),
            1f to Color.Transparent,
            center = center,
            radius = outerR
        ),
        radius = outerR,
        center = center
    )
    // 2. Bright inner stellar corona
    val midR = sizePx * (if (hero) 2.25f else 1.75f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = (.96f * b).coerceIn(0f, 1f)),
            0.32f to color.copy(alpha = (.68f * b).coerceIn(0f, 1f)),
            0.76f to color.copy(alpha = (.14f * b).coerceIn(0f, 1f)),
            1f to Color.Transparent,
            center = center,
            radius = midR
        ),
        radius = midR,
        center = center
    )
    // 3. Tapered optical telescope diffraction spikes (razor-thin gradient rays, never chunky cartoon triangles)
    if (sizePx >= 1.5f) {
        val spikeLen = sizePx * (if (hero) 4.1f else 2.45f)
        val spikeW = (if (hero) 1.05f else 0.68f).dp.toPx().coerceAtMost(sizePx * .35f)
        drawDiffractionSpike(center, 0f, spikeLen, spikeW, color, b * .94f)
        drawDiffractionSpike(center, 90f, spikeLen, spikeW, color, b * .94f)
        if (hero) {
            drawDiffractionSpike(center, 45f, spikeLen * .55f, spikeW * .62f, color, b * .56f)
            drawDiffractionSpike(center, -45f, spikeLen * .55f, spikeW * .62f, color, b * .56f)
        }
    }
    // 4. Tiny incandescent white-hot stellar core
    val coreR = (sizePx * (if (hero) .46f else .38f)).coerceAtLeast(.9.dp.toPx())
    drawCircle(Color.White.copy(alpha = (.98f * b).coerceIn(0f, 1f)), coreR, center)
}

private fun DrawScope.drawDiffractionSpike(
    center: Offset,
    angleDeg: Float,
    halfLen: Float,
    halfWidth: Float,
    color: Color,
    alpha: Float
) {
    val a = alpha.coerceIn(0f, 1f)
    rotate(angleDeg, center) {
        val brush = Brush.linearGradient(
            0f to Color.Transparent,
            0.34f to color.copy(alpha = .24f * a),
            0.47f to Color(0xFFFFFDF8).copy(alpha = .85f * a),
            0.50f to Color.White.copy(alpha = .98f * a),
            0.53f to Color(0xFFFFFDF8).copy(alpha = .85f * a),
            0.66f to color.copy(alpha = .24f * a),
            1f to Color.Transparent,
            start = Offset(center.x - halfLen, center.y),
            end = Offset(center.x + halfLen, center.y)
        )
        val path = Path().apply {
            moveTo(center.x - halfLen, center.y)
            quadraticTo(center.x, center.y - halfWidth, center.x + halfLen, center.y)
            quadraticTo(center.x, center.y + halfWidth, center.x - halfLen, center.y)
            close()
        }
        drawPath(path, brush)
    }
}

/** Paints a realistic 3D-tilted logarithmic spiral galaxy directly onto transparent space (zero edges/boxes). */
private fun DrawScope.drawSpiralGalaxy(
    center: Offset,
    scaleR: Float,
    coreColor: Color,
    armColor: Color,
    tiltDeg: Float,
    squashY: Float,
    spinRad: Float,
    seed: Int,
    active: Boolean,
    stepCount: Int
) {
    if (scaleR <= 2f) return
    val ambR = scaleR * 1.45f
    drawCircle(
        brush = Brush.radialGradient(
            0f to coreColor.copy(alpha = if (active) .34f else .24f),
            0.40f to armColor.copy(alpha = if (active) .15f else .10f),
            0.78f to armColor.copy(alpha = .025f),
            1f to Color.Transparent,
            center = center,
            radius = ambR
        ),
        radius = ambR,
        center = center
    )

    if (active) {
        val retR = scaleR * .95f
        val topLeft = Offset(center.x - retR, center.y - retR)
        val arcSize = Size(retR * 2f, retR * 2f)
        rotate((spinRad * 57.2958f) * 0.45f, center) {
            for (q in 0 until 4) {
                drawArc(
                    color = StarChampagne.copy(alpha = .24f),
                    startAngle = q * 90f + 18f,
                    sweepAngle = 50f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(.7.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }

    translate(center.x, center.y) {
        rotate(tiltDeg, Offset.Zero) {
            scale(scaleX = 1f, scaleY = squashY, pivot = Offset.Zero) {
                for (arm in 0 until 2) {
                    val baseA = arm * PI.toFloat() + spinRad
                    for (step in 0 until stepCount) {
                        val t = step.toFloat() / (stepCount - 1).coerceAtLeast(1)
                        val theta = baseA + t * 3.8f
                        val rad = t.pow(0.86f) * scaleR * .92f
                        val px = cos(theta) * rad
                        val py = sin(theta) * rad
                        val cloudR = scaleR * (.11f + (1f - t) * .13f)
                        val cloudAlpha = (1f - t * .80f) * (if (active) .16f else .12f)
                        val tint = if (step % 3 == 0) coreColor else armColor
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(tint.copy(alpha = cloudAlpha), Color.Transparent),
                                center = Offset(px, py),
                                radius = cloudR
                            ),
                            radius = cloudR,
                            center = Offset(px, py)
                        )
                        val j1 = starHashUnit("gx-$seed-$arm-$step") - .5f
                        val j2 = starHashUnit("gy-$seed-$arm-$step") - .5f
                        val sr = (.45f + (1f - t) * .72f).dp.toPx()
                        val sa = .28f + (1f - t) * .54f
                        val starTint = if (step % 2 == 0) Color(0xFFFFFAEE) else armColor
                        drawCircle(
                            starTint.copy(alpha = sa.coerceIn(0f, 1f)),
                            sr,
                            Offset(px + j1 * cloudR * 1.1f, py + j2 * cloudR * 1.1f)
                        )
                    }
                }
                val nucR = scaleR * .35f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to Color(0xFFFFFDF6).copy(alpha = if (active) .96f else .86f),
                        0.24f to coreColor.copy(alpha = if (active) .72f else .56f),
                        0.60f to armColor.copy(alpha = .16f),
                        1f to Color.Transparent,
                        center = Offset.Zero,
                        radius = nucR
                    ),
                    radius = nucR,
                    center = Offset.Zero
                )
            }
        }
    }
}

@Composable internal fun MemoryStarMapEntryCard(state: VectorBackfillState?, onOpen: () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    fun tone(light: Long, night: Long) = Color(if (dark) night else light)
    val paper = tone(0xFFFBF8F2, 0xFF231F1B)
    val ink = tone(0xFF2D261F, 0xFFEFE7DC)
    val muted = tone(0xFF6E6355, 0xFFA19586)
    val line = tone(0xFFE4DACB, 0xFF342E28)
    val ready = state?.configured == true && state.indexed >= 3
    val subtitle = if (ready) {
        "离线将 ${vectorCount(state.indexed)} 条回忆绘成多页星穹，点亮相似回忆连线"
    } else {
        "至少建档 3 条回忆即可点亮记忆星图"
    }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = paper,
        contentColor = ink,
        border = BorderStroke(.5.dp, line),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .testTag("memory-starmap-entry")
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Canvas(
                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(SpaceObsidianTop, SpaceObsidianDeep, SpaceObsidianEnd)))
                    .border(.5.dp, StarChampagne.copy(alpha = .24f), RoundedCornerShape(14.dp))
            ) {
                val w = size.width
                val h = size.height
                drawSpiralGalaxy(
                    center = Offset(w * .52f, h * .52f),
                    scaleR = w * .34f,
                    coreColor = SpectralGold,
                    armColor = SpectralBlue,
                    tiltDeg = -22f,
                    squashY = .48f,
                    spinRad = .6f,
                    seed = 7,
                    active = false,
                    stepCount = 12
                )
                drawOpticalStar(Offset(w * .34f, h * .34f), 2.8.dp.toPx(), SpectralGold, hero = true, brightness = 1.05f)
                drawOpticalStar(Offset(w * .74f, h * .64f), 1.9.dp.toPx(), SpectralTeal, hero = false, brightness = .92f)
                drawOpticalStar(Offset(w * .68f, h * .28f), 1.7.dp.toPx(), SpectralRose, hero = false, brightness = .88f)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("记忆星图", style = MaterialTheme.typography.titleMedium, color = ink, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = muted)
        }
    }
}

private data class StarMapFlight(
    val fromPage: Int,
    val toPage: Int,
    val targetStarId: String?
)

@Composable internal fun MemoryStarMapScreen(
    vm: AppState,
    friend: Friend,
    memories: List<StoredMemory>,
    state: StarMapUiState,
    pageIndex: Int,
    onPageChange: (Int) -> Unit,
    onLocatePage: (Int) -> Unit,
    selectedId: String?,
    onSelectedIdChange: (String?) -> Unit,
    directoryOpen: Boolean,
    onDirectoryOpenChange: (Boolean) -> Unit,
    onOpenDetail: (StoredMemory) -> Unit,
    onGotoVectors: () -> Unit,
    onGotoConfig: () -> Unit,
    onBack: () -> Unit
) {
    val motion = rememberStarMapMotion()
    val ambientPhase = rememberStarMapPhase(motion)
    val scope = rememberCoroutineScope()
    val selectionProgress = remember { Animatable(1f) }
    var activeFlight by remember { mutableStateOf<StarMapFlight?>(null) }
    var flightJob by remember { mutableStateOf<Job?>(null) }
    val flightProgress = remember { Animatable(1f) }
    var enteredRole by remember(friend.id) { mutableStateOf<String?>(null) }
    val entranceProgress = remember(friend.id) { Animatable(if (motion) 0f else 1f) }

    LaunchedEffect(selectedId, motion) {
        if (selectedId != null && motion) {
            selectionProgress.snapTo(0f)
            selectionProgress.animateTo(1f, tween(680, easing = FastOutSlowInEasing))
        } else selectionProgress.snapTo(1f)
    }

    val book = state.book
    val pages = book?.pages.orEmpty()
    val safePageIndex = pageIndex.coerceIn(0, maxOf(0, pages.lastIndex))
    val page = pages.getOrNull(safePageIndex)
    val selectedStar = page?.stars?.firstOrNull { it.memoryId == selectedId }
    val selectedMemory = selectedId?.let { id -> memories.firstOrNull { it.id == id } }
    val memoryById = remember(memories) { memories.associateBy { it.id } }

    LaunchedEffect(friend.id, book != null, motion) {
        if (book != null) {
            if (enteredRole != friend.id) {
                enteredRole = friend.id
                if (motion) {
                    entranceProgress.snapTo(0f)
                    entranceProgress.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
                } else {
                    entranceProgress.snapTo(1f)
                }
            } else if (!motion) {
                entranceProgress.snapTo(1f)
            }
        }
    }

    LaunchedEffect(book) {
        if (activeFlight != null) {
            flightJob?.cancel()
            flightJob = null
            activeFlight = null
            flightProgress.snapTo(1f)
        }
    }

    fun travelToPage(targetPage: Int, targetStarId: String? = null) {
        if (pages.isEmpty()) return
        val clamped = targetPage.coerceIn(0, pages.lastIndex)
        if (clamped == safePageIndex) {
            if (targetStarId != null) onSelectedIdChange(targetStarId)
            return
        }
        if (!motion) {
            flightJob?.cancel()
            flightJob = null
            activeFlight = null
            if (targetStarId != null) {
                onLocatePage(clamped)
                onSelectedIdChange(targetStarId)
            } else {
                onPageChange(clamped)
            }
            return
        }
        if (activeFlight != null) return
        val flight = StarMapFlight(safePageIndex, clamped, targetStarId)
        activeFlight = flight
        flightJob = scope.launch {
            try {
                flightProgress.snapTo(0f)
                flightProgress.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
                if (flight.targetStarId != null) {
                    onLocatePage(flight.toPage)
                    onSelectedIdChange(flight.targetStarId)
                } else {
                    onPageChange(flight.toPage)
                }
            } finally {
                if (activeFlight === flight) {
                    activeFlight = null
                    flightJob = null
                    flightProgress.snapTo(1f)
                }
            }
        }
    }

    LaunchedEffect(book, selectedId, pageIndex, memories) {
        if (book == null) return@LaunchedEffect
        if (pageIndex !in book.pages.indices) {
            onLocatePage(book.pages.lastIndex.coerceAtLeast(0))
            return@LaunchedEffect
        }
        if (selectedId != null) {
            if (memories.none { it.id == selectedId }) {
                onSelectedIdChange(null)
            } else if (book.pages[safePageIndex].stars.none { it.memoryId == selectedId }) {
                val target = book.pages.indexOfFirst { p -> p.stars.any { it.memoryId == selectedId } }
                if (target >= 0) onLocatePage(target) else onSelectedIdChange(null)
            }
        }
    }

    val showDirectory = directoryOpen && book != null && pages.isNotEmpty()
    val flying = activeFlight != null

    Box(Modifier.fillMaxSize().background(SpaceObsidianTop).testTag("memory-starmap")) {
        StarMapDeepSpaceBackdrop(
            bandAngleDeg = if (showDirectory) 26f else -28f,
            phase = ambientPhase,
            motion = motion,
            seed = if (showDirectory) 73 else 17,
            modifier = Modifier.matchParentSize()
        )
        when {
            state.role != friend.id || state.loading && book == null -> {
                Column(Modifier.fillMaxSize()) {
                    StarMapTopBar(friend.name, null, null, onBack, onDirectoryOpenChange)
                    StarMapStatusCard(
                        title = "正在点亮星穹…",
                        subtitle = "",
                        tag = "starmap-loading",
                        ambientPhase = ambientPhase,
                        motion = motion,
                        loadingMode = true
                    )
                }
            }
            !state.configured -> {
                Column(Modifier.fillMaxSize()) {
                    StarMapTopBar(friend.name, null, null, onBack, onDirectoryOpenChange)
                    StarMapStatusCard(
                        title = "尚未配置向量模型",
                        subtitle = "配置向量模型并完成建档后，就能把回忆绘成星图。",
                        tag = "starmap-unconfigured",
                        ambientPhase = ambientPhase,
                        motion = motion,
                        actionLabel = "前往配置向量模型 ›",
                        actionTag = "starmap-goto-config",
                        onAction = onGotoConfig
                    )
                }
            }
            book == null -> {
                Column(Modifier.fillMaxSize()) {
                    StarMapTopBar(friend.name, null, null, onBack, onDirectoryOpenChange)
                    StarMapStatusCard(
                        title = "至少建档 3 条回忆即可点亮记忆星图（当前 ${state.indexedCount} 条）",
                        subtitle = if (state.error.isNotBlank()) state.error else "回到向量建档页补建后，再回来看看这片星穹。",
                        tag = "starmap-insufficient",
                        ambientPhase = ambientPhase,
                        motion = motion,
                        actionLabel = "返回向量建档",
                        actionTag = "starmap-goto-vectors",
                        onAction = onGotoVectors
                    )
                }
            }
            else -> {
                val activeBook = requireNotNull(book)
                val currentPage = page ?: activeBook.pages.first()
                Column(Modifier.fillMaxSize()) {
                    StarMapTopBar(
                        friendName = friend.name,
                        page = currentPage,
                        pageCount = activeBook.pages.size,
                        onBack = onBack,
                        onDirectory = onDirectoryOpenChange
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        StarMap3DCanvasArea(
                            pages = activeBook.pages,
                            pageIndex = safePageIndex,
                            memoryById = memoryById,
                            selectedId = if (flying) null else selectedId,
                            selectedStar = if (flying) null else selectedStar,
                            flight = activeFlight,
                            flightProgress = flightProgress.value,
                            entranceProgress = entranceProgress.value,
                            motion = motion,
                            ambientPhase = ambientPhase,
                            selectionProgress = selectionProgress.value,
                            onSelectedIdChange = onSelectedIdChange,
                            onFlyToPage = { target, star -> travelToPage(target, star) }
                        )
                        activeFlight?.let { fl ->
                            val destTitle = activeBook.pages.getOrNull(fl.toPage)?.title.orEmpty()
                            Text(
                                "✦ 正在飞往「$destTitle」…",
                                Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                                color = StarChampagne,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    letterSpacing = 1.2.sp,
                                    shadow = StarGoldGlowShadow
                                )
                            )
                        }
                    }
                    // Completely borderless bottom night-sky veil + floating memory inscription & pager
                    Column(
                        Modifier.fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.24f to Color(0xB8030610),
                                    0.72f to Color(0xEE030610),
                                    1f to Color(0xFC030610)
                                )
                            )
                            .padding(horizontal = 18.dp)
                            .padding(top = 14.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!flying && selectedStar != null && selectedMemory != null) {
                            StarMapFloatingInscription(
                                memory = selectedMemory,
                                neighborCount = selectedStar.neighborIds.size,
                                bridge = selectedStar.bridge,
                                onClose = { onSelectedIdChange(null) },
                                onOpenDetail = { onOpenDetail(selectedMemory) },
                                onFollowBridge = { br -> travelToPage(br.targetPageIndex, br.targetMemoryId) }
                            )
                        }
                        StarMapBorderlessPager(
                            pageIndex = safePageIndex,
                            pageCount = pages.size,
                            onPrev = { if (safePageIndex > 0) travelToPage(safePageIndex - 1) },
                            onNext = { if (safePageIndex < pages.lastIndex) travelToPage(safePageIndex + 1) },
                            onDirectory = { onDirectoryOpenChange(true) }
                        )
                    }
                }
            }
        }
        if (showDirectory) {
            val overlayBook = requireNotNull(book)
            StarMapDirectoryOverlay(
                book = overlayBook,
                memoryById = memoryById,
                currentPage = safePageIndex,
                ambientPhase = ambientPhase,
                motion = motion,
                onClose = { onDirectoryOpenChange(false) },
                onChoose = { index ->
                    onDirectoryOpenChange(false)
                    travelToPage(index)
                }
            )
        }
    }
}

/** Authentic deep-space Milky Way canvas: midnight obsidian sky + diagonal galactic dust clouds + dark dust rift + 160 depth-layered stars. */
@Composable private fun StarMapDeepSpaceBackdrop(
    bandAngleDeg: Float,
    phase: Float,
    motion: Boolean,
    seed: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            Brush.linearGradient(
                colors = listOf(SpaceObsidianTop, SpaceObsidianMid, SpaceObsidianDeep, SpaceObsidianEnd),
                start = Offset.Zero,
                end = Offset(w * .36f, h)
            )
        )
        // Diagonal Milky Way gaseous cloud band + subtle dark dust rift
        translate(w * .52f, h * .44f) {
            rotate(bandAngleDeg, Offset.Zero) {
                scale(1.6f, 0.44f, Offset.Zero) {
                    val mwR = w * .58f
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color(0xFF5C84E0).copy(alpha = .18f),
                            0.48f to Color(0xFF425EB8).copy(alpha = .10f),
                            1f to Color.Transparent,
                            center = Offset.Zero,
                            radius = mwR
                        ),
                        radius = mwR,
                        center = Offset.Zero
                    )
                }
                translate(w * .08f, -h * .02f) {
                    scale(1.2f, 0.34f, Offset.Zero) {
                        val coreR = w * .38f
                        drawCircle(
                            Brush.radialGradient(
                                0f to Color(0xFFFFD498).copy(alpha = .12f),
                                0.52f to Color(0xFFB686D4).copy(alpha = .07f),
                                1f to Color.Transparent,
                                center = Offset.Zero,
                                radius = coreR
                            ),
                            radius = coreR,
                            center = Offset.Zero
                        )
                    }
                }
                scale(1.45f, 0.12f, Offset.Zero) {
                    val riftR = w * .44f
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color(0xFF03050E).copy(alpha = .40f),
                            0.70f to Color(0xFF03050E).copy(alpha = .14f),
                            1f to Color.Transparent,
                            center = Offset.Zero,
                            radius = riftR
                        ),
                        radius = riftR,
                        center = Offset.Zero
                    )
                }
            }
        }
        // Dense far micro-stars concentrated naturally along the sky + Milky Way spine
        val rad = bandAngleDeg * (PI / 180.0).toFloat()
        val cosA = cos(rad)
        val sinA = sin(rad)
        for (i in 0 until 90) {
            val h1 = starHashUnit("mw-x-$seed-$i")
            val h2 = starHashUnit("mw-y-$seed-$i")
            val h3 = starHashUnit("mw-r-$seed-$i")
            val lx = (h1 - .5f) * w * 1.4f
            val ly = ((h2 + h3) * .5f - .5f) * h * .38f
            val sx = w * .52f + lx * cosA - ly * sinA
            val sy = h * .44f + lx * sinA + ly * cosA
            val r = (.35f + h3.pow(2.8f) * 1.0f).dp.toPx()
            val tw = if (motion) .30f + .55f * (.5f + .5f * sin(2 * PI * (phase * 2.2f + i * .073f)).toFloat()) else .62f
            val col = if (i % 5 == 0) Color(0xFFFFE8C4) else Color(0xFFD8E8FF)
            drawCircle(col.copy(alpha = (.80f * tw).coerceIn(0f, 1f)), r, Offset(sx, sy))
        }
        for (i in 0 until 72) {
            val sx = starHashUnit("bg-x-$seed-$i") * w
            val sy = starHashUnit("bg-y-$seed-$i") * h
            val h3 = starHashUnit("bg-r-$seed-$i")
            val r = (.35f + h3.pow(2.5f) * .95f).dp.toPx()
            val tw = if (motion) .18f + .44f * (.5f + .5f * sin(2 * PI * (phase * 1.8f + i * .11f)).toFloat()) else .48f
            val col = if (i % 4 == 0) Color(0xFFFFE4BC) else Color(0xFFCDE1FF)
            drawCircle(col.copy(alpha = tw.coerceIn(0f, 1f)), r, Offset(sx, sy))
        }
    }
}

@Composable private fun StarMapTopBar(
    friendName: String,
    page: StarMapPage?,
    pageCount: Int?,
    onBack: () -> Unit,
    onDirectory: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xCC030610), Color(0x40030610), Color.Transparent)))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("starmap-topbar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack)
                .testTag("back")
                .semantics { contentDescription = "返回" },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "‹",
                color = StarInk.copy(alpha = .90f),
                fontSize = 28.sp,
                lineHeight = 28.sp,
                style = MaterialTheme.typography.titleLarge.copy(shadow = StarTextShadow),
                modifier = Modifier.offset(y = (-1).dp)
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "记忆星图",
                    color = StarInk,
                    style = MaterialTheme.typography.titleMedium.copy(
                        letterSpacing = 0.6.sp,
                        shadow = StarTextShadow
                    ),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (page != null) {
                    Text(
                        "· ${page.title}",
                        Modifier.weight(1f, fill = false).testTag("starmap-page-title"),
                        color = StarChampagne.copy(alpha = .88f),
                        style = MaterialTheme.typography.bodySmall.copy(shadow = StarTextShadow),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    friendName,
                    color = StarMuted.copy(alpha = .66f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (page != null) {
                    Text("·", color = StarMuted.copy(alpha = .40f), style = MaterialTheme.typography.labelSmall)
                    Text(
                        "本页 ${page.stars.size} 颗星",
                        Modifier.testTag("starmap-page-count"),
                        color = StarMuted.copy(alpha = .66f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
        if (pageCount != null) {
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button) { onDirectory(true) }
                    .testTag("starmap-directory-toggle")
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "✦ 星域目录 (${pageCount}页)",
                    color = StarChampagne.copy(alpha = .92f),
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 0.4.sp,
                        shadow = StarGoldGlowShadow
                    ),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

private data class Vec3(val x: Float, val y: Float, val z: Float)

private data class CameraBasis(
    val cx: Float, val cy: Float, val cz: Float,
    val fx: Float, val fy: Float, val fz: Float,
    val rx: Float, val ry: Float, val rz: Float,
    val ux: Float, val uy: Float, val uz: Float
)

private data class Projected3D(val x: Float, val y: Float, val scale: Float, val zCam: Float)

private fun buildCameraBasis(cx: Float, cy: Float, cz: Float, lx: Float, ly: Float, lz: Float): CameraBasis {
    var fx = lx - cx
    var fy = ly - cy
    var fz = lz - cz
    val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-4f)
    fx /= fl; fy /= fl; fz /= fl
    var rx = fz
    var rz = -fx
    val rl = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-4f)
    rx /= rl; rz /= rl
    val ux = -(-rz * fy)
    val uy = -(rz * fx - rx * fz)
    val uz = -(rx * fy)
    return CameraBasis(cx, cy, cz, fx, fy, fz, rx, 0f, rz, ux, uy, uz)
}

private fun project3D(
    wx: Float, wy: Float, wz: Float,
    basis: CameraBasis,
    centerX: Float, centerY: Float, fov: Float
): Projected3D? {
    val dx = wx - basis.cx
    val dy = wy - basis.cy
    val dz = wz - basis.cz
    val zCam = dx * basis.fx + dy * basis.fy + dz * basis.fz
    if (zCam < 22f) return null
    val xCam = dx * basis.rx + dy * basis.ry + dz * basis.rz
    val yCam = dx * basis.ux + dy * basis.uy + dz * basis.uz
    val s = fov / zCam
    return Projected3D(centerX + xCam * s, centerY + yCam * s, s, zCam)
}

private fun easeInOutQuart(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return if (c < .5f) 8f * c * c * c * c else 1f - (-2f * c + 2f).pow(4) / 2f
}

private fun quadPoint(start: Offset, control: Offset, end: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        u * u * start.x + 2f * u * t * control.x + t * t * end.x,
        u * u * start.y + 2f * u * t * control.y + t * t * end.y
    )
}

private data class HorizonBeacon(
    val pageIndex: Int,
    val title: String,
    val offset: Offset,
    val spiralRadiusPx: Float,
    val bridgedStarId: String?,
    val isLeft: Boolean
)

@Composable private fun StarMap3DCanvasArea(
    pages: List<StarMapPage>,
    pageIndex: Int,
    memoryById: Map<String, StoredMemory>,
    selectedId: String?,
    selectedStar: StarMapStar?,
    flight: StarMapFlight?,
    flightProgress: Float,
    entranceProgress: Float,
    motion: Boolean,
    ambientPhase: Float,
    selectionProgress: Float,
    onSelectedIdChange: (String?) -> Unit,
    onFlyToPage: (Int, String?) -> Unit
) {
    if (pages.isEmpty()) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val safeFlight = flight?.takeIf { it.fromPage in pages.indices && it.toPage in pages.indices }
    val anchorPage = (safeFlight?.fromPage ?: pageIndex).coerceIn(0, pages.lastIndex)
    val currentPage = pages[anchorPage]
    var areaSize by remember { mutableStateOf(IntSize.Zero) }
    val orbitYaw = remember { Animatable(0f) }
    val orbitPitch = remember { Animatable(0f) }
    val padX = with(density) { 16.dp.toPx() }
    val padY = with(density) { 14.dp.toPx() }
    val markerHalf = with(density) { 6.dp.toPx() }
    val minNebR = with(density) { 28.dp.toPx() }
    val camDist = 380f

    val width = areaSize.width.toFloat().coerceAtLeast(1f)
    val height = areaSize.height.toFloat().coerceAtLeast(1f)
    val innerW = (width - padX * 2f).coerceAtLeast(1f)
    val innerH = (height - padY * 2f).coerceAtLeast(1f)
    val cxScreen = width * .5f
    val cyScreen = height * .5f
    val bloom = if (safeFlight == null) entranceProgress.coerceIn(0f, 1f) else 1f
    val bloomSpread = .78f + .22f * bloom

    fun galaxyWorldCenter(targetIdx: Int): Vec3 {
        val d = targetIdx - anchorPage
        if (d == 0) return Vec3(0f, 0f, 0f)
        val dir = if (d > 0) 1f else -1f
        val steps = abs(d).coerceAtMost(2)
        return Vec3(dir * innerW * .96f * steps, -innerH * .78f * steps, 540f * steps)
    }

    // Compute live 3D camera basis (either in 3D warp flight or gently orbiting current galaxy)
    val warpStrength: Float
    val basis: CameraBasis
    val fov: Float
    if (safeFlight != null && motion) {
        val rawT = flightProgress.coerceIn(0f, 1f)
        val t = easeInOutQuart(rawT)
        val swoop = sin(rawT * PI).toFloat()
        warpStrength = swoop.pow(1.3f)
        val toCenter = galaxyWorldCenter(safeFlight.toPage)
        val camX = toCenter.x * t
        val camY = toCenter.y * t - 64f * swoop
        val camZ = (-camDist) + toCenter.z * t - 115f * swoop
        val lt = easeInOutQuart((rawT * 1.18f).coerceAtMost(1f))
        basis = buildCameraBasis(camX, camY, camZ, toCenter.x * lt, toCenter.y * lt, toCenter.z * lt)
        fov = camDist - warpStrength * 88f
    } else {
        warpStrength = 0f
        val idleYaw = if (motion) sin(2 * PI * ambientPhase).toFloat() * .055f else 0f
        val idlePitch = if (motion) cos(2 * PI * ambientPhase * .8f).toFloat() * .032f else 0f
        val yaw = if (motion) orbitYaw.value + idleYaw else 0f
        val pitch = if (motion) orbitPitch.value + idlePitch else 0f
        val camX = sin(yaw) * cos(pitch) * camDist
        val camY = sin(pitch) * camDist
        val camZ = -cos(yaw) * cos(pitch) * camDist
        basis = buildCameraBasis(camX, camY, camZ, 0f, 0f, 0f)
        fov = camDist
    }

    // Project active galaxy + immediate neighbor galaxies (strictly filtered to valid page indices)
    val visiblePageIndices = remember(pages.size, anchorPage, safeFlight) {
        buildList {
            if (anchorPage > 0) add(anchorPage - 1)
            add(anchorPage)
            if (anchorPage < pages.lastIndex) add(anchorPage + 1)
            safeFlight?.toPage?.let { dest -> if (dest in pages.indices && dest !in this) add(dest) }
        }.filter { it in pages.indices }
    }

    val projectedByPage = remember(areaSize, pages, anchorPage, basis, fov, motion, safeFlight, flightProgress, bloomSpread) {
        if (areaSize == IntSize.Zero) emptyMap()
        else visiblePageIndices.associateWith { pIdx ->
            val gCenter = galaxyWorldCenter(pIdx)
            val p = pages[pIdx]
            val spread = when {
                pIdx == anchorPage -> bloomSpread
                safeFlight?.toPage == pIdx -> .22f + .78f * easeInOutQuart(flightProgress)
                else -> .22f
            }
            p.stars.associate { star ->
                val wx = gCenter.x + (star.x - .5f) * innerW * spread
                val wy = gCenter.y + (star.y - .5f) * innerH * spread
                val wz = gCenter.z + if (motion) star.z * 58f * spread else 0f
                star.memoryId to project3D(wx, wy, wz, basis, cxScreen, cyScreen, fov)
            }
        }
    }

    val currentCenters = remember(projectedByPage, anchorPage) {
        projectedByPage[anchorPage].orEmpty().mapNotNull { (id, p) -> p?.let { id to Offset(it.x, it.y) } }.toMap()
    }

    val horizonBeacons = remember(areaSize, pages, anchorPage, basis, fov, safeFlight, selectedStar, minNebR) {
        val minBeaconW = padX * 4f + 8f
        val minBeaconH = padY * 5f + 8f
        if (areaSize == IntSize.Zero || safeFlight != null || width < minBeaconW || height < minBeaconH) emptyList()
        else buildList {
            for (nIdx in listOf(anchorPage - 1, anchorPage + 1)) {
                if (nIdx !in pages.indices) continue
                val wc = galaxyWorldCenter(nIdx)
                val pc = project3D(wc.x, wc.y, wc.z, basis, cxScreen, cyScreen, fov) ?: continue
                val bridgedStar = selectedStar?.bridge?.takeIf { it.targetPageIndex == nIdx }?.targetMemoryId
                val nebMax = maxOf(minNebR, width * .72f)
                val spiralR = (160f * pc.scale).coerceIn(minNebR, nebMax) * .58f
                add(
                    HorizonBeacon(
                        pageIndex = nIdx,
                        title = pages[nIdx].title,
                        offset = Offset(pc.x.coerceIn(padX * 2f, width - padX * 2f), pc.y.coerceIn(padY * 2f, height - padY * 3f)),
                        spiralRadiusPx = spiralR,
                        bridgedStarId = bridgedStar,
                        isLeft = nIdx < anchorPage
                    )
                )
            }
        }
    }

    val neighborIds = selectedStar?.neighborIds?.toSet().orEmpty()
    val latestPages by rememberUpdatedState(pages)
    val latestAnchorPage by rememberUpdatedState(anchorPage)
    val latestCenters by rememberUpdatedState(currentCenters)
    val latestHorizonBeacons by rememberUpdatedState(horizonBeacons)
    val latestFlight by rememberUpdatedState(safeFlight)
    val latestMotion by rememberUpdatedState(motion)
    val latestOnSelectedIdChange by rememberUpdatedState(onSelectedIdChange)
    val latestOnFlyToPage by rememberUpdatedState(onFlyToPage)

    Box(
        Modifier.fillMaxSize().testTag("starmap-star-canvas")
            .onSizeChanged { areaSize = it }
            .pointerInput(pages.size, anchorPage, safeFlight != null) {
                val hitRadius = 32.dp.toPx()
                val horizonRadius = 42.dp.toPx()
                val pageThreshold = 56.dp.toPx()
                fun hitStarAt(position: Offset): String? = latestCenters.entries
                    .map { it.key to (it.value - position).getDistance() }
                    .filter { it.second <= hitRadius }
                    .minByOrNull { it.second }?.first
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed || latestFlight != null) return@awaitEachGesture
                    val pressedStar = hitStarAt(down.position)
                    val pressedBeacon = latestHorizonBeacons.firstOrNull { (it.offset - down.position).getDistance() <= horizonRadius }
                    var lastPos = down.position
                    var totalDx = 0f
                    var totalDy = 0f
                    var dragging = false
                    var liftedCleanly = false
                    var consumedByChild = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            lastPos = change.position
                            liftedCleanly = true
                            consumedByChild = consumedByChild || change.isConsumed
                            break
                        }
                        if (change.isConsumed && !dragging) {
                            consumedByChild = true
                        }
                        val dx = change.position.x - lastPos.x
                        val dy = change.position.y - lastPos.y
                        lastPos = change.position
                        totalDx += dx
                        totalDy += dy
                        if (!dragging && sqrt(totalDx * totalDx + totalDy * totalDy) > viewConfiguration.touchSlop) {
                            dragging = true
                        }
                        if (dragging) {
                            change.consume()
                            if (latestMotion) {
                                val nextYaw = (orbitYaw.value - dx * 0.0045f).coerceIn(-0.62f, 0.62f)
                                val nextPitch = (orbitPitch.value + dy * 0.0040f).coerceIn(-0.42f, 0.42f)
                                scope.launch {
                                    orbitYaw.snapTo(nextYaw)
                                    orbitPitch.snapTo(nextPitch)
                                }
                            }
                        }
                    }
                    if (latestMotion && (orbitYaw.value != 0f || orbitPitch.value != 0f)) {
                        scope.launch { orbitYaw.animateTo(0f, spring(stiffness = Spring.StiffnessLow)) }
                        scope.launch { orbitPitch.animateTo(0f, spring(stiffness = Spring.StiffnessLow)) }
                    }
                    if (dragging) {
                        val decisiveHorizontal = abs(totalDx) >= pageThreshold && abs(totalDx) >= abs(totalDy) * 1.05f
                        if (decisiveHorizontal) {
                            if (totalDx <= -pageThreshold && latestAnchorPage < latestPages.lastIndex) {
                                latestOnFlyToPage(latestAnchorPage + 1, null)
                            } else if (totalDx >= pageThreshold && latestAnchorPage > 0) {
                                latestOnFlyToPage(latestAnchorPage - 1, null)
                            }
                        }
                    } else if (liftedCleanly && !consumedByChild && latestFlight == null) {
                        val starHit = pressedStar ?: hitStarAt(lastPos)
                        if (starHit != null) {
                            latestOnSelectedIdChange(starHit)
                        } else {
                            val portalHit = pressedBeacon ?: latestHorizonBeacons.firstOrNull { (it.offset - lastPos).getDistance() <= horizonRadius }
                            if (portalHit != null) {
                                latestOnFlyToPage(portalHit.pageIndex, portalHit.bridgedStarId)
                            } else {
                                latestOnSelectedIdChange(null)
                            }
                        }
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val screenCenter = Offset(w * .5f, h * .5f)
            val nebMax = maxOf(minNebR, w * .72f)

            // 1. Warp speed-streaks during 3D flight!
            if (warpStrength > .05f) {
                for (i in 0 until 76) {
                    val ang = starHashUnit("wk-a-$i") * 2f * PI.toFloat()
                    val dist = (.14f + starHashUnit("wk-r-$i") * .76f) * min(w, h)
                    val sx = screenCenter.x + cos(ang) * dist
                    val sy = screenCenter.y + sin(ang) * dist
                    val streakLen = warpStrength * (.16f + starHashUnit("wk-l-$i") * .22f) * dist
                    val ex = sx + cos(ang) * streakLen
                    val ey = sy + sin(ang) * streakLen
                    val col = if (i % 4 == 0) Color(0xFFFFE8BE) else Color(0xFFD0E4FF)
                    drawLine(
                        col.copy(alpha = (.52f * warpStrength).coerceIn(0f, 1f)),
                        Offset(sx, sy),
                        Offset(ex, ey),
                        strokeWidth = (.8f + (i % 3) * .35f).dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 2. Whisper-thin astronomical observatory coordinate rings (projected subtly with 3D orbit)
            drawObservatoryRings(screenCenter, min(w, h) * .42f, anchorPage, ambientPhase, motion, warpStrength)

            // 3. Distant horizon galaxies physically gleaming as miniature tilted spirals in 3D space!
            for (pIdx in visiblePageIndices) {
                val wc = galaxyWorldCenter(pIdx)
                val pc = project3D(wc.x, wc.y, wc.z, basis, cxScreen, cyScreen, fov) ?: continue
                val (coreCol, armCol) = pageNebulaColors(pages[pIdx], memoryById)
                val isDistant = pc.zCam > camDist + 140f
                val nebR = (if (isDistant) 160f * pc.scale else min(w, h) * .48f).coerceIn(minNebR, nebMax)
                if (isDistant) {
                    drawSpiralGalaxy(
                        center = Offset(pc.x, pc.y),
                        scaleR = nebR * .58f,
                        coreColor = coreCol,
                        armColor = armCol,
                        tiltDeg = if (pIdx < anchorPage) 22f else -24f,
                        squashY = .46f,
                        spinRad = pIdx * 1.1f + if (motion) ambientPhase * 2f * PI.toFloat() * .5f else 0f,
                        seed = pIdx * 31 + 11,
                        active = selectedStar?.bridge?.targetPageIndex == pIdx,
                        stepCount = 14
                    )
                } else {
                    drawCircle(
                        Brush.radialGradient(
                            0f to coreCol.copy(alpha = .11f * bloom),
                            0.45f to armCol.copy(alpha = .07f * bloom),
                            1f to Color.Transparent,
                            center = Offset(pc.x, pc.y),
                            radius = nebR
                        ),
                        radius = nebR,
                        center = Offset(pc.x, pc.y)
                    )
                }
            }

            // 4. Whisper-faint constellation guide web inside current galaxy
            val curProj = projectedByPage[anchorPage].orEmpty()
            val webAlpha = (if (safeFlight != null) .04f else if (selectedId == null) .09f else .045f) * bloom
            for (star in currentPage.stars) {
                val firstNb = star.neighborIds.firstOrNull() ?: continue
                if (star.memoryId >= firstNb) continue
                val a = curProj[star.memoryId] ?: continue
                val b = curProj[firstNb] ?: continue
                drawLine(
                    color = Color(0xFFBEDAFF).copy(alpha = webAlpha),
                    start = Offset(a.x, a.y),
                    end = Offset(b.x, b.y),
                    strokeWidth = .65.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 5. Active optical starlight filaments + cross-galaxy optical bridge beam!
            val selectedProj = if (safeFlight == null) selectedStar?.let { curProj[it.memoryId] } else null
            if (selectedProj != null && selectedStar != null) {
                val startOffset = Offset(selectedProj.x, selectedProj.y)
                if (motion && selectionProgress < .98f) {
                    val p = selectionProgress.coerceIn(0f, 1f)
                    drawCircle(
                        StarChampagne.copy(alpha = .46f * (1f - p)),
                        (6f + p * 32f).dp.toPx(),
                        startOffset,
                        style = Stroke(.9.dp.toPx())
                    )
                }
                for (idx in selectedStar.neighborIds.indices) {
                    val nid = selectedStar.neighborIds[idx]
                    val endProj = curProj[nid] ?: continue
                    drawOpticalFilament(startOffset, Offset(endProj.x, endProj.y), idx, ambientPhase, motion, selectionProgress)
                }
                val bridge = selectedStar.bridge
                if (bridge != null && bridge.targetPageIndex in pages.indices) {
                    val targetCenter = galaxyWorldCenter(bridge.targetPageIndex)
                    val targetProj = projectedByPage[bridge.targetPageIndex]?.get(bridge.targetMemoryId)
                        ?: project3D(targetCenter.x, targetCenter.y, targetCenter.z, basis, cxScreen, cyScreen, fov)
                    if (targetProj != null) {
                        drawCrossGalaxyBridge(startOffset, Offset(targetProj.x, targetProj.y), ambientPhase, motion, selectionProgress)
                    }
                }
            }

            // 6. Render all projected 3D stars sorted back-to-front by true Z depth!
            val drawQueue = mutableListOf<Triple<Int, StarMapStar, Projected3D>>()
            for (pIdx in visiblePageIndices) {
                val pStars = pages[pIdx].stars
                val map = projectedByPage[pIdx].orEmpty()
                for (s in pStars) {
                    val proj = map[s.memoryId] ?: continue
                    drawQueue += Triple(pIdx, s, proj)
                }
            }
            drawQueue.sortWith(
                compareByDescending<Triple<Int, StarMapStar, Projected3D>> { it.third.zCam }
                    .thenBy { it.first == anchorPage && it.second.memoryId == selectedId }
            )
            for ((pIdx, star, proj) in drawQueue) {
                val memory = memoryById[star.memoryId]
                val color = memory?.let { starCategoryColor(it.category) } ?: SpectralSilver
                val core = memory?.core == true
                val inCurrent = pIdx == anchorPage && safeFlight == null
                val selected = inCurrent && star.memoryId == selectedId
                val isNeighbor = inCurrent && star.memoryId in neighborIds
                val hashUnit = starHashUnit("sz-${star.memoryId}")
                val breath = if (motion) .95f + .05f * sin(2 * PI * (ambientPhase * 2.6f + hashUnit * 2f)).toFloat() else 1f
                val distScale = proj.scale.coerceIn(.24f, 1.38f)
                val baseDp = when {
                    selected -> if (core) 6.2f else 5.5f
                    isNeighbor -> if (core) 4.9f else 4.1f
                    core -> 4.5f
                    else -> 2.8f + hashUnit * .85f
                }
                val baseBrightness = when {
                    selected -> 1.16f
                    isNeighbor -> 1.00f
                    inCurrent -> if (selectedId != null) .48f else .88f
                    else -> (.28f + distScale * .68f).coerceAtMost(.82f)
                }
                val brightness = baseBrightness * (if (inCurrent) (.15f + .85f * bloom) else bloom)
                val pos = Offset(proj.x, proj.y)
                if (selected) {
                    val ringR = (15.5f + if (motion) sin(2 * PI * ambientPhase * 2.5f).toFloat() * 1.1f else 0f).dp.toPx() * distScale
                    drawCircle(StarChampagne.copy(alpha = .36f), ringR, pos, style = Stroke(.75.dp.toPx()))
                }
                drawOpticalStar(pos, baseDp.dp.toPx() * distScale * breath, color, hero = core || selected, brightness = brightness)
            }
        }

        // Floating borderless clickable distant-galaxy labels placed cleanly BELOW each spiral!
        if (areaSize != IntSize.Zero && safeFlight == null) {
            horizonBeacons.forEach { beacon ->
                val bridged = beacon.bridgedStarId != null
                val labelW = with(density) { 112.dp.toPx() }
                val edgePad = with(density) { 10.dp.toPx() }
                var labelH by remember(beacon.pageIndex) { mutableFloatStateOf(with(density) { 34.dp.toPx() }) }
                val labelX = if (beacon.isLeft) edgePad else (width - labelW - edgePad).coerceAtLeast(edgePad)
                val topLimit = with(density) { 6.dp.toPx() }
                val bottomLimit = (height - labelH - with(density) { 8.dp.toPx() }).coerceAtLeast(topLimit)
                val belowSpiral = beacon.offset.y + beacon.spiralRadiusPx * .66f + with(density) { 6.dp.toPx() }
                val labelY = belowSpiral.coerceIn(topLimit, bottomLimit)
                Column(
                    Modifier.offset { IntOffset(labelX.roundToInt(), labelY.roundToInt()) }
                        .width(112.dp)
                        .onSizeChanged { if (it.height > 0) labelH = it.height.toFloat() }
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { onFlyToPage(beacon.pageIndex, beacon.bridgedStarId) }
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    horizontalAlignment = if (beacon.isLeft) Alignment.Start else Alignment.End
                ) {
                    Text(
                        if (beacon.isLeft) "‹ ${beacon.title}" else "${beacon.title} ›",
                        color = if (bridged) StarChampagne else StarChampagne.copy(alpha = .84f),
                        style = MaterialTheme.typography.labelSmall.copy(shadow = StarTextShadow),
                        fontWeight = if (bridged) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (bridged) "✦ 飞往共鸣星系" else "点此飞过去",
                        color = if (bridged) StarPortalCyan.copy(alpha = .90f) else StarMuted.copy(alpha = .66f),
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        style = MaterialTheme.typography.labelSmall.copy(shadow = StarTextShadow),
                        maxLines = 1
                    )
                }
            }
        }

        // Exact semantic star nodes for Compose accessibility & UI tests
        if (areaSize != IntSize.Zero && safeFlight == null) {
            currentPage.stars.forEach { star ->
                val center = currentCenters[star.memoryId] ?: return@forEach
                Box(
                    Modifier.offset {
                        IntOffset((center.x - markerHalf).roundToInt(), (center.y - markerHalf).roundToInt())
                    }.size(12.dp).testTag("starmap-star-${star.memoryId}")
                        .semantics {
                            contentDescription = "星芒 ${star.memoryId}"
                            role = Role.Button
                            onClick(label = "选中星芒") {
                                onSelectedIdChange(star.memoryId)
                                true
                            }
                        }
                )
            }
        }
    }
}

private fun DrawScope.drawObservatoryRings(
    center: Offset,
    radius: Float,
    pageIndex: Int,
    phase: Float,
    motion: Boolean,
    warpStrength: Float
) {
    if (radius <= 0f) return
    val fade = (1f - warpStrength * .85f).coerceIn(0f, 1f)
    if (fade <= .02f) return
    val spin = pageIndex * 24f + if (motion) phase * 360f * .16f else 18f
    drawCircle(StarChampagne.copy(alpha = .09f * fade), radius, center, style = Stroke(.6.dp.toPx()))
    rotate(spin, center) {
        for (i in 0 until 60) {
            val a = (i * (2 * PI / 60)).toFloat()
            val major = i % 15 == 0
            val inner = radius * (if (major) .94f else .975f)
            drawLine(
                StarChampagne.copy(alpha = (if (major) .22f else .07f) * fade),
                Offset(center.x + cos(a) * inner, center.y + sin(a) * inner),
                Offset(center.x + cos(a) * radius, center.y + sin(a) * radius),
                strokeWidth = (if (major) .8.dp else .45.dp).toPx(),
                cap = StrokeCap.Round
            )
        }
    }
    rotate(-spin * 1.4f, center) {
        drawCircle(
            SpectralBlue.copy(alpha = .08f * fade),
            radius * .66f,
            center,
            style = Stroke(
                width = .6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()), 0f)
            )
        )
    }
}

private fun DrawScope.drawOpticalFilament(
    start: Offset,
    end: Offset,
    arcIndex: Int,
    phase: Float,
    motion: Boolean,
    selectionProgress: Float
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    val sign = if (arcIndex % 2 == 0) 1f else -1f
    val bend = min(dist * .13f, 16.dp.toPx()) * sign
    val control = Offset((start.x + end.x) * .5f - (dy / dist) * bend, (start.y + end.y) * .5f + (dx / dist) * bend)
    val path = Path().apply {
        moveTo(start.x, start.y)
        quadraticTo(control.x, control.y, end.x, end.y)
    }
    val reveal = ((selectionProgress - arcIndex * .07f) / .74f).coerceIn(0f, 1f)
    if (reveal <= .01f) return
    val drawn = if (reveal < .999f) {
        val m = PathMeasure()
        m.setPath(path, false)
        Path().also { partial -> if (m.length > 0f) m.getSegment(0f, m.length * reveal, partial, true) }
    } else path
    drawPath(drawn, StarChampagne.copy(alpha = .11f * reveal), style = Stroke(3.8.dp.toPx(), cap = StrokeCap.Round))
    drawPath(
        drawn,
        Brush.linearGradient(
            listOf(Color(0xFFFFFAEE).copy(alpha = .82f), StarChampagne.copy(alpha = .56f), SpectralBlue.copy(alpha = .42f)),
            start = start,
            end = end
        ),
        style = Stroke(.95.dp.toPx(), cap = StrokeCap.Round)
    )
    if (reveal > .82f) {
        val cycle = if (motion) ((phase * 3.6f + arcIndex * .27f) % 1f) else (.38f + (arcIndex % 3) * .18f)
        val pt = quadPoint(start, control, end, cycle)
        val pa = sin(cycle * PI).toFloat().coerceIn(.25f, 1f)
        val pr = 5.2.dp.toPx()
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = .94f * pa), StarChampagne.copy(alpha = .42f * pa), Color.Transparent),
                center = pt,
                radius = pr
            ),
            radius = pr,
            center = pt
        )
    }
}

private fun DrawScope.drawCrossGalaxyBridge(
    start: Offset,
    end: Offset,
    phase: Float,
    motion: Boolean,
    selectionProgress: Float
) {
    val reveal = selectionProgress.coerceIn(0f, 1f)
    if (reveal <= .05f) return
    val control = Offset((start.x + end.x) * .5f, (start.y + end.y) * .5f - 22.dp.toPx())
    val path = Path().apply {
        moveTo(start.x, start.y)
        quadraticTo(control.x, control.y, end.x, end.y)
    }
    drawPath(path, StarPortalCyan.copy(alpha = .16f * reveal), style = Stroke(4.4.dp.toPx(), cap = StrokeCap.Round))
    val dashPhase = if (motion) -phase * 240f else 0f
    drawPath(
        path,
        Brush.linearGradient(
            listOf(StarChampagne.copy(alpha = .88f * reveal), StarPortalCyan.copy(alpha = .76f * reveal), StarPortalCyan.copy(alpha = .24f * reveal)),
            start = start,
            end = end
        ),
        style = Stroke(
            width = 1.1.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.5.dp.toPx(), 4.dp.toPx()), dashPhase)
        )
    )
    val t = if (motion) ((phase * 4.2f) % 1f) else .52f
    val pt = quadPoint(start, control, end, t)
    val r = 6.dp.toPx()
    drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = .95f), StarPortalCyan.copy(alpha = .52f), Color.Transparent),
            center = pt,
            radius = r
        ),
        radius = r,
        center = pt
    )
}

/** Completely borderless floating starlight inscription over the seamless cosmic bottom veil. */
@Composable private fun StarMapFloatingInscription(
    memory: StoredMemory,
    neighborCount: Int,
    bridge: StarMapBridge?,
    onClose: () -> Unit,
    onOpenDetail: () -> Unit,
    onFollowBridge: (StarMapBridge) -> Unit
) {
    val color = starCategoryColor(memory.category)
    Column(
        Modifier.fillMaxWidth().testTag("starmap-preview-card"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Razor-thin optical light beam with glowing spectral starlight pip in center
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val cy = size.height * .5f
            val cx = size.width * .5f
            drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, StarChampagne.copy(alpha = .24f), Color.Transparent)),
                Offset(0f, cy),
                Offset(size.width, cy),
                strokeWidth = .8.dp.toPx()
            )
            drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = .75f), Color.Transparent), Offset(cx, cy), 8.dp.toPx()),
                8.dp.toPx(),
                Offset(cx, cy)
            )
            drawCircle(Color.White, 2.2.dp.toPx(), Offset(cx, cy))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onOpenDetail)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    memory.category.label,
                    color = StarInk.copy(alpha = .88f),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                if (memory.core) {
                    Text("·", color = StarMuted.copy(alpha = .40f), style = MaterialTheme.typography.labelSmall)
                    Text(
                        "✧ 核心主星",
                        color = StarChampagne.copy(alpha = .92f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
                Text("·", color = StarMuted.copy(alpha = .40f), style = MaterialTheme.typography.labelSmall)
                Text(
                    memoryUiDate(memory.evidence.firstOrNull()?.sourceAt ?: memory.createdAt),
                    Modifier.weight(1f),
                    color = StarMuted.copy(alpha = .66f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier.size(28.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClose)
                    .testTag("starmap-preview-close"),
                contentAlignment = Alignment.Center
            ) {
                Text("×", color = StarMuted.copy(alpha = .64f), style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(
            memory.text,
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onOpenDetail)
                .padding(vertical = 2.dp),
            color = StarInk,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 22.sp,
                shadow = StarTextShadow
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (neighborCount > 0) "✦ 已唤醒本页 $neighborCount 颗近邻星芒" else "✦ 独立星芒",
                    color = StarMuted.copy(alpha = .72f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (bridge != null) {
                    Text(
                        "✧ 光丝延伸至「${bridge.targetTitle}」›",
                        Modifier.clickable(role = Role.Button) { onFollowBridge(bridge) },
                        color = StarPortalCyan.copy(alpha = .86f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                "查看回忆详情 ›",
                Modifier.clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = onOpenDetail)
                    .testTag("starmap-open-detail")
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                color = StarChampagne,
                style = MaterialTheme.typography.labelMedium.copy(shadow = StarGoldGlowShadow),
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/** Borderless floating starlight pager at the bottom edge of deep space. */
@Composable private fun StarMapBorderlessPager(
    pageIndex: Int,
    pageCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onDirectory: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp).testTag("starmap-pager"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val prevEnabled = pageIndex > 0
        val nextEnabled = pageIndex < pageCount - 1
        Text(
            "‹ 上一页",
            Modifier.clip(RoundedCornerShape(50))
                .clickable(enabled = prevEnabled, role = Role.Button, onClick = onPrev)
                .testTag("starmap-prev")
                .padding(horizontal = 6.dp, vertical = 6.dp),
            color = if (prevEnabled) StarChampagne.copy(alpha = .88f) else StarMuted.copy(alpha = .28f),
            style = MaterialTheme.typography.labelMedium
        )
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onDirectory)
                .testTag("starmap-page-indicator")
                .padding(vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                "第 ${pageIndex + 1} / $pageCount 页",
                color = StarInk.copy(alpha = .78f),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val shown = min(pageCount, 9)
                repeat(shown) { i ->
                    val active = if (pageCount <= 9) i == pageIndex else {
                        val start = ((pageIndex - 4).coerceIn(0, maxOf(0, pageCount - shown)))
                        i == pageIndex - start
                    }
                    Box(
                        Modifier.width(if (active) 14.dp else 4.dp)
                            .height(if (active) 3.dp else 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) StarChampagne else StarMuted.copy(alpha = .30f))
                    )
                }
            }
        }
        Text(
            "下一页 ›",
            Modifier.clip(RoundedCornerShape(50))
                .clickable(enabled = nextEnabled, role = Role.Button, onClick = onNext)
                .testTag("starmap-next")
                .padding(horizontal = 6.dp, vertical = 6.dp),
            color = if (nextEnabled) StarChampagne.copy(alpha = .88f) else StarMuted.copy(alpha = .28f),
            style = MaterialTheme.typography.labelMedium
        )
    }
}

/**
 * 100% borderless floating spiral-galaxy directory overlay.
 * <= 4 realms: spacious alternating floating 3D spiral galaxies linked by interstellar trajectory.
 * > 4 realms: compact borderless mini-spiral rows + borderless offline starlight quick search.
 */
@Composable private fun StarMapDirectoryOverlay(
    book: StarMapBook,
    memoryById: Map<String, StoredMemory>,
    currentPage: Int,
    ambientPhase: Float,
    motion: Boolean,
    onClose: () -> Unit,
    onChoose: (Int) -> Unit
) {
    val compactMode = book.pages.size > 4
    var searchQuery by remember(book.role) { mutableStateOf("") }
    val trimmedQuery = searchQuery.trim()
    val totalStars = remember(book) { book.pages.sumOf { it.stars.size } }
    val visiblePages = remember(book, memoryById, trimmedQuery) {
        if (!compactMode || trimmedQuery.isEmpty()) {
            book.pages.mapIndexed { idx, p -> idx to p }
        } else {
            book.pages.mapIndexedNotNull { idx, p ->
                val titleHit = p.title.contains(trimmedQuery, ignoreCase = true)
                val memHit = p.stars.any { st ->
                    val m = memoryById[st.memoryId]
                    m != null && (m.text.contains(trimmedQuery, ignoreCase = true) ||
                        m.tags.any { tag -> tag.contains(trimmedQuery, ignoreCase = true) })
                }
                if (titleHit || memHit) idx to p else null
            }
        }
    }

    Box(Modifier.fillMaxSize().background(SpaceObsidianTop).testTag("starmap-directory-overlay")) {
        StarMapDeepSpaceBackdrop(bandAngleDeg = 28f, phase = ambientPhase, motion = motion, seed = 73, modifier = Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xD9030610), Color.Transparent)))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "星域目录",
                        color = StarInk,
                        style = MaterialTheme.typography.titleLarge.copy(letterSpacing = 1.sp, shadow = StarTextShadow),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "共 ${book.pages.size} 处星系 · $totalStars 颗回忆星",
                        color = StarMuted.copy(alpha = .62f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Text(
                    "关闭 ×",
                    Modifier.clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = onClose)
                        .testTag("starmap-directory-close")
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    color = StarInk.copy(alpha = .82f),
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (compactMode) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("✦", color = StarChampagne.copy(alpha = .82f), style = MaterialTheme.typography.labelMedium)
                        Box(Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    "搜索星域名或回忆关键词…",
                                    color = StarMuted.copy(alpha = .46f),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it.take(40) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = StarInk),
                                cursorBrush = SolidColor(StarChampagne),
                                modifier = Modifier.fillMaxWidth().testTag("starmap-directory-search")
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Text(
                                "×",
                                Modifier.clip(CircleShape).clickable(role = Role.Button) { searchQuery = "" }.padding(horizontal = 6.dp, vertical = 2.dp),
                                color = StarMuted.copy(alpha = .72f),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
                        drawLine(
                            Brush.horizontalGradient(listOf(StarChampagne.copy(alpha = .36f), SpectralBlue.copy(alpha = .20f), Color.Transparent)),
                            Offset.Zero,
                            Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    if (trimmedQuery.isNotEmpty()) {
                        Text(
                            if (visiblePages.isNotEmpty()) "✦ 找到 ${visiblePages.size} 座包含「$trimmedQuery」的星系"
                            else "未找到包含「$trimmedQuery」的回忆星系",
                            Modifier.padding(top = 6.dp),
                            color = StarChampagne.copy(alpha = .76f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            if (visiblePages.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "这片星海里还没有包含「$trimmedQuery」的回忆\n换个关键词试试，或点右上角清空",
                        color = StarMuted.copy(alpha = .62f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("starmap-directory-grid"),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 26.dp)
                ) {
                    itemsIndexed(visiblePages, key = { _, pair -> pair.first }) { listIdx, (pageIdx, page) ->
                        val active = pageIdx == currentPage
                        val (coreCol, armCol) = pageNebulaColors(page, memoryById)
                        val whisper = pageHeroWhisper(page, memoryById, trimmedQuery)
                        val spin = pageIdx * 1.3f + if (motion) ambientPhase * 2f * PI.toFloat() * .35f else 0f
                        if (compactMode) {
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable(role = Role.Button) { onChoose(pageIdx) }
                                    .testTag("starmap-directory-page-$pageIdx")
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Canvas(Modifier.width(92.dp).height(72.dp)) {
                                        drawSpiralGalaxy(
                                            center = Offset(size.width * .52f, size.height * .50f),
                                            scaleR = size.minDimension * .42f,
                                            coreColor = coreCol,
                                            armColor = armCol,
                                            tiltDeg = if (pageIdx % 2 == 0) -20f else 18f,
                                            squashY = .45f,
                                            spinRad = spin,
                                            seed = pageIdx * 23 + 9,
                                            active = active,
                                            stepCount = 16
                                        )
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Text(
                                                "第 ${(pageIdx + 1).toString().padStart(2, '0')} 星域",
                                                color = StarMuted.copy(alpha = .54f),
                                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp)
                                            )
                                            if (active) {
                                                Text(
                                                    "✦ 当前",
                                                    color = StarChampagne,
                                                    style = MaterialTheme.typography.labelSmall.copy(shadow = StarGoldGlowShadow)
                                                )
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                page.title,
                                                Modifier.weight(1f),
                                                color = StarInk,
                                                style = MaterialTheme.typography.titleSmall.copy(shadow = StarTextShadow),
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "${page.stars.size} 颗星 ›",
                                                color = StarMuted.copy(alpha = .66f),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        }
                                        if (whisper.isNotEmpty()) {
                                            Text(
                                                whisper,
                                                color = StarMuted.copy(alpha = .62f),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (listIdx < visiblePages.lastIndex) {
                                    Canvas(Modifier.fillMaxWidth().padding(start = 110.dp, end = 18.dp).height(1.dp)) {
                                        drawLine(
                                            Brush.horizontalGradient(listOf(StarChampagne.copy(alpha = .11f), Color.Transparent)),
                                            Offset.Zero,
                                            Offset(size.width, 0f),
                                            strokeWidth = .7.dp.toPx()
                                        )
                                    }
                                }
                            }
                        } else {
                            // Spacious borderless floating spiral galaxy directly suspended in deep space
                            val alignLeft = pageIdx % 2 == 0
                            Box(
                                Modifier.fillMaxWidth().height(218.dp)
                                    .clickable(role = Role.Button) { onChoose(pageIdx) }
                                    .testTag("starmap-directory-page-$pageIdx")
                            ) {
                                Canvas(Modifier.matchParentSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val gx = w * (if (alignLeft) .58f else .42f)
                                    val gy = h * .40f
                                    val scaleR = min(w * .27f, h * .42f)
                                    // Whisper-faint dotted cosmic meridian leading to the next floating galaxy below
                                    if (listIdx < visiblePages.lastIndex) {
                                        val nextGx = w * (if (!alignLeft) .58f else .42f)
                                        val traj = Path().apply {
                                            moveTo(gx, gy + scaleR * .30f)
                                            quadraticTo((gx + nextGx) * .5f + (if (alignLeft) 22.dp.toPx() else -22.dp.toPx()), h * .76f, nextGx, h)
                                        }
                                        drawPath(
                                            traj,
                                            Brush.verticalGradient(listOf(Color.Transparent, SpectralBlue.copy(alpha = .15f), Color.Transparent), startY = gy, endY = h),
                                            style = Stroke(.7.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()), 0f))
                                        )
                                    }
                                    drawSpiralGalaxy(
                                        center = Offset(gx, gy),
                                        scaleR = scaleR,
                                        coreColor = coreCol,
                                        armColor = armCol,
                                        tiltDeg = if (alignLeft) -20f else 17f,
                                        squashY = .45f,
                                        spinRad = spin,
                                        seed = pageIdx * 29 + 11,
                                        active = active,
                                        stepCount = 24
                                    )
                                    // Real miniature optical memory constellation gleaming inside this floating galaxy
                                    val starPts = page.stars.take(10).associate { s ->
                                        s.memoryId to Offset(
                                            gx + (s.x - .5f) * scaleR * 1.55f,
                                            gy + (s.y - .5f) * scaleR * .82f
                                        )
                                    }
                                    for (s in page.stars.take(10)) {
                                        val nb = s.neighborIds.firstOrNull() ?: continue
                                        if (s.memoryId >= nb) continue
                                        val a = starPts[s.memoryId] ?: continue
                                        val b = starPts[nb] ?: continue
                                        drawLine(
                                            (if (active) StarChampagne else SpectralBlue).copy(alpha = if (active) .24f else .15f),
                                            a,
                                            b,
                                            .65.dp.toPx()
                                        )
                                    }
                                    for (s in page.stars.take(10)) {
                                        val pos = starPts[s.memoryId] ?: continue
                                        val m = memoryById[s.memoryId]
                                        val col = m?.let { starCategoryColor(it.category) } ?: SpectralSilver
                                        val isCore = m?.core == true
                                        drawOpticalStar(
                                            pos,
                                            (if (isCore) 2.8f else 1.8f).dp.toPx(),
                                            col,
                                            hero = isCore,
                                            brightness = if (active) .98f else .80f
                                        )
                                    }
                                }
                                Column(
                                    Modifier.align(if (alignLeft) Alignment.BottomStart else Alignment.BottomEnd)
                                        .fillMaxWidth()
                                        .padding(horizontal = 22.dp, vertical = 12.dp),
                                    horizontalAlignment = if (alignLeft) Alignment.Start else Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Text(
                                            "第 ${(pageIdx + 1).toString().padStart(2, '0')} 星域",
                                            color = StarMuted.copy(alpha = .58f),
                                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp)
                                        )
                                        if (active) {
                                            Text(
                                                "✦ 当前所在",
                                                color = StarChampagne,
                                                style = MaterialTheme.typography.labelSmall.copy(shadow = StarGoldGlowShadow)
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            page.title,
                                            color = StarInk,
                                            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.6.sp, shadow = StarTextShadow),
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${page.stars.size} 颗星 ›",
                                            color = StarMuted.copy(alpha = .68f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    }
                                    if (whisper.isNotEmpty()) {
                                        Text(
                                            whisper,
                                            Modifier.widthIn(max = 290.dp),
                                            color = StarMuted.copy(alpha = .68f),
                                            style = MaterialTheme.typography.labelSmall.copy(shadow = StarTextShadow),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!compactMode) {
                        item(key = "directory-cosmos-note") {
                            Text(
                                "回忆继续增多时，每满 28 颗星会自动凝结成下一座星系",
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                                color = StarMuted.copy(alpha = .44f),
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ColumnScope.StarMapStatusCard(
    title: String,
    subtitle: String,
    tag: String,
    ambientPhase: Float,
    motion: Boolean,
    loadingMode: Boolean = false,
    actionLabel: String? = null,
    actionTag: String? = null,
    onAction: (() -> Unit)? = null
) {
    val loadingPhrases = listOf("正在点亮星穹…", "正在连起相近回忆…", "正在展开记忆星系…")
    val activeStep = if (loadingMode && motion) ((ambientPhase * 9f).toInt() % loadingPhrases.size) else 0
    val shownTitle = if (loadingMode && motion) loadingPhrases[activeStep] else title
    val titleAlpha = if (loadingMode && motion) {
        (.72f + .28f * (.5f + .5f * sin(2 * PI * ambientPhase * 6f).toFloat())).coerceIn(.68f, 1f)
    } else 1f
    Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 26.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().testTag(tag).padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Canvas(Modifier.size(if (loadingMode) 142.dp else 78.dp)) {
                val c = Offset(size.width * .5f, size.height * .5f)
                val r = size.minDimension * .46f
                val spin = if (motion) ambientPhase * 2f * PI.toFloat() * (if (loadingMode) 1.5f else .65f) else .5f
                if (loadingMode) {
                    val outerDeg = if (motion) ambientPhase * 360f * 1.4f else 24f
                    val innerDeg = if (motion) -ambientPhase * 360f * 2.1f else -18f
                    drawCircle(StarChampagne.copy(alpha = .15f), r * .94f, c, style = Stroke(.8.dp.toPx()))
                    rotate(outerDeg, c) {
                        val arcR = r * .84f
                        val tl = Offset(c.x - arcR, c.y - arcR)
                        val sz = Size(arcR * 2f, arcR * 2f)
                        drawArc(StarChampagne.copy(alpha = .48f), 20f, 76f, false, tl, sz, style = Stroke(1.1.dp.toPx(), cap = StrokeCap.Round))
                        drawArc(StarPortalCyan.copy(alpha = .38f), 200f, 76f, false, tl, sz, style = Stroke(1.1.dp.toPx(), cap = StrokeCap.Round))
                    }
                    rotate(innerDeg, c) {
                        drawCircle(
                            SpectralBlue.copy(alpha = .20f),
                            r * .68f,
                            c,
                            style = Stroke(.7.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()), 0f))
                        )
                    }
                    // Six converging starlight motes drifting inward toward the central galaxy core
                    for (i in 0 until 6) {
                        val cycle = if (motion) ((ambientPhase * 4.5f + i / 6f) % 1f) else (.25f + i * .11f)
                        val eased = 1f - (1f - cycle).pow(2)
                        val baseAngle = (i * 60f + if (motion) ambientPhase * 120f else 18f) * (PI / 180.0).toFloat()
                        val dist = r * (.96f - eased * .72f)
                        val tailDist = r * (.96f - (eased - .18f).coerceAtLeast(0f) * .72f)
                        val pt = Offset(c.x + cos(baseAngle) * dist, c.y + sin(baseAngle) * dist)
                        val tail = Offset(c.x + cos(baseAngle - .18f) * tailDist, c.y + sin(baseAngle - .18f) * tailDist)
                        val alpha = sin(cycle * PI).toFloat().coerceIn(.15f, .92f)
                        val col = if (i % 2 == 0) StarChampagne else StarPortalCyan
                        drawLine(
                            Brush.linearGradient(listOf(Color.Transparent, col.copy(alpha = alpha * .65f)), start = tail, end = pt),
                            tail,
                            pt,
                            strokeWidth = 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(Color.White.copy(alpha = alpha), 1.7.dp.toPx(), pt)
                    }
                }
                drawSpiralGalaxy(
                    center = c,
                    scaleR = size.minDimension * (if (loadingMode) .30f else .34f),
                    coreColor = SpectralGold,
                    armColor = SpectralBlue,
                    tiltDeg = -18f,
                    squashY = .48f,
                    spinRad = spin,
                    seed = 19,
                    active = true,
                    stepCount = 16
                )
                val corePulse = if (motion) .92f + .16f * sin(2 * PI * ambientPhase * 5f).toFloat() else 1.05f
                drawOpticalStar(c, (if (loadingMode) 4.8f else 4.2f).dp.toPx(), SpectralGold, hero = true, brightness = corePulse)
            }
            Text(
                shownTitle,
                color = StarInk.copy(alpha = titleAlpha),
                style = MaterialTheme.typography.titleMedium.copy(
                    letterSpacing = if (loadingMode) 1.sp else 0.sp,
                    shadow = if (loadingMode) StarGoldGlowShadow else StarTextShadow
                ),
                textAlign = TextAlign.Center
            )
            if (loadingMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(loadingPhrases.size) { idx ->
                        val active = idx == activeStep
                        Box(
                            Modifier.width(if (active) 16.dp else 5.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) StarChampagne.copy(alpha = .90f) else StarMuted.copy(alpha = .28f))
                        )
                    }
                }
            } else if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    color = StarMuted.copy(alpha = .74f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
            if (actionLabel != null && onAction != null) {
                Text(
                    actionLabel,
                    Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = onAction)
                        .then(if (actionTag != null) Modifier.testTag(actionTag) else Modifier)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    color = StarChampagne,
                    style = MaterialTheme.typography.labelLarge.copy(shadow = StarGoldGlowShadow),
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Seamless deep-space detail view opened from Memory Star Map.
 * Keeps the user inside the same obsidian starry sky: zoomed-in hero star,
 * luminous clarity filament, tappable/swipeable companion star orbit arc, and borderless actions.
 */
@Composable internal fun StarMapCosmicDetailScreen(
    memory: StoredMemory,
    clarityValue: Double,
    dialogue: SourceDialogue?,
    canJumpChat: Boolean,
    similarHits: List<SimilarMemoryHit>?,
    editable: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onToggleCore: () -> Unit,
    onToggleLock: () -> Unit,
    onOpenSnapshot: () -> Unit,
    onJumpChat: (SourceRef) -> Unit,
    onOpenCompanion: (StoredMemory) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val motion = rememberStarMapMotion()
    val ambientPhase = rememberStarMapPhase(motion)
    var menuOpen by remember(memory.id) { mutableStateOf(false) }
    var activeCompanion by remember(memory.id) { mutableIntStateOf(0) }
    val starColor = starCategoryColor(memory.category)
    val displayAt = memory.memoryDisplayTime()
    val hits = similarHits.orEmpty()
    val safeCompanion = if (hits.isEmpty()) 0 else activeCompanion.coerceIn(0, hits.lastIndex)
    LaunchedEffect(hits.size) {
        if (hits.isNotEmpty() && activeCompanion !in hits.indices) activeCompanion = 0
    }

    Box(Modifier.fillMaxSize().background(SpaceObsidianTop).testTag("starmap-cosmic-detail")) {
        StarMapDeepSpaceBackdrop(
            bandAngleDeg = -22f,
            phase = ambientPhase,
            motion = motion,
            seed = (starHashValue(memory.id) and 0xFF) + 31,
            modifier = Modifier.matchParentSize()
        )
        Column(Modifier.fillMaxSize()) {
            // Minimal borderless top bar
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC030610), Color.Transparent)))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onBack)
                        .testTag("back")
                        .semantics { contentDescription = "返回" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "‹",
                        color = StarInk.copy(alpha = .90f),
                        fontSize = 28.sp,
                        lineHeight = 28.sp,
                        style = MaterialTheme.typography.titleLarge.copy(shadow = StarTextShadow),
                        modifier = Modifier.offset(y = (-1).dp)
                    )
                }
                Box {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape)
                            .clickable(role = Role.Button) { menuOpen = true }
                            .testTag("memory-detail-menu")
                            .semantics { contentDescription = "更多选项" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "⋮",
                            color = StarMuted.copy(alpha = .82f),
                            fontSize = 20.sp,
                            style = MaterialTheme.typography.titleMedium.copy(shadow = StarTextShadow)
                        )
                    }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        DropdownMenuItem(
                            { Text(if (memory.core) "改为普通记忆" else "设为核心") },
                            { menuOpen = false; onToggleCore() },
                            enabled = editable
                        )
                        DropdownMenuItem(
                            { Text(if (memory.locked) "解锁" else "锁定") },
                            { menuOpen = false; onToggleLock() },
                            enabled = editable,
                            modifier = Modifier.testTag("memory-lock-toggle")
                        )
                        DropdownMenuItem(
                            { Text("查看来源快照") },
                            { menuOpen = false; onOpenSnapshot() }
                        )
                    }
                }
            }

            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Zoomed-in hero optical star
                Canvas(Modifier.fillMaxWidth().height(98.dp)) {
                    val c = Offset(size.width * .5f, size.height * .5f)
                    val breath = if (motion) .94f + .06f * sin(2 * PI * ambientPhase * 2.8f).toFloat() else 1f
                    val spin = if (motion) ambientPhase * 360f * .22f else 18f
                    drawCircle(StarChampagne.copy(alpha = .14f), 38.dp.toPx(), c, style = Stroke(.8.dp.toPx()))
                    rotate(-spin, c) {
                        drawCircle(
                            StarPortalCyan.copy(alpha = .15f),
                            25.dp.toPx(),
                            c,
                            style = Stroke(.7.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()), 0f))
                        )
                    }
                    drawOpticalStar(c, (if (memory.core) 9.8f else 8.4f).dp.toPx() * breath, starColor, hero = true, brightness = 1.12f)
                }

                // Category + date whisper
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (memory.core) {
                        Text("✧", color = StarChampagne, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(
                        "${memory.category.label} · ${memoryUiDate(displayAt)}",
                        color = StarMuted.copy(alpha = .72f),
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Centered full memory text
                Text(
                    memory.text,
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    color = StarInk,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        lineHeight = 29.sp,
                        shadow = StarTextShadow
                    ),
                    textAlign = TextAlign.Center
                )

                val extraNotes = buildList {
                    memory.annualMonthDay?.let { add("生日 $it") }
                    memory.dueDate?.let { add("到期提醒 $it") }
                }
                if (extraNotes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        extraNotes.joinToString(" · "),
                        color = StarChampagne.copy(alpha = .78f),
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(22.dp))

                // Luminous hairline clarity filament progress bar
                val fraction = (clarityValue / 100.0).toFloat().coerceIn(0.06f, 1f)
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).testTag("starmap-clarity-bar")) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "星辉清晰度",
                            color = StarMuted.copy(alpha = .58f),
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.5.sp)
                        )
                        Text(
                            memoryCosmicClarityLabel(clarityValue),
                            color = StarChampagne.copy(alpha = .88f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                        val cy = size.height * .5f
                        val pad = 3.dp.toPx()
                        val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
                        val tipX = pad + trackW * fraction
                        drawLine(
                            StarMuted.copy(alpha = .16f),
                            Offset(pad, cy),
                            Offset(size.width - pad, cy),
                            strokeWidth = 1.8.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            Brush.horizontalGradient(
                                listOf(StarPortalCyan.copy(alpha = .36f), StarChampagne.copy(alpha = .90f), Color.White),
                                startX = pad,
                                endX = tipX
                            ),
                            Offset(pad, cy),
                            Offset(tipX, cy),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            Brush.radialGradient(
                                listOf(Color.White, StarChampagne.copy(alpha = .58f), Color.Transparent),
                                center = Offset(tipX, cy),
                                radius = 7.dp.toPx()
                            ),
                            radius = 7.dp.toPx(),
                            center = Offset(tipX, cy)
                        )
                        drawCircle(Color.White, 2.3.dp.toPx(), Offset(tipX, cy))
                    }
                }

                // Optional source chat whisper directly in deep space
                val firstEvidence = memory.evidence.firstOrNull()
                if (firstEvidence != null) {
                    Spacer(Modifier.height(18.dp))
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val quoteText = dialogue?.user?.text ?: firstEvidence.quote.ifBlank { firstEvidence.snapshot }
                        if (quoteText.isNotBlank()) {
                            Text(
                                "“${quoteText.replace('\n', ' ').trim()}”",
                                color = StarMuted.copy(alpha = .68f),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                        if (canJumpChat) {
                            Text(
                                "跳到这段聊天 ›",
                                Modifier.clip(RoundedCornerShape(50))
                                    .clickable(role = Role.Button) { onJumpChat(firstEvidence.source) }
                                    .testTag("memory-jump-chat")
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                color = StarPortalCyan.copy(alpha = .86f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))

                // Interactive curved satellite orbit arc (tap OR swipe / slide across stars!)
                when {
                    similarHits == null -> {
                        Text(
                            "正在感应附近共鸣星芒…",
                            Modifier.padding(vertical = 18.dp),
                            color = StarMuted.copy(alpha = .52f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    hits.isNotEmpty() -> {
                        StarMapCompanionOrbit(
                            memoryId = memory.id,
                            hits = hits,
                            selectedIndex = safeCompanion,
                            ambientPhase = ambientPhase,
                            motion = motion,
                            onSelect = { activeCompanion = it },
                            onOpen = onOpenCompanion
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
            }

            // Borderless cosmic bottom actions
            Column(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color(0xCC030610),
                            1f to Color(0xFA030610)
                        )
                    )
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Canvas(Modifier.fillMaxWidth().height(1.dp)) {
                    drawLine(
                        Brush.horizontalGradient(listOf(Color.Transparent, StarChampagne.copy(alpha = .18f), Color.Transparent)),
                        Offset.Zero,
                        Offset(size.width, 0f),
                        strokeWidth = .8.dp.toPx()
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (memory.category.modern) {
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(50))
                                .clickable(enabled = editable && !busy, role = Role.Button, onClick = onEdit)
                                .testTag("memory-edit")
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "修改",
                                color = if (editable && !busy) StarChampagne else StarMuted.copy(alpha = .35f),
                                style = MaterialTheme.typography.labelLarge.copy(shadow = StarGoldGlowShadow),
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Box(Modifier.width(1.dp).height(14.dp).background(StarMuted.copy(alpha = .18f)))
                    }
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .clickable(enabled = editable && !busy, role = Role.Button, onClick = onDelete)
                            .testTag("memory-delete")
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "删除",
                            color = if (editable && !busy) Color(0xFFF0A29A) else StarMuted.copy(alpha = .35f),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive curved satellite orbit arc:
 * - Tap any satellite star on the arc to illuminate its memory whisper.
 * - Press and slide horizontally across the arc to smoothly scrub from star to star.
 * - Swipe left/right across the quote area below to step to adjacent companion stars.
 */
@Composable private fun StarMapCompanionOrbit(
    memoryId: String,
    hits: List<SimilarMemoryHit>,
    selectedIndex: Int,
    ambientPhase: Float,
    motion: Boolean,
    onSelect: (Int) -> Unit,
    onOpen: (StoredMemory) -> Unit
) {
    val density = LocalDensity.current
    var orbitSize by remember { mutableStateOf(IntSize.Zero) }
    val latestHits by rememberUpdatedState(hits)
    val latestSelected by rememberUpdatedState(selectedIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val markerHalf = with(density) { 16.dp.toPx() }

    fun starOffsets(width: Float, height: Float, count: Int): List<Offset> {
        if (width <= 1f || height <= 1f || count <= 0) return emptyList()
        val start = Offset(width * .09f, height * .68f)
        val control = Offset(width * .50f, height * .10f)
        val end = Offset(width * .91f, height * .68f)
        return List(count) { idx ->
            val t = if (count == 1) .5f else (.08f + idx.toFloat() / (count - 1) * .84f)
            quadPoint(start, control, end, t)
        }
    }

    val points = remember(orbitSize, hits.size) {
        starOffsets(orbitSize.width.toFloat(), orbitSize.height.toFloat(), hits.size)
    }
    val latestPoints by rememberUpdatedState(points)

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (hits.size > 1) "附近 ${hits.size} 颗共鸣伴星 · 轻点或滑动切换" else "附近 1 颗共鸣伴星",
            color = StarMuted.copy(alpha = .58f),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp)
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.fillMaxWidth().height(64.dp)
                .testTag("starmap-companion-orbit")
                .onSizeChanged { orbitSize = it }
                .pointerInput(memoryId, hits.size) {
                    fun nearestIndex(pos: Offset): Int? {
                        val pts = latestPoints
                        if (pts.isEmpty()) return null
                        return pts.indices.minByOrNull { i -> abs(pts[i].x - pos.x) }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.isConsumed || latestPoints.isEmpty()) return@awaitEachGesture
                        var lastPos = down.position
                        var totalDx = 0f
                        var totalDy = 0f
                        var scrubbing = false
                        var lifted = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                lastPos = change.position
                                lifted = true
                                break
                            }
                            val dx = change.position.x - lastPos.x
                            val dy = change.position.y - lastPos.y
                            lastPos = change.position
                            totalDx += dx
                            totalDy += dy
                            if (!scrubbing && abs(totalDx) > viewConfiguration.touchSlop * .6f && abs(totalDx) >= abs(totalDy)) {
                                scrubbing = true
                            }
                            if (scrubbing) {
                                change.consume()
                                nearestIndex(change.position)?.let { idx ->
                                    if (idx != latestSelected) latestOnSelect(idx)
                                }
                            }
                        }
                        if (!scrubbing && lifted) {
                            nearestIndex(lastPos)?.let { idx ->
                                if (idx != latestSelected) latestOnSelect(idx)
                            }
                        }
                    }
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val start = Offset(w * .09f, h * .68f)
                val control = Offset(w * .50f, h * .10f)
                val end = Offset(w * .91f, h * .68f)
                val arcPath = Path().apply {
                    moveTo(start.x, start.y)
                    quadraticTo(control.x, control.y, end.x, end.y)
                }
                drawPath(
                    arcPath,
                    StarPortalCyan.copy(alpha = .22f),
                    style = Stroke(
                        width = .95.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.5.dp.toPx()), 0f)
                    )
                )
                val pts = starOffsets(w, h, hits.size)
                val sel = selectedIndex.coerceIn(0, hits.lastIndex)
                val selPt = pts.getOrNull(sel)
                if (selPt != null) {
                    drawLine(
                        Brush.verticalGradient(
                            listOf(StarChampagne.copy(alpha = .58f), StarChampagne.copy(alpha = .08f)),
                            startY = selPt.y + 8.dp.toPx(),
                            endY = h
                        ),
                        Offset(selPt.x, selPt.y + 8.dp.toPx()),
                        Offset(selPt.x, h),
                        strokeWidth = .9.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                pts.forEachIndexed { idx, pt ->
                    val hit = hits[idx]
                    val col = starCategoryColor(hit.memory.category)
                    val active = idx == sel
                    val pulse = if (motion) .94f + .06f * sin(2 * PI * (ambientPhase * 2.4f + idx * .31f)).toFloat() else 1f
                    if (active) {
                        drawCircle(StarChampagne.copy(alpha = .46f), 11.dp.toPx(), pt, style = Stroke(.85.dp.toPx()))
                        drawOpticalStar(pt, 5.2.dp.toPx() * pulse, col, hero = true, brightness = 1.16f)
                    } else {
                        drawOpticalStar(pt, 3.1.dp.toPx() * pulse, col, hero = false, brightness = .78f)
                    }
                }
            }
            // Accessibility & test semantic nodes for each satellite star
            if (orbitSize != IntSize.Zero) {
                points.forEachIndexed { idx, pt ->
                    val hit = hits[idx]
                    Box(
                        Modifier.offset {
                            IntOffset((pt.x - markerHalf).roundToInt(), (pt.y - markerHalf).roundToInt())
                        }.size(32.dp)
                            .testTag("starmap-companion-${hit.memory.id}")
                            .semantics {
                                contentDescription = "共鸣伴星 ${idx + 1}"
                                role = Role.Button
                                onClick(label = "切换到这颗伴星") {
                                    onSelect(idx)
                                    true
                                }
                            }
                    )
                }
            }
        }

        val currentHit = hits[selectedIndex.coerceIn(0, hits.lastIndex)]
        val swipeModifier = Modifier.fillMaxWidth()
            .testTag("starmap-companion-whisper")
            .pointerInput(memoryId, hits.size) {
                val threshold = 42.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed || latestHits.size <= 1) return@awaitEachGesture
                    var lastPos = down.position
                    var totalDx = 0f
                    var totalDy = 0f
                    var horizontal = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val dx = change.position.x - lastPos.x
                        val dy = change.position.y - lastPos.y
                        lastPos = change.position
                        totalDx += dx
                        totalDy += dy
                        if (!horizontal && abs(totalDx) > viewConfiguration.touchSlop && abs(totalDx) > abs(totalDy) * 1.1f) {
                            horizontal = true
                        }
                        if (horizontal) change.consume()
                    }
                    if (horizontal && abs(totalDx) >= threshold) {
                        val count = latestHits.size
                        val next = if (totalDx < 0f) (latestSelected + 1).coerceAtMost(count - 1)
                        else (latestSelected - 1).coerceAtLeast(0)
                        if (next != latestSelected) latestOnSelect(next)
                    }
                }
            }

        Box(swipeModifier.padding(top = 6.dp, bottom = 4.dp)) {
            if (motion) {
                AnimatedContent(
                    targetState = currentHit,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    label = "伴星切换"
                ) { hit ->
                    StarMapCompanionWhisperBody(hit, onOpen)
                }
            } else {
                StarMapCompanionWhisperBody(currentHit, onOpen)
            }
        }
    }
}

@Composable private fun StarMapCompanionWhisperBody(
    hit: SimilarMemoryHit,
    onOpen: (StoredMemory) -> Unit
) {
    val percent = (hit.score * 100).let { it.toInt() + if (it - it.toInt() >= 0.5) 1 else 0 }.coerceIn(0, 100)
    val hitDate = hit.memory.memoryDisplayTime()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "${memoryTimelineDate(hitDate)} · $percent% 共鸣",
            color = StarPortalCyan.copy(alpha = .84f),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp)
        )
        Text(
            "“${hit.memory.text.replace('\n', ' ').trim()}”",
            color = StarInk.copy(alpha = .88f),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                lineHeight = 22.sp,
                shadow = StarTextShadow
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            "前往这颗星芒 ›",
            Modifier.clip(RoundedCornerShape(50))
                .clickable(role = Role.Button) { onOpen(hit.memory) }
                .testTag("starmap-companion-open")
                .padding(horizontal = 12.dp, vertical = 6.dp),
            color = StarChampagne,
            style = MaterialTheme.typography.labelMedium.copy(shadow = StarGoldGlowShadow),
            fontWeight = FontWeight.Medium
        )
    }
}
