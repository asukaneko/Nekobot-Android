package app.lianxu.independent

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val darkPaper:Boolean @Composable get()=Paper.luminance()<.5f

internal enum class ContactTone(val lightInk:Long,val darkInk:Long,val lightFill:Long,val darkFill:Long){
    Sage(0xFF3D6B4F,0xFF97BFA7,0xFFE8F1EB,0xFF263B30),
    Plum(0xFF82415E,0xFFDCA0B9,0xFFF7ECF1,0xFF3E2632),
    Amber(0xFF915B29,0xFFE0B184,0xFFF8EFE6,0xFF3B2E22),
    Moon(0xFF5E5280,0xFFB5A8D6,0xFFEEEAF4,0xFF2F2B3D),
    Walnut(0xFF6B5847,0xFFD0B9A3,0xFFF4EDE5,0xFF362E27);
    val ink:Color @Composable get()=Color(if(darkPaper)darkInk else lightInk)
    val fill:Color @Composable get()=Color(if(darkPaper)darkFill else lightFill)
}
internal val ContactAccent:Color @Composable get()=ContactTone.Sage.ink

@Composable internal fun ContactBadge(label:String,tone:ContactTone?){
    Text(label,Modifier.background(tone?.fill?:Chrome,CircleShape).padding(horizontal=9.dp,vertical=3.dp),
        color=tone?.ink?:Muted,style=MaterialTheme.typography.labelSmall)
}
@Composable internal fun ContactIconBox(icon:String,tone:ContactTone){
    Box(Modifier.size(32.dp).background(tone.fill,RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center){
        ControlIcon(icon,tone.ink,19.dp)
    }
}
@Composable internal fun Modifier.contactClick(enabled:Boolean=true,click:()->Unit):Modifier{
    val source=remember{MutableInteractionSource()}
    return pressScale(source).clickable(source,indication=null,enabled=enabled,onClick=click)
}
private fun time(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM/dd HH:mm"))
@Composable internal fun ContactGlobals(vm:AppState){
    var values by remember{mutableStateOf<Map<String,Int>>(emptyMap())}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(vm,vm.processingRevision){values=vm.contactSettings()}
    fun save(key:String,value:Int){if(!busy){busy=true;scope.launch{try{vm.saveContactSetting(key,value);values=vm.contactSettings()}finally{busy=false}}}}
    Column(Modifier.fillMaxWidth().background(Paper,RoundedCornerShape(18.dp)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        listOf(ContactSchedule.WAKE to "沉默自动唤醒",ContactSchedule.FOLLOW to "聊完短时追问").forEach{(key,label)->
            val wake=key==ContactSchedule.WAKE
            if(!wake)HorizontalDivider(color=Line,thickness=.5.dp)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                ContactIconBox(if(wake)"clock" else "chat",if(wake)ContactTone.Sage else ContactTone.Walnut)
                Column(Modifier.weight(1f)){
                    Text(label,style=MaterialTheme.typography.titleSmall,color=Ink)
                    Text(if(wake)"聊完沉默 2～4 小时后自然想起你" else "话没说完过会儿回来接，你发言即清空",
                        style=MaterialTheme.typography.bodySmall,color=Muted)
                }
                LianxuInkSwitch(values[key]==1,{save(key,if(it)1 else 0)},Modifier.testTag(key),
                    enabled=!busy&&values.isNotEmpty(),accentColor=ContactAccent)
            }
        }
        val cap=values[ContactSchedule.CAP]
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("每天最多次数",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=Ink)
            if(cap!=null)Text(if(cap==0)"自然不限" else "每天最多 ${cap} 次",color=ContactAccent,style=MaterialTheme.typography.labelMedium)
        }
        val caps=listOf(0,1,2,3,5)
        BoxWithConstraints(Modifier.fillMaxWidth().clip(CircleShape).background(Chrome).padding(3.dp)){
            val width=maxWidth/5
            val x by animateDpAsState(width*caps.indexOf(values[ContactSchedule.CAP]?:0).coerceAtLeast(0),spring(),label="次数")
            Box(Modifier.offset{androidx.compose.ui.unit.IntOffset(x.roundToPx(),0)}.width(width).height(40.dp).background(Paper,CircleShape))
            Row{caps.forEach{n->Box(Modifier.width(width).height(40.dp).contactClick(!busy&&values.isNotEmpty()){save(ContactSchedule.CAP,n)}.testTag("contact-cap-$n"),contentAlignment=Alignment.Center){Text(if(n==0)"不限" else n.toString())}}}
        }
    }
}
@Composable internal fun RhythmStrip(vm:AppState,role:String){
    var next by remember(role){mutableLongStateOf(0)}
    var quiet by remember{mutableStateOf(QuietHours())}
    LaunchedEffect(vm,role,vm.processingRevision){next=vm.wakeDue(role);quiet=vm.quietHours()}
    val shape=RoundedCornerShape(14.dp)
    val night=if(darkPaper)Color(0xFF494356) else Color(0xFFD7D2DF)
    val daylight=Brush.horizontalGradient(if(darkPaper)listOf(Color(0xFF3C644D),Color(0xFF5B8C6E)) else listOf(Color(0xFFCBE0D1),Color(0xFFA9CEB6)))
    Column(Modifier.padding(start=14.dp,end=14.dp,bottom=14.dp).fillMaxWidth()
        .background(Chrome.copy(alpha=.56f),shape).border(.5.dp,Line,shape).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(7.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("今日陪伴节律",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=Ink)
            Text(if(next>0)"下次约 "+time(next) else "等待下一次聊天",style=MaterialTheme.typography.labelMedium,color=ContactAccent)
        }
        Row(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)){
            val cuts=if(quiet.enabled)listOf(0,quiet.start,quiet.end,1440).distinct().sorted() else listOf(0,1440)
            cuts.zipWithNext().forEach{(start,end)->
                val asleep=quiet.enabled && if(quiet.start<quiet.end)start in quiet.start until quiet.end else start>=quiet.start||start<quiet.end
                val segment=Modifier.weight((end-start).toFloat()).fillMaxHeight()
                Box(if(asleep)segment.background(night) else segment.background(daylight))
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            val ticks=buildList{
                add("00:00")
                if(quiet.enabled)for(cut in listOf(quiet.start,quiet.end).sorted())
                    add(quietHourLabel(cut)+if(cut==quiet.end)" 醒来" else " 静默")
                add("24:00")
            }
            ticks.forEach{Text(it,style=MaterialTheme.typography.labelSmall,color=Muted)}
        }
        Text("聊完沉默 2～4 小时自动唤醒；按每日上限与免打扰调节节奏",style=MaterialTheme.typography.bodySmall,color=Muted)
    }
}
private fun contactTone(kind:String)=when(kind){"followup"->ContactTone.Sage;"say"->ContactTone.Plum;else->ContactTone.Amber}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PendingContacts(vm:AppState,role:String){
    var open by remember(role){mutableStateOf(false)}
    var rows by remember(role){mutableStateOf(emptyList<CompanionOpportunity>())}
    LaunchedEffect(role,vm.processingRevision,open){rows=vm.queuedContacts(role).filter{it.kind!="wake"}}
    val scope=rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().background(Paper,RoundedCornerShape(18.dp)).contactClick{open=true}.testTag("contact-pending").padding(18.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ContactIconBox("bell",ContactTone.Walnut)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("待发预约与追问",style=MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    if(rows.isEmpty())Text("暂无待发",style=MaterialTheme.typography.bodySmall,color=Muted)
                    for((kind,label) in listOf("followup" to "追问","say" to "必发","remind" to "提醒")){
                        val count=rows.count{it.kind==kind}
                        if(count>0)ContactBadge("$label $count",contactTone(kind))
                    }
                }
            }
            ControlIcon("chevron",Muted,16.dp)
        }
    }
    if(open)ModalBottomSheet(onDismissRequest={open=false},containerColor=Paper,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("待发预约与追问",style=MaterialTheme.typography.titleMedium)
            Text("聊天中约定的时间会自动出现在这里",style=MaterialTheme.typography.bodySmall,color=Muted)
            if(rows.isEmpty())Text("暂时没有待发预约，平时聊天里跟她约好几点找你，她会自动记到这里",color=Muted)
            rows.forEach{item->key(item.id){
                var hidden by remember{mutableStateOf(false)};var busy by remember{mutableStateOf(false)}
                SoftVisibility(!hidden){
                    val tone=contactTone(item.kind)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        Text(time(item.notBefore).replace(' ','\n'),Modifier.width(48.dp).padding(top=9.dp),
                            style=MaterialTheme.typography.labelMedium.copy(fontFeatureSettings="tnum"),color=Ink)
                        Box(Modifier.width(13.dp).fillMaxHeight(),contentAlignment=Alignment.TopCenter){
                            Box(Modifier.fillMaxHeight().width(1.dp).background(Line))
                            val node=Modifier.padding(top=13.dp).size(12.dp)
                            if(item.kind=="followup")Box(node.background(Paper,CircleShape).border(2.dp,tone.ink,CircleShape))
                            else Box(node.background(tone.fill,CircleShape),contentAlignment=Alignment.Center){
                                Box(Modifier.size(7.dp).background(tone.ink,CircleShape))
                            }
                        }
                        val say=item.kind=="say"
                        val card=RoundedCornerShape(15.dp)
                        val fill=if(!say)Chrome else if(darkPaper)Color(0xFF2E2228) else Color(0xFFFCF7F9)
                        val edge=if(!say)Line else if(darkPaper)Color(0xFF523644) else Color(0xFFEBDAE2)
                        Column(Modifier.weight(1f).background(fill,card).border(.5.dp,edge,card)
                            .padding(horizontal=11.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                ContactBadge(when(item.kind){"followup"->"短时追问";"say"->"必发定约";else->"定时提醒"},tone)
                                Text(when(item.kind){"followup"->"你发消息即清空";"say"->"穿透免打扰 · 直发原话";else->if(item.repeats)"每日重复" else "单次"},
                                    Modifier.weight(1f),style=MaterialTheme.typography.labelSmall,color=Muted)
                                Text("取消",Modifier.contactClick(!busy){
                                    busy=true
                                    scope.launch{try{
                                        hidden=vm.cancelQueuedContact(role,item.id)
                                        if(hidden){kotlinx.coroutines.delay(200);rows=rows.filterNot{it.id==item.id}}
                                    }finally{busy=false}}
                                }.padding(horizontal=5.dp,vertical=5.dp),style=MaterialTheme.typography.labelMedium,color=Muted)
                            }
                            Text(item.reason,style=MaterialTheme.typography.bodyMedium,color=Ink)
                            if(item.kind=="remind" && item.memoryId!=null)
                                Text("关联记忆 · 事完自动消",style=MaterialTheme.typography.labelSmall,color=Muted)
                        }
                    }
                }
            }}
            if(rows.isNotEmpty())Text("想改时间或新增预约，直接在聊天里跟她说就行",style=MaterialTheme.typography.bodySmall,color=Muted)
            Spacer(Modifier.height(18.dp))
        }
    }
}
