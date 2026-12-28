package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nekobot.app.R

@Composable
internal fun NovelCallPanel(
    call: NovelLiveCall, name: String, body: String?, style: TextStyle, rows: Int,
    modifier: Modifier, retry: () -> Unit, hangUp: () -> Unit
) {
    val listening = call.phase == LiveConversationPhase.Listening
    val failed = call.phase == LiveConversationPhase.Error
    val status = when (call.phase) {
        LiveConversationPhase.Listening -> if (call.recordingVoice) R.string.chat_recording_now else R.string.live_listening
        LiveConversationPhase.Speaking -> R.string.live_speaking
        LiveConversationPhase.Error -> R.string.live_tap_to_continue
        LiveConversationPhase.Connecting -> R.string.live_connecting
        else -> R.string.live_thinking
    }
    Column(modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (call.fromUser) stringResource(R.string.live_you) else name,
                Modifier.weight(1f, fill = false), color = if (call.fromUser) Color(0xFFA4DEF9) else novelGold,
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            HorizontalDivider(Modifier.padding(horizontal = 12.dp).weight(1f), color = novelGold.copy(alpha = .44f))
            Text(stringResource(status), color = novelPaper, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        Text(call.error ?: body ?: stringResource(if (listening) R.string.live_listening_hint else R.string.live_waiting_subtitle),
            style = style, minLines = minOf(2, rows), maxLines = rows, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally)) {
            val enabled = if (listening) call.recordingVoice else call.phase != LiveConversationPhase.Connecting
            IconButton(enabled = enabled, onClick = {
                when {
                    failed -> retry()
                    listening -> call.finishSpeaking()
                    else -> call.listen()
                }
            }, modifier = Modifier.size(54.dp).background(novelGold.copy(alpha = if (enabled) 1f else .55f), CircleShape)) {
                when {
                    failed -> Icon(Icons.Outlined.Mic, stringResource(R.string.novel_live_retry), tint = novelInk)
                    listening -> Icon(Icons.Outlined.Mic, stringResource(R.string.novel_live_finish), tint = novelInk)
                    else -> Icon(Icons.Outlined.Stop, stringResource(R.string.novel_live_interrupt), tint = novelInk)
                }
            }
            IconButton(onClick = hangUp, modifier = Modifier.size(54.dp).background(Color(0xFFC94C54), CircleShape)) {
                Icon(Icons.Outlined.CallEnd, stringResource(R.string.live_hang_up), tint = Color.White)
            }
        }
    }
}
