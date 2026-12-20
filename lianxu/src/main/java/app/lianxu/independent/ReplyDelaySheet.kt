package app.lianxu.independent

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ReplyDelaySheet(current:Int, dismiss:()->Unit, save:suspend(Int)->Unit) {
    var raw by rememberSaveable { mutableStateOf(current.toString()) }
    var help by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var direction by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val seconds=ReplyDelay.parse(raw)
    val scope=rememberCoroutineScope()
    val reduced=scope.coroutineContext[MotionDurationScale]?.scaleFactor==0f || !android.animation.ValueAnimator.areAnimatorsEnabled()
    val haptic=LocalHapticFeedback.current
    fun adjust(value:Int) {
        direction=value.compareTo(seconds?:current)
        raw=value.toString()
        if(direction!=0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    ModalBottomSheet(onDismissRequest=dismiss,containerColor=Paper,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start=22.dp,end=22.dp,bottom=20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("回复延迟",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,color=Ink)
                Box(Modifier.size(44.dp).clip(CircleShape).combinedClickable(
                    onClick={help=!help},onLongClick={help=true}).testTag("delay-info")
                    .semantics { contentDescription="回复延迟说明"; role=Role.Button },contentAlignment=Alignment.Center) {
                    Box(Modifier.size(22.dp).border(1.dp,Muted,CircleShape),contentAlignment=Alignment.Center) {
                        Text("i",style=MaterialTheme.typography.labelMedium,color=Muted)
                    }
                    if(help)DelayExplanation { help=false }
                }
                Spacer(Modifier.weight(1f))
                SoftIconButton(onClick=dismiss,modifier=Modifier.semantics { contentDescription="关闭" }) {
                    Box(Modifier.size(30.dp).background(Chrome,CircleShape),contentAlignment=Alignment.Center){Text("×",color=Muted,fontSize=20.sp)}
                }
            }
            Text("发送后稍等片刻再回复，输入中自动暂停。",style=MaterialTheme.typography.bodyMedium,color=Muted)
            Row(Modifier.fillMaxWidth().background(Chrome,RoundedCornerShape(16.dp)).padding(horizontal=10.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end=4.dp)){
                    Text("等待时长",color=Ink,style=MaterialTheme.typography.titleSmall)
                    Text(when(seconds){null->"可设置 0–30 秒";0->"发完立刻开始回复";in 1..2->"适合日常连发";in 3..5->"方便补充下一句";else->"留足时间写长句"},
                        color=Muted,style=MaterialTheme.typography.bodySmall)
                }
                DelayStep("−",seconds!=0,reduced) { adjust(((seconds?:current)-1).coerceAtLeast(0)) }
                Row(Modifier.widthIn(min=55.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                    BasicTextField(raw,{direction=0;raw=it},Modifier.onFocusChanged{focused=it.isFocused}.width(34.dp).testTag("delay-input")
                        .semantics { contentDescription="延迟秒数" },singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
                        textStyle=MaterialTheme.typography.titleMedium.copy(color=Ink,textAlign=TextAlign.Center),
                        cursorBrush=SolidColor(GreenText),decorationBox={field->
                            Box(contentAlignment=Alignment.Center) {
                                Box(Modifier.alpha(if(focused || reduced)1f else 0f)){field()}
                                if(!focused && !reduced) AnimatedContent(raw,modifier=Modifier.clearAndSetSemantics{},label="等待秒数",
                                    transitionSpec={
                                        if(direction==0) EnterTransition.None togetherWith ExitTransition.None
                                        else (slideInVertically(spring(dampingRatio=.79f,stiffness=460f)){it*direction/2}+fadeIn()) togetherWith
                                            (slideOutVertically{ -it*direction/2 }+fadeOut())
                                    }) { Text(it,style=MaterialTheme.typography.titleMedium,color=Ink) }
                            }
                        })
                    Text("秒",color=Muted,style=MaterialTheme.typography.bodySmall)
                }
                DelayStep("+",seconds!=30,reduced) { adjust(((seconds?:current)+1).coerceAtMost(30)) }
            }
            if(seconds==null)Text("请输入 0 到 30 之间的整数秒",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            val options=remember { listOf(0,1,2,3,5) }
            val selected=options.indexOf(seconds)
            var lastIndex by remember { mutableIntStateOf(selected.coerceAtLeast(0)) }
            SideEffect { if(selected>=0) lastIndex=selected }
            BoxWithConstraints(Modifier.fillMaxWidth().background(Chrome,CircleShape).padding(4.dp)) {
                val cell=maxWidth/options.size
                val target=cell*(if(selected>=0)selected else lastIndex)
                val targetAlpha=if(selected>=0)1f else 0f
                val x=if(reduced) target else animateDpAsState(target,spring(.77f,420f),label="档位滑动").value
                val opacity=if(reduced) targetAlpha else animateFloatAsState(targetAlpha,tween(140),label="档位淡出").value
                Box(Modifier.matchParentSize()) {
                    Spacer(Modifier.offset(x=x).testTag("delay-highlight").width(cell).fillMaxHeight().alpha(opacity).background(Paper,CircleShape))
                }
                Row(Modifier.fillMaxWidth().selectableGroup()){
                    options.forEach { value->
                        val interaction=remember { MutableInteractionSource() }
                        Box(Modifier.weight(1f).heightIn(min=48.dp).pressScale(interaction,reduced).clip(CircleShape)
                            .selectable(selected=seconds==value,interactionSource=interaction,indication=LocalIndication.current,role=Role.RadioButton){adjust(value)}
                            .testTag("delay-preset-$value"),contentAlignment=Alignment.Center){
                            Text(if(value==0)"立刻" else "$value 秒",color=Ink,style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            if(failure)Text("保存失败，请重试",color=MaterialTheme.colorScheme.error)
            SoftButton(shape=RoundedCornerShape(14.dp),enabled=seconds!=null && !saving,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),onClick={
                val value=seconds?:return@SoftButton
                saving=true
                scope.launch { try { save(value) } catch(e:android.database.SQLException){failure=true} finally {saving=false} }
            }) { Text("保存") }
        }
    }
}

@Composable private fun Modifier.pressScale(interaction:MutableInteractionSource,reduced:Boolean):Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed && !reduced).95f else 1f,
        if(reduced)snap() else spring(.76f,500f),label="按压回弹")
    return graphicsLayer { scaleX=scale;scaleY=scale }
}

@Composable private fun DelayStep(label:String,enabled:Boolean,reduced:Boolean,click:()->Unit) {
    val interaction=remember { MutableInteractionSource() }
    Box(Modifier.size(48.dp).pressScale(interaction,reduced).clip(CircleShape)
        .clickable(interactionSource=interaction,indication=LocalIndication.current,enabled=enabled,role=Role.Button,onClick=click),
        contentAlignment=Alignment.Center){
        Box(Modifier.size(34.dp).background(Paper,CircleShape),contentAlignment=Alignment.Center) {
            Text(label,color=if(enabled) Ink else Muted,fontSize=21.sp)
        }
    }
}

@Composable private fun DelayExplanation(dismiss:()->Unit) {
    val gap=with(LocalDensity.current){6.dp.roundToPx()}
    val position=remember(gap){object:PopupPositionProvider {
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
            val x=(anchorBounds.center.x-popupContentSize.width/2).coerceIn(gap,(windowSize.width-popupContentSize.width-gap).coerceAtLeast(gap))
            return IntOffset(x,(anchorBounds.top-popupContentSize.height-gap).coerceAtLeast(0))
        }
    }}
    Popup(position,onDismissRequest=dismiss,properties=PopupProperties(focusable=true)) {
        Surface(shape=RoundedCornerShape(16.dp),color=Paper,shadowElevation=5.dp,border=BorderStroke(.5.dp,Line)) {
            Column(Modifier.widthIn(max=320.dp).padding(16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Text("回复延迟说明",style=MaterialTheme.typography.titleSmall,color=Ink)
                for(line in listOf("稍等再回：发完消息后等设定秒数再开始回复，方便连续补字或发表情；设为 0 秒则立刻回复。",
                    "自动暂停：打开表情面板，或输入框里有字时会一直暂停；收起表情且输入框为空后重新开始计时。",
                    "离开自动发：返回、切换角色或切回桌面时，会自动开始回复已发消息，不会漏回。")) {
                    Text(line,color=Muted,style=MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
