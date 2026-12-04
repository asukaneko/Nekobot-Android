package app.lianxu.independent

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
                IconButton(onClick=dismiss,modifier=Modifier.semantics { contentDescription="关闭" }) {
                    Box(Modifier.size(30.dp).background(Chrome,CircleShape),contentAlignment=Alignment.Center){Text("×",color=Muted,fontSize=20.sp)}
                }
            }
            Text("发送后稍等片刻再回复，输入中自动暂停。",style=MaterialTheme.typography.bodyMedium,color=Muted)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                DelayStep("−",seconds!=0) { direction=-1;raw=((seconds?:current)-1).coerceAtLeast(0).toString() }
                Row(Modifier.weight(1f).height(48.dp).border(1.dp,if(seconds==null)MaterialTheme.colorScheme.error else Line,RoundedCornerShape(14.dp)),
                    horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    BasicTextField(raw,{direction=0;raw=it},Modifier.onFocusChanged{focused=it.isFocused}.width(54.dp).testTag("delay-input").semantics { contentDescription="延迟秒数" },
                        singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
                        textStyle=MaterialTheme.typography.titleLarge.copy(color=Ink,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold),
                        cursorBrush=SolidColor(MaterialTheme.colorScheme.primary),decorationBox={field->LianxuOdometerValue(raw,direction,focused,field)})
                    Text("秒",color=Muted,style=MaterialTheme.typography.bodySmall)
                }
                DelayStep("+",seconds!=30) { direction=1;raw=((seconds?:current)+1).coerceAtMost(30).toString() }
            }
            if(seconds==null)Text("请输入 0 到 30 之间的整数秒",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for(value in listOf(0,1,2,3,5)) {
                    val selected=seconds==value
                    val shape=RoundedCornerShape(50)
                    Box(Modifier.weight(1f).clip(shape).background(if(selected) MaterialTheme.colorScheme.primaryContainer else Chrome)
                        .border(.5.dp,if(selected) MaterialTheme.colorScheme.primary else Line,shape)
                        .clickable { direction=0;raw=value.toString() }.heightIn(min=38.dp),contentAlignment=Alignment.Center) {
                        Text(if(value==0)"立刻回复" else "$value 秒",style=MaterialTheme.typography.labelMedium,color=if(selected)MaterialTheme.colorScheme.onPrimaryContainer else Ink)
                    }
                }
            }
            if(failure)Text("保存失败，请重试",color=MaterialTheme.colorScheme.error)
            Button(shape=RoundedCornerShape(14.dp),enabled=seconds!=null && !saving,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),onClick={
                val value=seconds?:return@Button
                saving=true
                scope.launch { try { save(value) } catch(e:android.database.SQLException){failure=true} finally {saving=false} }
            }) { Text("保存") }
        }
    }
}

@Composable private fun DelayStep(label:String,enabled:Boolean,click:()->Unit) {
    val shape=RoundedCornerShape(14.dp)
    Box(Modifier.size(48.dp).clip(shape).background(Chrome).border(.5.dp,Line,shape).clickable(enabled=enabled,role=Role.Button,onClick=click),
        contentAlignment=Alignment.Center){Text(label,color=Ink.copy(alpha=if(enabled)1f else .36f),fontSize=21.sp)}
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
