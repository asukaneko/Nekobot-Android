package app.lianxu.independent

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private data class BookTone(
    val start: Color,
    val end: Color,
    val border: Color,
    val spineTop: Color,
    val spineBottom: Color,
    val stampBorder: Color,
    val stampBg: Color,
    val accent: Color
)

private val keepsakeNight @Composable get() = Paper.luminance() < .4f

private val keepsakeBg @Composable
get() = if (keepsakeNight) Color(0xFF241F1C) else Color(0xFFF6F2EC)

private val keepsakeDot @Composable
get() = if (keepsakeNight) Color(0x22DFB8A8) else Color(0x2EA88476)

private val keepsakeInk @Composable
get() = if (keepsakeNight) Color(0xFFF4EAE2) else Color(0xFF3A241D)

private val keepsakeSub @Composable
get() = if (keepsakeNight) Color(0xFFBBA99D) else Color(0xFF8B6B60)

private val keepsakeRose @Composable
get() = if (keepsakeNight) Color(0xFFE0B3A2) else Color(0xFF8C5849)

@Composable
private fun bookTone(index: Int): BookTone = if (keepsakeNight) {
    when (index % 3) {
        1 -> BookTone(
            Color(0xFF393129), Color(0xFF2F2821), Color(0xFF534639),
            Color(0xFFA88A68), Color(0xFF84684B), Color(0xFF8C7458), Color(0x332B241D), Color(0xFFDFC4A2)
        )
        2 -> BookTone(
            Color(0xFF2D352F), Color(0xFF252C27), Color(0xFF425046),
            Color(0xFF74927C), Color(0xFF56705D), Color(0xFF6B8572), Color(0x33202822), Color(0xFFB3CEBA)
        )
        else -> BookTone(
            Color(0xFF3B2D29), Color(0xFF302421), Color(0xFF58433C),
            Color(0xFFA87364), Color(0xFF835548), Color(0xFF936A5D), Color(0x332B211E), Color(0xFFE4B8A8)
        )
    }
} else {
    when (index % 3) {
        1 -> BookTone(
            Color(0xFFFCF7F0), Color(0xFFF3E7D7), Color(0xFFE5D4BF),
            Color(0xFFD5B590), Color(0xFFBA9369), Color(0xFFC7A681), Color(0xA8FFFCFA), Color(0xFF7C5B3B)
        )
        2 -> BookTone(
            Color(0xFFF5F8F5), Color(0xFFE7EFE9), Color(0xFFD2DFD5),
            Color(0xFF9EB9A5), Color(0xFF7B9B84), Color(0xFF93B09A), Color(0xA8FFFCFA), Color(0xFF486B53)
        )
        else -> BookTone(
            Color(0xFFFDF6F2), Color(0xFFF5E4DC), Color(0xFFE7CFC5),
            Color(0xFFDCA999), Color(0xFFBE8676), Color(0xFFCFA091), Color(0xA8FFFCFA), Color(0xFF8A5849)
        )
    }
}

private fun Modifier.dashedBorder(color: Color, radiusDp: Float = 9f, strokeDp: Float = 1f) = drawBehind {
    val stroke = strokeDp.dp.toPx()
    val inset = stroke / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radiusDp.dp.toPx()),
        style = Stroke(
            width = stroke,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        )
    )
}

@Composable
private fun BookJacket(
    index: Int,
    modifier: Modifier = Modifier,
    paddingValues: PaddingValues = PaddingValues(start = 20.dp, end = 14.dp, top = 13.dp, bottom = 13.dp),
    content: @Composable RowScope.() -> Unit
) {
    val tone = bookTone(index)
    val shape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 17.dp, bottomEnd = 17.dp)
    Row(
        modifier
            .fillMaxWidth()
            .shadow(if (keepsakeNight) 2.dp else 3.dp, shape, ambientColor = tone.spineBottom, spotColor = tone.spineBottom)
            .clip(shape)
            .background(Brush.linearGradient(listOf(tone.start, tone.end)))
            .border(1.dp, tone.border, shape)
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(listOf(tone.spineTop, tone.spineBottom)),
                    size = Size(7.dp.toPx(), size.height)
                )
            }
            .padding(paddingValues),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
private fun VintageStamp(value: String, tone: BookTone) {
    val shape = RoundedCornerShape(9.dp)
    Text(
        value,
        Modifier
            .clip(shape)
            .background(tone.stampBg)
            .dashedBorder(tone.stampBorder, radiusDp = 9f)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = tone.accent,
        maxLines = 1
    )
}

@Composable
internal fun KeepsakeEntry(count: Int, open: () -> Unit) {
    val tone = bookTone(0)
    BookJacket(0, Modifier.testTag("profile-keepsake").clickable(role = Role.Button, onClick = open)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("纪念册", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = keepsakeInk)
            Text(
                if (count == 0) "创建角色后开启你们的纪念册" else "已收藏 ${count} 位角色的陪伴点滴",
                style = MaterialTheme.typography.bodySmall,
                color = keepsakeSub
            )
        }
        VintageStamp("$count 册 ›", tone)
    }
}

private fun formatCount(n: Long) = if (n < 10000) "$n" else String.format(Locale.ROOT, "%.1f 万", n / 10000.0)

@Composable
internal fun KeepsakeBookScreen(vm: AppState, onlyRole: String? = null) {
    val zone = ZoneId.systemDefault()
    var shelf by remember { mutableStateOf<KeepsakeShelf?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(vm, zone, vm.processingRevision, onlyRole) {
        try {
            shelf = KeepsakeRepository.load(vm.processing, zone)
            error = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = true
        }
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val book = shelf?.books?.find { it.friend.id == (onlyRole ?: selected) }
    fun back() {
        if (onlyRole == null && selected != null) selected = null else vm.back()
    }
    BackHandler(selected != null) { back() }
    val bg = keepsakeBg
    val dotColor = keepsakeDot
    Column(
        Modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                val step = 14.dp.toPx()
                val radius = 0.85.dp.toPx()
                var y = step / 2f
                while (y < size.height) {
                    var x = step / 2f
                    while (x < size.width) {
                        drawCircle(dotColor, radius, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
    ) {
        Header("纪念册", ::back)
        val data = shelf
        when {
            error -> Text("纪念册暂时无法读取", Modifier.padding(20.dp), color = keepsakeInk)
            data == null -> CircularProgressIndicator(Modifier.padding(20.dp))
            book != null -> key(book.friend.id) { BookPage(vm, book, data.books.indexOf(book) + 1, LocalDate.now(zone)) }
            onlyRole != null -> Text("未找到这位角色的纪念册", Modifier.padding(20.dp), color = keepsakeInk)
            else -> ShelfOverview(data, zone) { selected = it }
        }
    }
}

@Composable
private fun ShelfOverview(data: KeepsakeShelf, zone: ZoneId, openBook: (String) -> Unit) {
    val primaryTone = bookTone(0)
    val today = LocalDate.now(zone)
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(primaryTone.start, primaryTone.end)))
                    .border(1.dp, primaryTone.border, shape)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("全部陪伴总览", style = MaterialTheme.typography.labelSmall, color = keepsakeSub)
                    Text("共 ${data.books.size} 册", style = MaterialTheme.typography.labelSmall, color = keepsakeSub)
                }
                Row(Modifier.fillMaxWidth()) {
                    listOf(
                        "${data.books.size} 位" to "陪伴角色",
                        formatCount(data.messages) to "总消息",
                        "${data.memories}" to "总记忆",
                        "约 ${formatCount(data.tokens)}" to "总 Token"
                    ).forEach { (value, label) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                value,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = keepsakeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(label, style = MaterialTheme.typography.labelSmall, color = keepsakeSub)
                        }
                    }
                }
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("书架 · 每位角色的专属一册", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = keepsakeInk)
                Text("点一册翻开", style = MaterialTheme.typography.labelSmall, color = keepsakeSub)
            }
        }
        if (data.books.isEmpty()) {
            item { Text("创建角色后开启你们的纪念册", Modifier.padding(12.dp), color = keepsakeSub) }
        }
        itemsIndexed(data.books, key = { _, v -> v.friend.id }) { i, v ->
            val tone = bookTone(i)
            BookJacket(i, Modifier.testTag("keepsake-book-${v.friend.id}").clickable(role = Role.Button) { openBook(v.friend.id) }) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.5.dp, if (keepsakeNight) Color(0xFF4B3D36) else Color(0xFFFFFDFB), RoundedCornerShape(14.dp))
                ) {
                    Avatar(v.friend, 46)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        v.friend.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = keepsakeInk,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("${v.messages} 条消息 · ${v.notes.size} 条记忆", style = MaterialTheme.typography.bodySmall, color = keepsakeSub)
                }
                VintageStamp(if (v.messages == 0L) "未启封 ›" else "${v.duration(today)} 天 ›", tone)
            }
        }
    }
}

@Composable
private fun BookPage(vm: AppState, b: KeepsakeVolume, vol: Int, today: LocalDate) {
    val names = "${vm.persona.name.ifBlank { "我" }} & ${b.friend.name}"
    val date = b.firstDay?.toString() ?: "未启封"
    val tone = bookTone(0)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BookJacket(0, paddingValues = PaddingValues(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, tone.spineBottom.copy(alpha = .32f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "KEEPSAKE · VOL.${vol.toString().padStart(2, '0')}",
                        color = keepsakeRose,
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.6.sp
                    )
                    Text(
                        names,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = keepsakeInk,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (b.firstDay == null) "尚未启封 · 等待写下第一页" else "始于 $date · ${b.peak() ?: "温柔相伴"}",
                        color = keepsakeSub,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                VintageStamp(if (b.firstDay == null) "待启封" else "初遇 · ${date.takeLast(5)}", tone)
            }
        }

        Photograph(vm, b, names, today, date)

        Ticket(b, date)

        val groups = remember(b) { b.groups() }
        var page by rememberSaveable { mutableIntStateOf(0) }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("时光轴 · 点点滴滴", Modifier.weight(1f), color = keepsakeInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (groups.size > 1) {
                val pillShape = RoundedCornerShape(50)
                Text(
                    "翻看下一组 ↻",
                    Modifier
                        .clip(pillShape)
                        .background(if (keepsakeNight) Color(0xFF332925) else Color(0xFFFFFDFB))
                        .border(1.dp, tone.border, pillShape)
                        .clickable(role = Role.Button) { page = (page + 1) % groups.size }
                        .testTag("keepsake-shuffle")
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = keepsakeRose
                )
            }
        }

        val lineColor = if (keepsakeNight) Color(0xFF7B5C52) else Color(0xFFD6B4A7)
        val dotRose = if (keepsakeNight) Color(0xFFD59688) else Color(0xFFC48272)
        val dotSage = if (keepsakeNight) Color(0xFF8BB096) else Color(0xFF6A9077)
        val noteBg = if (keepsakeNight) Color(0xFF2E2623) else Color(0xFFFFFDFB)
        val noteBorder = if (keepsakeNight) Color(0xFF473A35) else Color(0xFFECE0DA)
        val pageBg = keepsakeBg

        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
                .drawBehind {
                    if (groups.isNotEmpty()) {
                        val x = 5.dp.toPx()
                        drawLine(
                            lineColor,
                            Offset(x, 12.dp.toPx()),
                            Offset(x, (size.height - 12.dp.toPx()).coerceAtLeast(12.dp.toPx())),
                            1.4.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                        )
                    }
                },
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (groups.isEmpty()) {
                Text("这一页留给你们将来的回忆。", Modifier.padding(16.dp), color = keepsakeSub)
            } else {
                groups[page % groups.size].forEachIndexed { idx, note ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier
                                .padding(top = 13.dp)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(pageBg)
                                .padding(1.5.dp)
                                .clip(CircleShape)
                                .background(if (idx % 2 == 0) dotRose else dotSage)
                        )
                        Column(
                            Modifier
                                .padding(start = 10.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(noteBg)
                                .border(1.dp, noteBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(note.date.ifBlank { "珍藏片段" }, style = MaterialTheme.typography.labelSmall, color = keepsakeSub)
                                Text(note.category, style = MaterialTheme.typography.labelSmall, color = keepsakeRose)
                            }
                            Text(note.text, style = MaterialTheme.typography.bodyMedium, color = keepsakeInk)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Photograph(vm: AppState, b: KeepsakeVolume, names: String, today: LocalDate, date: String) {
    var back by rememberSaveable { mutableStateOf(false) }
    val angle by animateFloatAsState(if (back) 180f else 0f, tween(520), label = "翻拍立得")
    val reverse = angle > 90f
    val night = keepsakeNight
    val frontCardBg = if (night) Color(0xFF332A26) else Color(0xFFFFFDFB)
    val backCardBg = if (night) Color(0xFF352A26) else Color(0xFFFBF2EC)
    val cardBorder = if (night) Color(0xFF53423C) else Color(0xFFEBDCD5)
    val photoBrush = if (night) {
        Brush.linearGradient(listOf(Color(0xFF473530), Color(0xFF3A2B27), Color(0xFF352623)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFF9EBE3), Color(0xFFF1D5CA), Color(0xFFEAC8BC)))
    }
    val warmGlow = if (night) Color(0x55E2B397) else Color(0xB8FFF3DE)
    val frameStroke = if (night) Color(0xFF4B3D36) else Color(0xFFFFFDFB)
    val heartColor = if (night) Color(0xFFD68D80) else Color(0xFFC47D6E)
    val dashedColor = if (night) Color(0xFF8C695D) else Color(0xFFD7B4A7)
    val ink = if (night) Color(0xFFE0B3A2) else Color(0xFF7D4C3E)

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .rotate(if (reverse) 0.8f else -1.1f)
                .graphicsLayer {
                    rotationY = angle
                    cameraDistance = 12f * density
                }
                .shadow(if (night) 5.dp else 7.dp, shape, ambientColor = Color(0x55845648), spotColor = Color(0x55845648))
                .clip(shape)
                .background(if (reverse) backCardBg else frontCardBg)
                .border(1.dp, cardBorder, shape)
                .clickable(role = Role.Button) { back = !back }
                .testTag("keepsake-polaroid")
                .padding(11.dp)
        ) {
            Box(Modifier.fillMaxWidth().graphicsLayer { rotationY = if (reverse) 180f else 0f }) {
                if (!reverse) {
                    Column(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 136.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(photoBrush)
                                .drawBehind {
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(warmGlow, Color.Transparent),
                                            center = Offset(size.width * 0.72f, size.height * 0.25f),
                                            radius = size.width * 0.58f
                                        ),
                                        radius = size.width * 0.58f,
                                        center = Offset(size.width * 0.72f, size.height * 0.25f)
                                    )
                                }
                                .padding(vertical = 14.dp, horizontal = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.size(112.dp, 62.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier
                                        .align(Alignment.CenterStart)
                                        .rotate(-4.5f)
                                        .shadow(4.dp, RoundedCornerShape(17.dp))
                                        .clip(RoundedCornerShape(17.dp))
                                        .background(frameStroke)
                                        .padding(2.5.dp)
                                ) {
                                    SelfAvatar(vm.userAvatar, 54, "keepsake-self")
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.CenterEnd)
                                        .rotate(4.5f)
                                        .shadow(4.dp, RoundedCornerShape(17.dp))
                                        .clip(RoundedCornerShape(17.dp))
                                        .background(frameStroke)
                                        .padding(2.5.dp)
                                ) {
                                    Avatar(b.friend, 54)
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = (-2).dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(frameStroke)
                                        .padding(2.dp)
                                        .clip(CircleShape)
                                        .background(heartColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Canvas(Modifier.size(10.dp)) {
                                        val w = size.width
                                        val h = size.height
                                        val heart = Path().apply {
                                            moveTo(w * .5f, h * .90f)
                                            cubicTo(-w * .20f, h * .45f, w * .15f, -h * .12f, w * .5f, h * .28f)
                                            cubicTo(w * .85f, -h * .12f, w * 1.20f, h * .45f, w * .5f, h * .90f)
                                            close()
                                        }
                                        drawPath(heart, Color(0xFFFFFAF8))
                                    }
                                }
                            }
                            Text(
                                "相伴 ${b.duration(today)} 天",
                                color = keepsakeInk,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val words = when {
                            b.characters < 10000 -> "写下 ${b.characters} 字，每一句都留在这里"
                            b.characters < 100000 -> "写下 ${formatCount(b.characters)} 字，已攒成一叠手稿"
                            else -> "写下 ${formatCount(b.characters)} 字，约合 ${b.characters / 100000} 本十万字的书"
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                words,
                                Modifier.weight(1f),
                                color = keepsakeInk.copy(alpha = .85f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("点我翻面 ↻", color = keepsakeRose, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                } else {
                    // Single unified stationery card with one crisp inner dashed frame (matching preview v6)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 178.dp)
                            .dashedBorder(dashedColor, radiusDp = 6f, strokeDp = 1f)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (b.firstDay == null) {
                                "这一册还留着空白扉页，等你们聊起第一句话，初遇的日戳就会自动盖在这里。"
                            } else {
                                "「初遇于 $date。最常相伴在${b.peak()}，${b.busiest?.key} 聊得最久，一共说了 ${b.busiest?.value} 句话。」"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 20.sp,
                            color = keepsakeInk
                        )

                        Column(
                            Modifier
                                .align(Alignment.End)
                                .padding(top = 6.dp, bottom = 2.dp)
                                .rotate(-2.3f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Box(
                                Modifier.drawBehind {
                                    drawOval(
                                        brush = Brush.radialGradient(
                                            colors = listOf(warmGlow.copy(alpha = if (night) .26f else .52f), Color.Transparent),
                                            center = center,
                                            radius = size.width.coerceAtLeast(1f) * .62f
                                        ),
                                        topLeft = Offset(-size.width * .12f, -size.height * .22f),
                                        size = Size(size.width * 1.24f, size.height * 1.44f)
                                    )
                                }
                            ) {
                                GoldSignature(names, ink)
                            }
                            Canvas(Modifier.width(122.dp).height(8.dp).padding(end = 2.dp)) {
                                val path = Path().apply {
                                    moveTo(size.width * .03f, size.height * .82f)
                                    quadraticTo(size.width * .52f, size.height * .15f, size.width * .97f, size.height * .62f)
                                }
                                drawPath(path, ink.copy(alpha = .48f), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
                            }
                        }

                        FlowRow(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("初遇 · $date", color = keepsakeSub, style = MaterialTheme.typography.labelSmall)
                            Text("点我翻回正面 ↻", color = keepsakeRose, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Translucent striped blush washi tape centered across the top edge
        Canvas(
            Modifier
                .align(Alignment.TopCenter)
                .rotate(-2f)
                .size(74.dp, 16.dp)
        ) {
            val base = if (night) Color(0x999B6E62) else Color(0xA6E6BFB2)
            val stripe = if (night) Color(0x99BA8D80) else Color(0xA6F4DBD1)
            val projectedWidth = kotlin.math.abs(kotlin.math.cos(Math.toRadians(angle.toDouble()))).toFloat()
            scale(scaleX = projectedWidth, scaleY = 1f) {
                clipRect {
                    drawRect(base)
                    var x = -size.height
                    val step = 10.dp.toPx()
                    while (x < size.width + size.height) {
                        val p = Path().apply {
                            moveTo(x, size.height)
                            lineTo(x + size.height, 0f)
                            lineTo(x + size.height + step * .48f, 0f)
                            lineTo(x + step * .48f, size.height)
                            close()
                        }
                        drawPath(p, stripe)
                        x += step
                    }
                }
            }
        }
    }
}

@Composable
private fun Ticket(b: KeepsakeVolume, date: String) {
    val night = keepsakeNight
    val pageBg = keepsakeBg
    val ticketBg = if (night) Color(0xFF2F2824) else Color(0xFFFFFDFB)
    val ticketBorder = if (night) Color(0xFF55433C) else Color(0xFFE7D2C8)
    val cellBg = if (night) Color(0xFF3A302B) else Color(0xFFFAF2ED)
    val shape = RoundedCornerShape(12.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .shadow(if (night) 1.dp else 2.dp, shape, ambientColor = Color(0x28845648), spotColor = Color(0x28845648))
            .clip(shape)
            .background(ticketBg)
            .drawBehind {
                val stroke = 1.dp.toPx()
                val inset = stroke / 2f
                drawRoundRect(
                    ticketBorder, Offset(inset, inset), Size(size.width - stroke, size.height - stroke),
                    CornerRadius(12.dp.toPx() - inset), style = Stroke(stroke)
                )
            }
            .padding(vertical = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 15.dp).heightIn(min = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                if (b.firstDay == null) "NEW · 空白时光票" else "No. ${date.replace("-", "")} · 时光纪念票",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = keepsakeRose,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                b.peak() ?: "待开启",
                style = MaterialTheme.typography.labelSmall,
                color = keepsakeSub,
                maxLines = 1
            )
        }
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val y = 8.dp.toPx()
            val r = 6.5.dp.toPx()
            // Crisp dashed perforation line aligned with side notches
            drawLine(
                color = ticketBorder,
                start = Offset(r + 4.dp.toPx(), y),
                end = Offset(size.width - r - 4.dp.toPx(), y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            )
            // Left & right punched semicircular notches with crisp arc border
            val leftRect = Rect(-r, y - r, r, y + r)
            drawArc(pageBg, -90f, 180f, true, leftRect.topLeft, leftRect.size)
            drawArc(ticketBorder, -90f, 180f, false, leftRect.topLeft, leftRect.size, style = Stroke(1.dp.toPx()))
            val rightRect = Rect(size.width - r, y - r, size.width + r, y + r)
            drawArc(pageBg, 90f, 180f, true, rightRect.topLeft, rightRect.size)
            drawArc(ticketBorder, 90f, 180f, false, rightRect.topLeft, rightRect.size, style = Stroke(1.dp.toPx()))
        }
        val cells = listOf(
            "${b.messages} 条" to "往来消息",
            "约 ${formatCount(b.tokens)}" to "对话 Token",
            "${b.notes.size} 条" to "珍藏记忆",
            "${b.activeDays} 天" to "聊天天数"
        )
        Column(Modifier.padding(horizontal = 15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cells.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (value, label) ->
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(cellBg)
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                value,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = keepsakeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(label, style = MaterialTheme.typography.labelSmall, color = keepsakeSub)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun GoldSignature(names: String, ink: Color) {
    val motion = rememberCoroutineScope().coroutineContext[androidx.compose.ui.MotionDurationScale]
    val enabled = motion?.let { it.scaleFactor > 0f } ?: android.animation.ValueAnimator.areAnimatorsEnabled()
    val phase = if (enabled) {
        rememberInfiniteTransition(label = "落款").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = 7000
                    1f at 3000 using LinearEasing
                }
            ),
            label = "烫金轻扫"
        ).value
    } else 1f
    val shimmerCore = if (keepsakeNight) Color(0xFFFFF5E0) else Color(0xFFFFFBF2)
    val shimmerEdge = if (keepsakeNight) Color(0xFFF3CFA5) else Color(0xFFF0C6A8)
    val brush = object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val width = size.width.coerceAtLeast(1f)
            val center = (-0.25f + 1.50f * phase) * width
            val half = 0.24f * width
            return LinearGradientShader(
                from = Offset(center - half, 0f),
                to = Offset(center + half, 0f),
                colors = listOf(ink, shimmerEdge, shimmerCore, shimmerEdge, ink),
                colorStops = listOf(0f, 0.34f, 0.50f, 0.66f, 1f)
            )
        }
    }
    Text(
        names,
        Modifier.testTag("keepsake-signature"),
        fontFamily = BrandTypeface,
        fontSize = 25.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleLarge.copy(brush = brush)
    )
}
