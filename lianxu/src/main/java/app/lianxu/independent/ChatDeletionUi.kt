package app.lianxu.independent

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal val ChatDeleteInk:Color @Composable get() =
    if(Paper.luminance()<.5f)Color(0xFFE2867B) else Color(0xFFB04439)

@Composable internal fun ChatSelectionBar(count:Int,cancel:()->Unit){
    Box(Modifier.fillMaxWidth().heightIn(min=68.dp).background(ChatBarBackground).padding(horizontal=12.dp),
        contentAlignment=Alignment.Center){
        SoftTextButton(cancel,Modifier.align(Alignment.CenterStart).testTag("chat-selection-cancel")){Text("取消",color=GreenText)}
        Text("已选 $count 条",Modifier.testTag("chat-selection-count"),color=Ink,style=MaterialTheme.typography.titleMedium)
    }
    HorizontalDivider(thickness=.5.dp,color=Line)
}

@Composable internal fun ChatSelectionActions(count:Int,busy:Boolean,delete:()->Unit){
    Surface(color=ChatBarBackground){
        Column {
            HorizontalDivider(thickness=.5.dp,color=Line)
            // One full-width warm-red pill: no trailing hint copy, everything the bar needs is the action.
            Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp)){
                val red=ChatDeleteInk
                val enabled=count>0&&!busy
                SoftButton(delete,Modifier.fillMaxWidth().heightIn(min=42.dp).testTag("chat-delete-selected"),enabled=enabled,
                    shape=RoundedCornerShape(50),
                    contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=red.copy(alpha=.11f),contentColor=red,
                        disabledContainerColor=Line.copy(alpha=.35f),disabledContentColor=Muted)){
                    MenuIcon("delete",if(enabled)red else Muted)
                    Spacer(Modifier.width(6.dp))
                    Text("删除所选 ($count)",fontWeight=FontWeight.Medium)
                }
            }
        }
    }
}

/** The top hit area owns the entire row in selection mode, including attachment controls. */
@Composable internal fun ChatSelectableItem(tag:String,description:String,selected:Boolean,toggle:()->Unit,content:@Composable ()->Unit){
    val shape=RoundedCornerShape(15.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(if(selected)GreenText.copy(alpha=.08f) else Color.Transparent)){
        Row(Modifier.fillMaxWidth().clearAndSetSemantics{}.padding(start=6.dp,end=6.dp,top=4.dp,bottom=4.dp),
            verticalAlignment=Alignment.CenterVertically){
            val ink=GreenText
            Box(Modifier.size(22.dp).background(if(selected)ink else Paper,CircleShape)
                .border(1.dp,if(selected)ink else Muted.copy(alpha=.55f),CircleShape),contentAlignment=Alignment.Center){
                if(selected)Canvas(Modifier.size(13.dp)){
                    val elbow=Offset(size.width*.40f,size.height*.73f)
                    drawLine(Color.White,Offset(size.width*.16f,size.height*.50f),elbow,1.6.dp.toPx(),StrokeCap.Round)
                    drawLine(Color.White,elbow,Offset(size.width*.87f,size.height*.22f),1.6.dp.toPx(),StrokeCap.Round)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)){content()}
        }
        Box(Modifier.matchParentSize().toggleable(selected,role=Role.Checkbox){toggle()}
            .testTag(tag).semantics{contentDescription=description})
    }
}

@Composable internal fun ChatSelectableMessage(message:Message,selected:Boolean?,toggle:()->Unit,content:@Composable ()->Unit){
    if(selected==null){content();return}
    ChatSelectableItem("chat-select-${message.id}",message.searchText,selected,toggle,content)
}

@Composable internal fun ChatDeleteDialog(plan:ChatDeletion,batch:Boolean,busy:Boolean,dismiss:()->Unit,confirm:(Boolean)->Unit){
    var deleteMemories by remember(plan.stamp){mutableStateOf(true)}
    val deletable=plan.memories.count{!it.manual&&!it.locked}
    val title=when {
        !batch -> if(plan.hasBubbleEdits) "删除这条气泡？" else "删除这条消息？"
        plan.hasBubbleEdits && plan.hasWholeDeletes -> "删除所选 ${plan.selectedCount} 条内容？"
        plan.hasBubbleEdits -> "删除所选 ${plan.selectedCount} 条气泡？"
        else -> "删除所选 ${plan.selectedCount} 条消息？"
    }
    androidx.compose.ui.window.Dialog(onDismissRequest={if(!busy)dismiss()},
        properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        // Tight warm-paper card instead of the default Material dialog: one compact title, one
        // optional memory block and two even pills, with no 24sp heading or button-strip padding.
        // widthIn must come before fillMaxWidth, or fillMaxWidth pins the window width and the cap is ignored.
        // The outer padding keeps the card off the screen edge on very narrow windows (split screen).
        Surface(Modifier.padding(horizontal=20.dp,vertical=16.dp).widthIn(max=296.dp).fillMaxWidth()
            .testTag("chat-delete-dialog"),
            shape=RoundedCornerShape(22.dp),color=Paper,
            border=androidx.compose.foundation.BorderStroke(1.dp,Line),shadowElevation=6.dp){
            Column(Modifier.padding(start=20.dp,end=20.dp,top=20.dp,bottom=16.dp)){
                // Only the heading and the memory block scroll; the button row below never gets
                // squeezed out on short windows, split screen or very large font scales.
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){
                    Text(title,Modifier.fillMaxWidth(),style=MaterialTheme.typography.titleSmall,
                        fontWeight=FontWeight.SemiBold,color=Ink,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    if(plan.memories.isEmpty()){
                        Spacer(Modifier.height(8.dp))
                        Text("删除后无法恢复。",Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodySmall,
                            color=Muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    }else{
                        Spacer(Modifier.height(10.dp))
                        Text("以下记忆来自这些消息：",style=MaterialTheme.typography.bodySmall,color=Muted)
                        Spacer(Modifier.height(8.dp))
                        val cardShape=RoundedCornerShape(14.dp)
                        Column(Modifier.fillMaxWidth().heightIn(max=156.dp).clip(cardShape).background(Chrome)
                            .border(.5.dp,Line,cardShape).verticalScroll(rememberScrollState()).padding(12.dp),
                            verticalArrangement=Arrangement.spacedBy(8.dp)){
                            plan.memories.forEach { memory ->
                                Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                    Text("•",color=Muted)
                                    Column {
                                        Text(memory.text,color=Ink,style=MaterialTheme.typography.bodyMedium)
                                        if(memory.manual||memory.locked)Text(
                                            if(memory.manual&&memory.locked)"人工锁定 · 保留" else if(memory.locked)"锁定 · 保留" else "人工 · 保留",
                                            color=Muted,style=MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        if(deletable>0)Row(Modifier.fillMaxWidth().heightIn(min=42.dp)
                            .toggleable(deleteMemories,enabled=!busy,role=Role.Checkbox){deleteMemories=it}
                            .testTag("chat-delete-memory-option"),verticalAlignment=Alignment.CenterVertically){
                            Checkbox(deleteMemories,onCheckedChange=null,enabled=!busy)
                            Spacer(Modifier.width(9.dp))
                            Text("同时删除这 $deletable 条相关记忆",color=Ink,style=MaterialTheme.typography.bodyMedium)
                        }else Text("人工或锁定的记忆会保留，并留待核对。",color=Muted,style=MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Surface(onClick=dismiss,enabled=!busy,
                        modifier=Modifier.weight(1f).heightIn(min=42.dp).testTag("chat-delete-cancel")
                            .semantics{role=Role.Button},
                        shape=RoundedCornerShape(50),color=Chrome,contentColor=Ink){
                        Box(Modifier.padding(vertical=10.dp),contentAlignment=Alignment.Center){
                            Text("取消",style=MaterialTheme.typography.bodyMedium,color=Ink)
                        }
                    }
                    Surface(onClick={confirm(deletable>0&&deleteMemories)},enabled=!busy,
                        modifier=Modifier.weight(1f).heightIn(min=42.dp).testTag("chat-delete-confirm")
                            .semantics{role=Role.Button},
                        shape=RoundedCornerShape(50),color=ChatDeleteInk.copy(alpha=.12f),contentColor=ChatDeleteInk){
                        Box(Modifier.padding(vertical=10.dp),contentAlignment=Alignment.Center){
                            Text("删除",style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium,color=ChatDeleteInk)
                        }
                    }
                }
            }
        }
    }
}
