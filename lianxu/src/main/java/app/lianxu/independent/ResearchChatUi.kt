package app.lianxu.independent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun visibleResearch(rows:List<ResearchTask>,role:String):ResearchTask? {
    val latest=rows.lastOrNull{it.role==role && it.running} ?: rows.lastOrNull{it.role==role}
    val duration=when(latest?.state){"done"->1500L;"failed","tool_offline","offline"->4000L;"cancelled"->1000L;else->0L}
    val end=(latest?.updated ?: 0L)+duration
    var visible by remember(latest?.id,latest?.state,end){mutableStateOf(latest?.running==true || end>System.currentTimeMillis())}
    LaunchedEffect(latest?.id,end,latest?.state){
        if(latest?.running!=true){delay((end-System.currentTimeMillis()).coerceAtLeast(0));visible=false}
    }
    return latest?.takeIf{visible}
}
private fun label(t:ResearchTask)=when(t.state){
    "done" -> if(ResearchEvidence.decode(t.evidence).isEmpty()) "查完了" else "查好了 · "+ResearchEvidence.decode(t.evidence).size+" 条来源"
    "failed","tool_offline","offline" -> "查询未完成"
    "cancelled" -> "已取消"
    "ready" -> "查好了 · 正在整理"
    else -> "正在查资料…"
}

@Composable internal fun ResearchOverlayHost(task:ResearchTask?, vm:AppState, modifier:Modifier) {
    if(task!=null) ResearchOverlay(task,vm,modifier)
}

@Composable private fun ResearchOverlay(t:ResearchTask,vm:AppState,modifier:Modifier=Modifier) {
    var open by rememberSaveable(t.id,t.running){mutableStateOf(false)}
    Column(modifier.padding(horizontal=12.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        val shape=RoundedCornerShape(50)
        Surface(shape=shape,color=Paper,shadowElevation=3.dp,modifier=Modifier.border(.5.dp,Line,shape)){
            Row(Modifier.heightIn(min=28.dp),verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.clickable(enabled=t.running){open=!open}.testTag("research-capsule").padding(horizontal=10.dp,vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    if(t.running){
                        ResearchBusyLabel(label(t))
                    }else Text(label(t),color=Ink,style=MaterialTheme.typography.labelMedium)
                }
                if(t.running) Text("×",Modifier.clickable{vm.cancelResearch(t.id)}.semantics{contentDescription="取消查询"}
                    .padding(horizontal=10.dp,vertical=4.dp),color=Muted)
            }
        }
        AnimatedVisibility(open && t.running,enter=fadeIn(),exit=fadeOut()){
            Surface(Modifier.padding(top=6.dp).widthIn(max=320.dp).fillMaxWidth().testTag("research-process"),shape=RoundedCornerShape(18.dp),color=Paper,shadowElevation=4.dp){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text("她在做的事",style=MaterialTheme.typography.labelLarge,color=Ink)
                        Text("不影响你们聊天",style=MaterialTheme.typography.labelSmall,color=Muted)
                    }
                    Text(t.question,style=MaterialTheme.typography.bodyMedium,color=Ink,maxLines=2,overflow=TextOverflow.Ellipsis)
                    listOf("查找资料","核对来源","整理回复").forEachIndexed{index,text->
                        val step=(t.steps-1).coerceIn(0,2)
                        Text((if(index<step)"✓  " else if(index==step)"●  " else "○  ")+text,color=when{index<step->GreenText;index==step->Ink;else->Muted},style=MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider(color=Line)
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("结果会回到这段对话",Modifier.weight(1f),color=Muted,style=MaterialTheme.typography.labelSmall)
                        TextButton({vm.cancelResearch(t.id)}){Text("取消这次查询")}
                    }
                }
            }
        }
    }
}


@Composable internal fun ResearchNotice(task:ResearchTask,retry:(()->Unit)?) {
    val failed=task.failed
    val reason = when(task.state) { "offline" -> ResearchRetry.OFFLINE; "tool_offline" -> "工具暂时连不上"; else -> task.answer.ifBlank { "查询未完成" } }
    Row(Modifier.fillMaxWidth().testTag("research-notice-"+task.state),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
        Text(if(failed)reason+if(retry!=null)" · " else "" else "已取消这次查询",
            Modifier.weight(1f,fill=false),color=Muted,style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(failed && retry!=null) Text(
            "重新查",
            Modifier.testTag("research-retry").clickable(role=Role.Button,onClick=retry).minimumInteractiveComponentSize(),
            color=MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight=FontWeight.SemiBold,
            style=MaterialTheme.typography.bodySmall
        )
    }
}

@Composable internal fun ResearchBusyLabel(text:String){
    val reduced=rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor==0f
    val alpha=if(reduced) rememberUpdatedState(1f) else rememberInfiniteTransition(label="查资料").animateFloat(
        .45f,1f,infiniteRepeatable(tween(900),RepeatMode.Reverse),label="呼吸光点")
    Row(Modifier.testTag("research-busy-label"),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
        Spacer(Modifier.size(6.dp).graphicsLayer{this.alpha=alpha.value}.background(GreenText,RoundedCornerShape(50)))
        TypingLabel(Modifier,MaterialTheme.typography.labelMedium,text)
    }
}
