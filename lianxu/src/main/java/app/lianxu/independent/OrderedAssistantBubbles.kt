package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.toSize

@Composable
private fun ReplyPartRow(friend:Friend?,tag:String,content:@Composable ()->Unit) {
    if(friend==null) content() else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Avatar(friend,32,Modifier.testTag(tag))
        Column { content() }
    }
}

@Composable
internal fun OrderedAssistantBubbles(parts:List<ReplyPart>,turn:ChatTurn,body:String,playback:ChatVoicePlayback,speech:ChatBubbleSpeech,
    store:Store,friend:Friend,sticker:StickerSnapshot?,shape:Shape,highlight:Color,manage:()->Unit,motion:@Composable (Int)->Modifier={Modifier},visible:(Rect)->Boolean) {
    val context=LocalContext.current
    val fileFor=LocalChatVoiceFile.current
    val revision by ChatVoiceDelivery.revision.collectAsState()
    val pending by ChatVoiceDelivery.pending.collectAsState()
    parts.forEachIndexed { index, part ->
        key(turn.id,turn.attempt,index) {
            val id=remember(body,part.voice){if(part.voice) OrderedChatReply.audioKey(turn,body,index) else null}
            val file=remember(id,revision,fileFor,context){id?.let{fileFor(context,it)}?.takeIf{it.isFile}}
            var bounds by remember { mutableStateOf(Rect.Zero) }
            ReplyPartRow(friend.takeIf { sticker!=null },"reply-avatar-${turn.assistantMessageId}-$index") {
                Box(Modifier.onGloballyPositioned { bounds=Rect(it.localToWindow(Offset.Zero),it.size.toSize()) }) {
                    when {
                        part.sticker && sticker!=null -> StickerArt(store,sticker.hash,"表情包：${sticker.label}",
                            motion(index).size(116.dp).clip(RoundedCornerShape(12.dp)).bubbleActions(sticker.summary,"sticker",segmentIndex=index)
                                .testTag("sticker-message-${turn.assistantMessageId}"),360)
                        file!=null -> ChatVoiceBubble(file,part.text,playback,manage) { status,reason ->
                            ObserveVoiceRow(turn,status,reason,index){ visible(bounds) }
                        }
                        id!=null && id in pending -> Text("正在合成语音…",style=MaterialTheme.typography.bodySmall,color=Muted)
                        else -> {
                            if(part.voice && ChatVoiceDiagnostics.known(turn,index))
                                ObserveVoiceRow(turn,VoiceStatus.TEXT_RENDERED,null,index){ visible(bounds) }
                            Text(part.text,motion(index).testTag("reply-part-$index").clip(shape).background(ChatRoleBubble)
                                .background(highlight).bubbleActions(part.text,segmentIndex=index,fallback=manage).padding(UiSpace.bubble),
                                style=MaterialTheme.typography.bodyLarge,color=ChatRoleText)
                        }
                    }
                }
                if(!part.sticker) BubbleSpeechPill(speech,"${turn.assistantMessageId}:$index")
            }
        }
    }
}
