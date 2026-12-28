package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nekobot.app.R

@Composable
internal fun NovelComposer(
    draft: String, change: (String) -> Unit, speech: NovelSpeech, focus: FocusRequester,
    send: () -> Unit, onContinue: (() -> Unit)?, onRegenerate: (() -> Unit)?
) {
    Row(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(0xEB2B3039), RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically) {
        when {
            speech.recording -> {
                IconButton(onClick = speech::cancel) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.common_cancel), tint = novelPaper)
                }
                Text(stringResource(R.string.chat_recording_now), Modifier.weight(1f), color = novelGold)
                IconButton(onClick = speech::finish) {
                    Icon(Icons.Outlined.Stop, stringResource(R.string.chat_stop), tint = novelGold)
                }
            }
            speech.transcribing -> {
                CircularProgressIndicator(Modifier.padding(16.dp).size(16.dp), color = novelGold, strokeWidth = 2.dp)
                Text(stringResource(R.string.chat_voice_recognizing), color = novelPaper)
            }
            else -> {
                IconButton(onClick = { speech.requestMic() }) {
                    Icon(Icons.Outlined.Mic, stringResource(R.string.chat_voice_input), tint = novelPaper)
                }
                BasicTextField(draft, change, modifier = Modifier.weight(1f).focusRequester(focus).padding(vertical = 10.dp),
                    maxLines = 3, textStyle = MaterialTheme.typography.bodyLarge.copy(color = novelPaper),
                    cursorBrush = SolidColor(novelGold), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (draft.isNotBlank()) send() }),
                    decorationBox = { field ->
                        Box {
                            if (draft.isEmpty()) Text(stringResource(R.string.chat_input_placeholder),
                                color = novelPaper.copy(alpha = .64f), maxLines = 1)
                            field()
                        }
                    })
                if (draft.isBlank() && onRegenerate != null) IconButton(onClick = onRegenerate) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.novel_refresh), tint = novelPaper)
                }
                if (draft.isBlank() && onContinue != null) IconButton(onClick = onContinue) {
                    Icon(Icons.Outlined.AutoFixHigh, stringResource(R.string.rp_continue_writing), tint = novelGold)
                } else IconButton(onClick = send, enabled = draft.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Outlined.Send, stringResource(R.string.chat_send),
                        tint = novelGold.copy(alpha = if (draft.isBlank()) .45f else 1f))
                }
            }
        }
    }
}

@Composable
internal fun NovelOptions(choices: List<PlotChoice>, modifier: Modifier, select: (PlotChoice) -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.take(3).forEachIndexed { index, choice ->
            Surface(onClick = { select(choice) }, shape = RoundedCornerShape(10.dp),
                color = novelInk.copy(alpha = .84f), contentColor = novelPaper) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text((index + 1).toString(), color = novelGold, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(16.dp))
                    Text(choice.title, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
