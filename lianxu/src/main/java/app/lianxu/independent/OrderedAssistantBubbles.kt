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
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.toSize

@Composable
internal fun OrderedAssistantBubblePart(part:ReplyPart,index:Int,turn:ChatTurn,body:String,playback:ChatVoicePlayback,speech:ChatBubbleSpeech,
    store:Store,sticker:StickerSnapshot?,shape:Shape,highlight:Color,manage:()->Unit,motion:@Composable (Int)->Modifier={Modifier},visible:(Rect)->Boolean) {
    val context=LocalContext.current
    val fileFor=LocalChatVoiceFile.current
    val revision by ChatVoiceDelivery.revision.collectAsState()
    val pending by ChatVoiceDelivery.pending.collectAsState()
    val id=remember(turn.id,turn.attempt,body,index,part){if(part.voice) OrderedChatReply.audioKey(turn,body,index,part) else null}
    key(turn.id,turn.attempt,id ?: index) {
        val waiting=id!=null && id in pending
        val file=remember(id,revision,waiting,fileFor,context){id?.let{fileFor(context,it)}?.takeIf{it.isFile}}
        var bounds by remember { mutableStateOf(Rect.Zero) }
        Box(Modifier.onGloballyPositioned { bounds=Rect(it.localToWindow(Offset.Zero),it.size.toSize()) }) {
            when {
                part.sticker && sticker!=null -> StickerArt(store,sticker.hash,"表情包：${sticker.label}",
                    motion(index).size(116.dp).clip(RoundedCornerShape(12.dp)).bubbleActions(sticker.summary,"sticker",segmentIndex=index)
                        .testTag("sticker-message-${turn.assistantMessageId}"),360)
                file!=null -> Box(motion(index)){
                    ChatVoiceBubble(file,part.text,playback,manage,index,
                        anchor=turn.assistantMessageId?.let{VoiceAnchor(it,index)}) { status,reason ->
                        ObserveVoiceRow(turn,status,reason,index){ visible(bounds) }
                    }
                }
                waiting -> Unit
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

@Composable
internal fun OrderedAssistantBubbles(parts:List<ReplyPart>,turn:ChatTurn,body:String,playback:ChatVoicePlayback,speech:ChatBubbleSpeech,
    store:Store,sticker:StickerSnapshot?,shape:Shape,highlight:Color,manage:()->Unit,motion:@Composable (Int)->Modifier={Modifier},visible:(Rect)->Boolean,
    friend:Friend,width:Dp,messageId:Long) {
    parts.forEachIndexed { index, part ->
        val avatarTag=if(index==0) "reply-avatar-$messageId" else "reply-avatar-$messageId-$index"
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Start,verticalAlignment=Alignment.Top) {
            Avatar(friend,32,Modifier.testTag(avatarTag))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f,fill=false).widthIn(max=width),horizontalAlignment=Alignment.Start,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                OrderedAssistantBubblePart(part,index,turn,body,playback,speech,store,sticker,shape,highlight,manage,motion,visible)
            }
        }
    }
}
