package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private data class BannerColors(val surface: Color, val border: Color, val title: Color, val body: Color,
                                val accent: Color, val onAccent: Color, val secondary: Color)
private val warningLight = BannerColors(Color(0xFFFBF3E4), Color(0xFFE5C896), Color(0xFF472D0D), Color(0xFF6E5232), Color(0xFF9A5B13), Color(0xFFFFFFFF), Color(0xFF6E3E08))
private val warningDark = BannerColors(Color(0xFF352B1E), Color(0xFF665031), Color(0xFFF7E5C8), Color(0xFFCEBA9D), Color(0xFFE0A85B), Color(0xFF241809), Color(0xFFF2CB90))
private val blockedLight = BannerColors(Color(0xFFFAF0EE), Color(0xFFE2B6B0), Color(0xFF4A1E1B), Color(0xFF734844), Color(0xFF9E3B34), Color(0xFFFFFFFF), Color(0xFF7A2923))
private val blockedDark = BannerColors(Color(0xFF382423), Color(0xFF6E413E), Color(0xFFF9E3E1), Color(0xFFD4B2AF), Color(0xFFDF7B73), Color(0xFF22100F), Color(0xFFF4B9B3))
private val runningLight = BannerColors(Color(0xFFEEF4EF), Color(0xFFC3D8C7), Color(0xFF223B29), Color(0xFF4C6954), Color(0xFF426A4E), Color(0xFFFFFFFF), Color(0xFF426A4E))
private val runningDark = BannerColors(Color(0xFF233027), Color(0xFF3E5745), Color(0xFFDFEFE3), Color(0xFFAFC4B4), Color(0xFF95C4A2), Color(0xFF233027), Color(0xFF95C4A2))

@Composable internal fun ChatSummaryBanner(guard: ChatSummaryGuard, retry: () -> Unit, details: () -> Unit, models: () -> Unit) {
    val dark = Paper.luminance() < .5f
    val colors = when (guard.state) {
        ChatSummaryGuard.State.Hidden -> return
        ChatSummaryGuard.State.Warning -> if (dark) warningDark else warningLight
        ChatSummaryGuard.State.Blocked -> if (dark) blockedDark else blockedLight
        ChatSummaryGuard.State.Running -> if (dark) runningDark else runningLight
    }
    val running = guard.state == ChatSummaryGuard.State.Running
    val highlight = when {
        !dark || running -> colors.accent
        guard.sendBlocked -> Color(0xFFEE9B94)
        else -> Color(0xFFEAB66E)
    }
    val tint = when {
        running && dark -> .18f
        running -> .16f
        dark -> .14f
        else -> .10f
    }
    val track = highlight.copy(alpha = tint)
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .background(colors.surface, shape).border(1.dp, colors.border, shape).padding(12.dp)
        .testTag("chat-summary-banner"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Spacer(Modifier.size(8.dp).background(highlight, CircleShape))
            Text(guard.title, Modifier.weight(1f).testTag("chat-summary-banner-title"),
                color = colors.title, style = MaterialTheme.typography.titleSmall)
            guard.label?.let { Text(it, Modifier.background(track, CircleShape)
                .padding(horizontal = 7.dp, vertical = 3.dp), color = if (running) colors.title else colors.secondary, style = MaterialTheme.typography.labelSmall) }
        }
        Text(guard.description, color = colors.body, style = MaterialTheme.typography.bodySmall)
        if (running) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(5.dp).testTag("chat-summary-progress"),
                color = colors.accent, trackColor = track)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SoftButton(if (guard.primary == "去核对") details else retry, Modifier.heightIn(min = 48.dp).testTag("chat-summary-retry"),
                    contentPadding = PaddingValues(horizontal = 12.dp), colors = ButtonDefaults.buttonColors(colors.accent, colors.onAccent)) {
                    Text(guard.primary)
                }
                SoftButton(if (guard.sendBlocked) models else details,
                    Modifier.heightIn(min = 48.dp).testTag(if (guard.sendBlocked) "chat-summary-model" else "chat-summary-detail"),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.buttonColors(track, colors.secondary)) {
                    Text(if (guard.sendBlocked) "检查总结模型" else "查看原因")
                }
            }
        }
    }
}

@Composable internal fun ChatSummarySendHint(guard: ChatSummaryGuard) {
    val colors = if (Paper.luminance() < .5f) blockedDark else blockedLight
    Text(if (guard.state == ChatSummaryGuard.State.Running) "暂不能发送：整理完自动恢复；你打的字不会丢。"
        else "暂不能发送：点上方「${guard.primary}」，整理完自动恢复；你打的字不会丢。",
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(colors.surface, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp).testTag("chat-summary-send-guard"),
        color = colors.body, style = MaterialTheme.typography.labelSmall)
}
