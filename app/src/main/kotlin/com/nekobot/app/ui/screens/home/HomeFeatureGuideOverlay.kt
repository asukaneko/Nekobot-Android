package com.nekobot.app.ui.screens.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nekobot.app.R
import com.nekobot.app.data.local.HomeStyle

/** 先对比两种布局，确认后才切换首页。 */
@Composable
internal fun HomeStyleDialog(initial: HomeStyle, onChoose: (HomeStyle) -> Unit, onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(initial) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 460.dp).fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(R.string.home_guide_choose_title), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf(HomeStyle.MODE_CARDS, HomeStyle.SESSIONS).forEach { style ->
                        HomeStyleOption(
                            style = style,
                            selected = selected == style,
                            onSelect = { selected = style },
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.home_guide_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.home_guide_skip))
                    }
                    Button(onClick = { onChoose(selected) }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.common_confirm))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeStyleOption(style: HomeStyle, selected: Boolean, onSelect: () -> Unit, modifier: Modifier) {
    val cards = style == HomeStyle.MODE_CARDS
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.clip(shape)
            .background(if (selected) lerp(colors.surface, colors.primary, 0.07f) else colors.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HomeStylePreview(cards)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (cards) R.string.home_guide_choose_modes else R.string.home_guide_choose_sessions),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null, modifier = Modifier.size(19.dp),
                tint = if (selected) colors.primary else colors.onSurfaceVariant
            )
        }
        Text(
            stringResource(if (cards) R.string.home_guide_cards_desc else R.string.home_guide_sessions_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
    }
}

/** 按同一比例绘制首页缩略图，跟随主题色，不读取用户头像和聊天内容。 */
@Composable
private fun HomeStylePreview(cards: Boolean) {
    val colors = MaterialTheme.colorScheme
    val page = lerp(colors.surface, colors.onSurface, 0.055f)
    val ink = colors.onSurface
    val accent = colors.primary
    val person = rememberVectorPainter(Icons.Default.Person)
    val robot = rememberVectorPainter(Icons.Default.SmartToy)
    val chat = rememberVectorPainter(Icons.Default.ChatBubble)
    val search = rememberVectorPainter(Icons.Default.Search)
    val heart = rememberVectorPainter(Icons.Default.Favorite)
    val add = rememberVectorPainter(Icons.Default.Add)
    Canvas(Modifier.fillMaxWidth().aspectRatio(0.83f).clip(RoundedCornerShape(11.dp)).background(page)) {
        val unit = size.width / 120f
        fun bar(x: Float, y: Float, w: Float, h: Float, color: Color, r: Float = h / 2) {
            drawRoundRect(color, Offset(x * unit, y * unit), Size(w * unit, h * unit), CornerRadius(r * unit))
        }
        fun glyph(painter: Painter, x: Float, y: Float, side: Float, color: Color) {
            translate(x * unit, y * unit) {
                with(painter) { draw(Size(side * unit, side * unit), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color)) }
            }
        }
        bar(10f, 10f, 26f, 6f, ink)
        glyph(if (cards) chat else add, 84f, 8f, 10f, ink)
        glyph(search, 100f, 7f, 12f, ink)
        if (cards) {
            bar(8f, 24f, 104f, 29f, colors.surface, 7f)
            bar(13f, 28f, 10f, 10f, accent.copy(alpha = 0.25f))
            glyph(person, 14f, 29f, 8f, accent)
            bar(27f, 31f, 38f, 4f, ink.copy(alpha = 0.62f))
            bar(13f, 41f, 94f, 8f, accent)
            bar(38f, 64f, 77f, 60f, Color(0xFF1C262B), 9f)
            bar(14f, 60f, 84f, 69f, ink.copy(alpha = 0.09f), 10f)
            bar(14f, 57f, 84f, 69f, lerp(colors.surface, accent, 0.12f), 10f)
            bar(21f, 64f, 70f, 39f, accent.copy(alpha = 0.15f), 6f)
            glyph(person, 39f, 68f, 34f, accent)
            bar(22f, 108f, 33f, 4f, ink)
            bar(22f, 116f, 44f, 3f, ink.copy(alpha = 0.48f))
            bar(72f, 110f, 18f, 8f, accent)
            bar(48f, 134f, 11f, 4f, accent)
            bar(62f, 134f, 4f, 4f, ink.copy(alpha = 0.24f))
            bar(69f, 134f, 4f, 4f, ink.copy(alpha = 0.24f))
        } else {
            bar(8f, 24f, 104f, 12f, ink.copy(alpha = 0.09f))
            bar(9f, 25f, 26f, 10f, colors.surface)
            repeat(4) { bar(16f + it * 25f, 29f, 12f, 2f, ink.copy(alpha = 0.52f)) }
            listOf(person, robot, heart, person).forEachIndexed { i, icon ->
                val y = 41f + i * 25f
                val tint = when (i) {
                    1 -> Color(0xFF35886F)
                    3 -> Color(0xFF537FB2)
                    else -> accent
                }
                bar(8f, y, 104f, 22f, colors.surface, 6f)
                bar(12f, y + 4f, 14f, 14f, tint.copy(alpha = 0.16f))
                glyph(icon, 14f, y + 6f, 10f, tint)
                bar(31f, y + 5f, if (i % 2 == 0) 32f else 43f, 4f, ink.copy(alpha = 0.86f))
                bar(31f, y + 13f, 62f - i * 5f, 3f, ink.copy(alpha = 0.36f))
                bar(95f, y + 6f, 12f, 2f, ink.copy(alpha = 0.32f))
            }
        }
    }
}
