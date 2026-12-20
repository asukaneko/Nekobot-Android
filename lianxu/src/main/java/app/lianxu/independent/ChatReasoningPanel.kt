package app.lianxu.independent

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One piece of the live thinking stream: model text, or the receipt of a tool called inside it. */
internal sealed interface ChatThinkingPart {
    data class Text(val text:String):ChatThinkingPart
    data class Tool(val item:ChatToolActivity):ChatThinkingPart
}
/** A research call shown by the top live card or merged into the finished receipt stays out of inline capsules while pending. */
internal fun ChatToolActivity.pendingResearchInlineHidden():Boolean =
    tool==ResearchRuntime.TOOL&&state!=ChatToolActivity.SUPERSEDED&&state!="failed"

/** Splits accumulated thinking at the recorded receipts. Null means "no receipt yet": one text block. */
internal fun chatThinkingParts(text:String,breaks:List<ChatThinkingBreak>,tools:List<ChatToolActivity>):List<ChatThinkingPart>? {
    if(breaks.isEmpty())return null
    val byId=tools.associateBy{it.id}
    val out=mutableListOf<ChatThinkingPart>();var start=0
    for(b in breaks.sortedBy{it.at}){
        // A superseded pill is not shown, so it does not split the thinking either.
        if(byId[b.toolId]?.state==ChatToolActivity.SUPERSEDED)continue
        val at=b.at.coerceIn(start,text.length)
        if(at>start)out+=ChatThinkingPart.Text(text.substring(start,at))
        byId[b.toolId]?.let{out+=ChatThinkingPart.Tool(it)}
        start=at
    }
    if(start<text.length)out+=ChatThinkingPart.Text(text.substring(start))
    return out.takeIf{parts->parts.any{it is ChatThinkingPart.Tool}}
}

/** Plain message thinking without tool receipts: one independent timeline entry. */
@Composable internal fun ChatReasoningPanel(owner:String,text:String,inProgress:Boolean,modifier:Modifier=Modifier,defaultExpanded:Boolean=false){
    if(text.isBlank())return
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
        ChatThinkingCard(owner,text,inProgress,Modifier.fillMaxWidth(),defaultExpanded)
    }
}

@Composable internal fun ChatReasoningPanel(owner:String,textProvider:()->String,hasReasoning:Boolean,inProgress:Boolean,modifier:Modifier=Modifier,defaultExpanded:Boolean=false){
    if(!hasReasoning)return
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
        ChatThinkingCard(owner,textProvider,hasReasoning,inProgress,Modifier.fillMaxWidth(),defaultExpanded)
    }
}

internal fun chatThinkingInterleaved(hasReasoning:Boolean,breaks:List<ChatThinkingBreak>,tools:List<ChatToolActivity>):Boolean{
    if(!hasReasoning||breaks.isEmpty())return false
    val byId=tools.associateBy{it.id}
    return breaks.any{breakItem->byId[breakItem.toolId]?.state!=ChatToolActivity.SUPERSEDED}
}

/**
 * One entry per real text segment or tool receipt, in its recorded order. When the model returns
 * no text after a call, no second thinking entry is invented.
 */
@Composable internal fun ChatThinkingStream(owner:String,text:String,inProgress:Boolean,breaks:List<ChatThinkingBreak>,tools:List<ChatToolActivity>,modifier:Modifier=Modifier,loadMemory:(suspend(String)->StoredMemory?)?=null,loadRecall:(suspend(List<ChatToolActivity>)->List<RecallContentPart>)?=null){
    val parts=chatThinkingParts(text,breaks,tools)
    if(parts==null){ChatReasoningPanel(owner,text,inProgress,modifier);return}
    val visible=parts.filter{it !is ChatThinkingPart.Text||it.text.isNotBlank()}
    var textIndex=0
    Column(modifier.testTag("thinking-stream-$owner")){
        visible.forEachIndexed{index,part->
            when(part){
                is ChatThinkingPart.Text->if(part.text.isNotBlank()){
                    ChatThinkingCard("$owner-$textIndex",part.text,inProgress&&index==visible.lastIndex,defaultExpanded=inProgress,first=index==0,last=index==visible.lastIndex)
                    textIndex++
                }
                is ChatThinkingPart.Tool->ChatToolReceipt(part.item,loadMemory=loadMemory,loadRecall=loadRecall,first=index==0,last=index==visible.lastIndex)
            }
        }
    }
}

@Composable internal fun ChatThinkingStream(owner:String,textProvider:()->String,hasReasoning:Boolean,inProgress:Boolean,breaks:List<ChatThinkingBreak>,tools:List<ChatToolActivity>,modifier:Modifier=Modifier,loadRecall:(suspend(List<ChatToolActivity>)->List<RecallContentPart>)?=null){
    if(!hasReasoning)return
    val text=textProvider()
    if(text.isBlank())return
    ChatThinkingStream(owner,text,inProgress,breaks,tools,modifier,loadMemory=null,loadRecall=loadRecall)
}

/** One collapsible piece of native model text. Never creates a message, a memory or a source. */
@Composable private fun ChatThinkingCard(owner:String,text:String,inProgress:Boolean,modifier:Modifier=Modifier,defaultExpanded:Boolean=false,first:Boolean=true,last:Boolean=true){
    if(text.isBlank())return
    ChatThinkingCardBody(owner,text,inProgress,modifier,defaultExpanded,first,last)
}

@Composable private fun ChatThinkingCard(owner:String,textProvider:()->String,hasText:Boolean,inProgress:Boolean,modifier:Modifier=Modifier,defaultExpanded:Boolean=false,first:Boolean=true,last:Boolean=true){
    if(!hasText)return
    val text=textProvider()
    if(text.isBlank())return
    ChatThinkingCardBody(owner,text,inProgress,modifier,defaultExpanded,first,last)
}

@Composable private fun ChatThinkingCardBody(owner:String,text:String,inProgress:Boolean,modifier:Modifier,defaultExpanded:Boolean,first:Boolean,last:Boolean){
    val initiallyExpanded = inProgress || defaultExpanded
    var expanded by rememberSaveable(owner, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val reduced = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val breath = if (inProgress && !reduced) {
        rememberInfiniteTransition(label = "思考文字呼吸").animateFloat(
            0.55f, 0.90f,
            infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "思考透明度"
        )
    } else null
    val headerColor = when {
        !inProgress -> Muted.copy(alpha = 0.76f)
        reduced -> Muted.copy(alpha = 0.78f)
        else -> Muted.copy(alpha = breath?.value ?: 0.78f)
    }
    val lineColor = Muted.copy(alpha = if (Paper.luminance() < .5f) 0.30f else 0.24f)
    val bodyColor = Muted.copy(alpha = 0.86f)
    val kind = if (inProgress) TimelineMarkerKind.THINKING_LIVE else TimelineMarkerKind.THINKING_IDLE
    ChatTimelineNode("thinking-$owner",kind,modifier,first,last){
    Column(Modifier.testTag("thinking-card-$owner"),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth().clickable(role=Role.Button){expanded=!expanded}.testTag("thinking-toggle-$owner")
            .semantics{contentDescription=if(expanded)"收起思考过程"else"展开思考过程";stateDescription=if(expanded)"已展开"else"已收起"}
            .heightIn(min=24.dp).padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
            Text("思考内容",style=MaterialTheme.typography.labelSmall.copy(fontSize=12.sp,lineHeight=16.sp),color=headerColor)
            ThinkingChevron(expanded, headerColor)
        }
        TimelineReveal(expanded){
            val scroll = rememberScrollState()
            val edge = ChatPageBackground
            Box(Modifier.fillMaxWidth().heightIn(max=320.dp).testTag("thinking-scroll-$owner")
                .drawBehind{
                    drawLine(lineColor,Offset(1.dp.toPx(),2.dp.toPx()),Offset(1.dp.toPx(),size.height-2.dp.toPx()),
                        strokeWidth=1.5.dp.toPx(),cap=StrokeCap.Round)
                }
                .padding(start=10.dp,top=2.dp,bottom=2.dp,end=4.dp)) {
                val textModifier=Modifier.fillMaxWidth().verticalScroll(scroll).testTag("thinking-text-$owner")
                if(inProgress){
                    Text(text, textModifier, style=MaterialTheme.typography.bodySmall.copy(lineHeight=19.sp), color=bodyColor)
                }else{
                    SelectionContainer {
                        Text(text, textModifier, style=MaterialTheme.typography.bodySmall.copy(lineHeight=19.sp), color=bodyColor)
                    }
                }
                if (scroll.canScrollBackward) Spacer(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(18.dp)
                    .background(Brush.verticalGradient(listOf(edge, edge.copy(alpha=0f)))))
                if (scroll.canScrollForward) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(18.dp)
                    .background(Brush.verticalGradient(listOf(edge.copy(alpha=0f), edge))))
            }
        }
    }
    }
}

/** [visible]: how many reply bubbles have been let out so far; the rest wait their turn (she is still typing). */
@Composable internal fun ChatReplyDraft(preview:ChatReplyPreview?,turn:ChatTurn,friend:Friend,modifier:Modifier=Modifier,bubbleWidth:androidx.compose.ui.unit.Dp=320.dp,visible:Int=Int.MAX_VALUE,viewport:androidx.compose.ui.geometry.Rect=androidx.compose.ui.geometry.Rect.Zero,loadRecall:(suspend(List<ChatToolActivity>)->List<RecallContentPart>)?=null,entrance:ChatBubbleEntranceTracker?=null,store:Store?=null,onShown:(Int,Boolean)->Unit={_,_->},reasoningProvider:()->String={preview?.reasoning.orEmpty()}){
    ChatReplyDraft(preview?.meta(),turn,friend,modifier,bubbleWidth,visible,viewport,loadRecall,entrance,store,onShown,reasoningProvider)
}

@Composable internal fun ChatReplyDraft(preview:ChatReplyPreviewMeta?,turn:ChatTurn,friend:Friend,modifier:Modifier=Modifier,bubbleWidth:androidx.compose.ui.unit.Dp=320.dp,visible:Int=Int.MAX_VALUE,viewport:androidx.compose.ui.geometry.Rect=androidx.compose.ui.geometry.Rect.Zero,loadRecall:(suspend(List<ChatToolActivity>)->List<RecallContentPart>)?=null,entrance:ChatBubbleEntranceTracker?=null,store:Store?=null,onShown:(Int,Boolean)->Unit={_,_->},reasoningProvider:()->String={""}){
    // Never display an old attempt after retry, cancellation, or a role/page switch.
    val current=preview?.takeIf{turn.state==TurnState.PENDING&&it.turnId==turn.id&&it.attempt==turn.attempt}
    val owner="${turn.id}-${turn.attempt}"
    val tools=current?.tools
    val rawItems=tools?:turn.toolActivities
    // Active-turn recall/write/appointment receipts moved to the single top slot stay out of the body stream;
    // a pending research call is already represented by its live card, so its inline pill and break also stay out.
    val hosted=if(turn.state==TurnState.PENDING)topSlotToolActivities(turn.toolActivities+rawItems)else emptyList()
    val hostedIds=hosted.mapTo(hashSetOf()){it.id}
    val hiddenResearch=if(turn.state==TurnState.PENDING)(rawItems+turn.toolActivities).distinctBy{it.id}.filter{it.pendingResearchInlineHidden()}else emptyList()
    val hiddenResearchIds=hiddenResearch.mapTo(hashSetOf()){it.id}
    val items=rawItems.filter{it.id !in hostedIds && it.id !in hiddenResearchIds}
    val beforeOnly=(rawItems+hosted+hiddenResearch).distinctBy{it.id}
        .filter{(it.id in hostedIds || it.id in hiddenResearchIds)&&it.before.isNotBlank()}
    val breaks=current?.thinkingBreaks.orEmpty().filter{it.toolId !in hostedIds && it.toolId !in hiddenResearchIds}
    // Once there is thinking to cut into, receipts move out of the card and into the chat flow.
    val interleaved=current?.let{chatThinkingInterleaved(it.hasReasoning,breaks,items)}==true
    val shown=current?.bubbles?.take(visible).orEmpty()
    val hasUpper=items.isNotEmpty()||beforeOnly.isNotEmpty()||current?.hasReasoning==true
    val statusText=when(current?.phase){
        ChatReplyPhase.REPLYING->"正在回复…"
        ChatReplyPhase.THINKING->"正在接收回复…"
        else->"正在请求回复…"
    }
    @Composable fun Upper(mod:Modifier){
        current?.let{
            if(it.hasReasoning){
                if(interleaved)ChatThinkingStream(owner,reasoningProvider,true,it.phase!=ChatReplyPhase.REPLYING,breaks,items,mod,loadRecall=loadRecall)
                else ChatReasoningPanel(owner,reasoningProvider,true,it.phase!=ChatReplyPhase.REPLYING,mod)
            }
        }
        ChatToolActivities(items,mod,capsules=!interleaved,loadRecall=loadRecall)
        ChatToolActivities(beforeOnly,mod,capsules=false,loadRecall=loadRecall)
    }
    Column(modifier.testTag("reply-preview-$owner"),verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(shown.isEmpty()){
            // 等待/思考中：头像占据顶部左侧，状态列与现有一致。
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Start,verticalAlignment=Alignment.Top){
                Avatar(friend,32)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f,fill=false).widthIn(max=bubbleWidth),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Upper(Modifier.widthIn(max=bubbleWidth))
                    Text(statusText,Modifier.testTag("turn-state-${turn.id}"),style=MaterialTheme.typography.bodySmall,color=Muted)
                }
            }
        }else{
            // 已冒出气泡：思考/工具/状态左缩进 40dp 与气泡左边对齐；每条预览气泡各自带角色头像。
            if(hasUpper){
                Row(Modifier.fillMaxWidth().padding(start=40.dp),horizontalArrangement=Arrangement.Start,verticalAlignment=Alignment.Top){
                    Column(Modifier.widthIn(max=bubbleWidth),verticalArrangement=Arrangement.spacedBy(4.dp)){ Upper(Modifier.widthIn(max=bubbleWidth)) }
                }
            }
            val sticker=current?.sticker
            val stickerIndex=current?.stickerIndex
            Column(Modifier.testTag("reply-draft-$owner").semantics(mergeDescendants=true){text=androidx.compose.ui.text.AnnotatedString(shown.joinToString("\n\n"))},verticalArrangement=Arrangement.spacedBy(12.dp)){
                shown.forEachIndexed{index,segment->
                    val avatarTag=if(index==0)"reply-avatar-draft-$owner" else "reply-avatar-draft-$owner-$index"
                    val bubble=Modifier.testTag("bubble-draft-$owner-$index").onGloballyPositioned{
                        val bounds=androidx.compose.ui.geometry.Rect(it.localToWindow(androidx.compose.ui.geometry.Offset.Zero),androidx.compose.ui.geometry.Size(it.size.width.toFloat(),it.size.height.toFloat()))
                        val overlap=viewport!=androidx.compose.ui.geometry.Rect.Zero&&bounds.overlaps(viewport)
                        if(overlap)onShown(index+1,sticker!=null)
                    }.then(Modifier.bubbleEntrance(owner,index,draft=true) { entrance?.draft(owner,index)==true && index>=(current?.visible ?: 0) })
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Start,verticalAlignment=Alignment.Top){
                        Avatar(friend,32,Modifier.testTag(avatarTag))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f,fill=false).widthIn(max=bubbleWidth),horizontalAlignment=Alignment.Start){
                            if(index==stickerIndex && sticker!=null && store!=null) {
                                StickerArt(store,sticker.hash,"表情包：${sticker.label}",bubble.size(116.dp).clip(RoundedCornerShape(12.dp)),360)
                            } else Surface(modifier=bubble,shape=RoundedCornerShape(topStart=6.dp,topEnd=18.dp,bottomStart=18.dp,bottomEnd=18.dp),color=ChatRoleBubble){
                                Text(segment,Modifier.padding(UiSpace.bubble).clearAndSetSemantics{},style=MaterialTheme.typography.bodyLarge,color=ChatRoleText)
                            }
                        }
                    }
                }
            }
            Text(statusText,Modifier.padding(start=40.dp).testTag("turn-state-${turn.id}"),style=MaterialTheme.typography.bodySmall,color=Muted)
        }
    }
}

/** One independently expandable tool event; stored states and content are unchanged. */
@Composable internal fun ChatToolReceipt(item:ChatToolActivity,modifier:Modifier=Modifier,loadMemory:(suspend(String)->StoredMemory?)?=null,loadRecall:(suspend(List<ChatToolActivity>)->List<RecallContentPart>)?=null,first:Boolean=true,last:Boolean=true){
    if(item.state==ChatToolActivity.SUPERSEDED)return
    if(item.tool in ChatToolActivity.RECALL_TOOLS){
        ChatRecallReceipt(RecallReceiptGroup(listOf(item)),modifier,loadRecall,first,last)
        return
    }
    val kind = when (item.state) {
        "running", "staged" -> TimelineMarkerKind.TOOL_LIVE
        "failed" -> TimelineMarkerKind.TOOL_FAILURE
        "success" -> if (item.tool == "agent_memory_update" && !item.canOpenMemory) TimelineMarkerKind.TOOL_NEUTRAL else TimelineMarkerKind.TOOL_SUCCESS
        else -> TimelineMarkerKind.TOOL_NEUTRAL
    }
    ChatTimelineNode("tool-${item.id}",kind,modifier,first,last){
    val canOpen=item.canOpenMemory&&loadMemory!=null
    val reveal=chatCapsuleReveal(toolCapsuleKey(item,LocalChatCapsuleOwner.current),item.state !in setOf("running","staged"))
    var expanded by remember(item.id,item.attempt){mutableStateOf(false)}
    var peek by remember(item.id){mutableStateOf<ChatMemoryPeek?>(null)}
    LaunchedEffect(expanded,item.memoryId,canOpen){
        if(!expanded||!canOpen)return@LaunchedEffect
        val id=item.memoryId?:return@LaunchedEffect
        peek=ChatMemoryPeek.Loading
        peek=try{memoryPeekOf(loadMemory?.invoke(id))}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){ChatMemoryPeek.Unreadable}
    }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        val memoryWrite=item.tool=="agent_memory_update"
        val resultColor=if(kind==TimelineMarkerKind.TOOL_LIVE) Muted else kind.tone()
        Box(Modifier.testTag("tool-result-${item.id}")){
        TimelineToolCapsule(item.tool, expanded, resultColor, Modifier.testTag("tool-receipt-toggle-${item.id}")
            .semantics{contentDescription=if(canOpen){if(expanded)"收起这条记忆"else"查看这条记忆"}else{if(expanded)"收起工具详情"else"查看工具详情"};stateDescription=if(expanded)"已展开"else"已收起"},
            toggle={if(!expanded)peek=null;expanded=!expanded}){
            ChatCapsuleLabel(item.label(),reveal,MaterialTheme.typography.labelSmall.copy(fontSize=13.sp,lineHeight=18.sp),resultColor,Modifier.weight(1f,fill=false),loading=if(memoryWrite)"正在记住"else"正在处理…")
        }
        }
        if(item.state in setOf("running","staged")&&item.detail.isNotBlank())Text(item.detail,style=MaterialTheme.typography.bodySmall,color=Muted)
        TimelineReveal(expanded){
            if(item.state !in setOf("running","staged")&&item.detail.isNotBlank())Text(item.detail,Modifier.heightIn(max=220.dp).verticalScroll(rememberScrollState()),style=MaterialTheme.typography.bodySmall,color=Muted)
            if(canOpen)Surface(Modifier.widthIn(max=280.dp).testTag("memory-peek-${item.id}"),shape=RoundedCornerShape(14.dp),color=Paper,border=BorderStroke(.5.dp,Line)){
                Column(Modifier.heightIn(max=220.dp).verticalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    memoryPeekHeader(peek)?.let{Text(it,style=MaterialTheme.typography.labelSmall,color=Muted)}
                    when(val shown=peek){
                        null,ChatMemoryPeek.Loading->Text("正在读取…",style=MaterialTheme.typography.bodySmall,color=Muted)
                        ChatMemoryPeek.Deleted->Text("这条记忆已删除",style=MaterialTheme.typography.bodyMedium,color=Muted)
                        ChatMemoryPeek.Unreadable->Text("暂时读不到这条记忆",style=MaterialTheme.typography.bodyMedium,color=Muted)
                        is ChatMemoryPeek.Saved->Text(shown.text,style=MaterialTheme.typography.bodyMedium,color=Ink)
                    }
                }
            }else if(item.detail.isBlank())Text(if(item.state in setOf("running","staged"))"正在处理…"else"暂无可查看的详情",style=MaterialTheme.typography.bodySmall,color=Muted)
        }
    }
    }
}

/** What one receipt's stored row looks like right now. Read from the database, never from tool arguments. */
internal sealed interface ChatMemoryPeek {
    data object Loading:ChatMemoryPeek
    data class Saved(val text:String):ChatMemoryPeek
    data object Deleted:ChatMemoryPeek
    data object Unreadable:ChatMemoryPeek
}
/** 已删的只显示「这条记忆已删除」，不带「已保存」抬头（11-09 定的规则）。 */
internal fun memoryPeekHeader(peek:ChatMemoryPeek?):String? = if(peek==ChatMemoryPeek.Deleted) null else "已保存"
/** A missing row is honestly "deleted"; the card never falls back to the tool arguments or the reply. */
internal fun memoryPeekOf(saved:StoredMemory?):ChatMemoryPeek = when{
    saved==null||saved.userDeleted->ChatMemoryPeek.Deleted
    saved.text.isBlank()->ChatMemoryPeek.Unreadable
    else->ChatMemoryPeek.Saved(saved.text)
}

@Composable internal fun ChatToolActivities(items:List<ChatToolActivity>,modifier:Modifier=Modifier,capsules:Boolean=true,loadMemory:(suspend(String)->StoredMemory?)?=null,loadRecall:(suspend(List<ChatToolActivity>)->List<RecallContentPart>)?=null,completedReply:Boolean=false){
    if(items.isEmpty())return
    Column(modifier){
        items.forEachIndexed{index,item->
            if(item.before.isNotBlank())Surface(shape=RoundedCornerShape(topStart=6.dp,topEnd=18.dp,bottomStart=18.dp,bottomEnd=18.dp),color=ChatRoleBubble){
                Text(item.before,Modifier.padding(UiSpace.bubble).testTag("tool-before-${item.id}"),style=MaterialTheme.typography.bodyLarge,color=ChatRoleText)
            }
            if(capsules && !(completedReply && item.belowReply()))ChatToolReceipt(item,loadMemory=loadMemory,loadRecall=loadRecall,first=index==0,last=index==items.lastIndex)
        }
    }
}

@Composable private fun TimelineReveal(expanded:Boolean,content:@Composable ColumnScope.()->Unit){
    androidx.compose.animation.AnimatedVisibility(expanded,
        enter=androidx.compose.animation.expandVertically(expandFrom=Alignment.Top)+androidx.compose.animation.fadeIn(),
        exit=androidx.compose.animation.shrinkVertically(shrinkTowards=Alignment.Top)+androidx.compose.animation.fadeOut()){
        Column(content=content)
    }
}
