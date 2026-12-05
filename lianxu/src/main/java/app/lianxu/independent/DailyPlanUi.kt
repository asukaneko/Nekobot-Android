package app.lianxu.independent

import android.app.TimePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun clockLabel(minute:Int)=String.format(Locale.ROOT,"%02d:%02d",minute/60,minute%60)
private fun local(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
private fun displayTime(at:Long):String {
    val value=local(at)
    val today=local(AppServices.companionClock()).toLocalDate()
    val day=when(value.toLocalDate()){
        today->"今天"
        today.plusDays(1)->"明天"
        else->value.format(DateTimeFormatter.ofPattern("M月d日"))
    }
    return "$day "+clockLabel(value.hour*60+value.minute)
}

@Composable private fun PlanRow(title:String,subtitle:String="",action:@Composable ()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Text(title,color=Ink,style=MaterialTheme.typography.titleSmall)
            if(subtitle.isNotEmpty())Text(subtitle,color=Muted,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        action()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun DailyPlanCard(vm:AppState,role:String?=null){
    val dark=Paper.luminance()<.5f
    val colors=MaterialTheme.colorScheme.copy(
        primary=if(dark)Color(0xFF72A482) else Color(0xFF3F6B4E),
        onPrimary=Color(0xFFFFFDF9),
        primaryContainer=if(dark)Color(0xFF283A2E) else Color(0xFFE5F0E7)
    )
    MaterialTheme(colorScheme=colors){DailyPlanContent(vm,role,dark)}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun DailyPlanContent(vm:AppState,role:String?,dark:Boolean){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var settings by remember{mutableStateOf<DailyPlanSettings?>(null)}
    var status by remember{mutableStateOf<CompanionPlanStatus?>(null)}
    var queue by remember{mutableStateOf(emptyList<CompanionOpportunity>())}
    var sheet by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var planning by remember{mutableStateOf(false)}
    var note by remember{mutableStateOf("")}
    suspend fun refresh(){
        settings=vm.dailyPlanSettings()
        if(role!=null){status=vm.contactPlanStatus(role);queue=vm.queuedContacts(role)}
    }
    LaunchedEffect(vm,role,vm.processingRevision){refresh()}
    fun change(replan:Boolean=false,block:suspend ()->String){
        if(busy)return
        busy=true
        planning=replan
        scope.launch{
            try{note=block();refresh()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){note=if(e is IllegalStateException && e.message?.contains("请")==true)e.message.orEmpty() else "操作未完成，请检查模型设置后重试。"}
            finally{busy=false;planning=false}
        }
    }
    val plan=settings?:return
    fun save(next:DailyPlanSettings)=change{vm.saveDailyPlanSettings(next);""}
    fun pick(minute:Int,action:(Int)->Unit){
        TimePickerDialog(context,{_,h,m->action(h*60+m)},minute/60,minute%60,true).show()
    }
    Text(if(role==null)"每日主动规划" else "主动规划",style=MaterialTheme.typography.titleMedium)
    Column(Modifier.fillMaxWidth().background(Paper,RoundedCornerShape(UiSpace.radius)).padding(horizontal=16.dp,vertical=6.dp)){
        if(role==null){
            PlanRow("每日自动规划","忘了聊天时也会自动安排联系"){
                LianxuInkSwitch(plan.enabled,{save(plan.copy(enabled=it))},Modifier.testTag("daily-plan-enabled"),enabled=!busy)
            }
        }
        if(role!=null || plan.enabled){
            if(role==null)HorizontalDivider(color=Line)
            val subtitle=when{
                role==null->""
                !plan.enabled->"每日自动规划已关闭"
                status?.streakPaused==true->"已暂缓 · 连续 3 条未回，回一句即恢复"
                else->{
                    val last=status?.lastPlanAt?:0
                    val next=status?.nextPlanAt?.takeIf{it>0}
                    (if(last>0)"上次："+displayTime(last) else "尚未规划")+" · 下次："+(next?.let(::displayTime)?:"等待调度")
                }
            }
            Box(Modifier.testTag(if(role==null)"daily-plan-time" else "role-daily-plan-time").clickable(!busy){pick(plan.minute){save(plan.copy(minute=it))}}){
                PlanRow(if(role==null)"每日规划时间" else "每日规划时间（全部角色共用）",subtitle){Text(clockLabel(plan.minute)+" ›",color=GreenText)}
            }
            HorizontalDivider(color=Line)
            if(role==null){
                PlanRow("每天最多次数"){Text(if(plan.maxPerDay==0)"由她自己决定" else "每天最多 ${plan.maxPerDay} 次",color=Muted)}
                Row(Modifier.padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    for(cap in DailyPlanSettings.ALLOWED_CAPS){
                        val selected=cap==plan.maxPerDay
                        Box(Modifier.height(32.dp).clip(CircleShape).background(if(selected)MaterialTheme.colorScheme.primaryContainer else Chrome)
                            .border(1.dp,if(!selected)Line else if(dark)Color(0xFF3E5D49) else Color(0xFFB9D4BE),CircleShape)
                            .clickable(!busy){save(plan.copy(maxPerDay=cap))}.testTag("daily-plan-cap-$cap").padding(horizontal=14.dp),contentAlignment=Alignment.Center){
                            Text(if(cap==0)"不限" else cap.toString(),color=if(selected)GreenText else Muted,style=MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }else Box(Modifier.clickable{sheet=true;note=""}.testTag("role-pending-plans")){
                PlanRow("待发计划"){Text(if(queue.isEmpty())"暂无 ›" else "${queue.size} 个时间 ›",color=GreenText)}
            }
        }
        if(!sheet && note.isNotBlank())Text(note,color=Muted)
    }
    if(sheet && role!=null){
        val pill=RoundedCornerShape(14.dp)
        ModalBottomSheet(onDismissRequest={sheet=false},modifier=Modifier.testTag("pending-plans-sheet"),containerColor=Paper,
            shape=RoundedCornerShape(topStart=26.dp,topEnd=26.dp),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
            Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("待发计划",style=MaterialTheme.typography.titleLarge,color=Ink)
                        Text("仅展示时间，到点再结合当下对话决定",color=Muted,style=MaterialTheme.typography.bodySmall)
                    }
                    IconButton({sheet=false},Modifier.size(36.dp).background(Chrome,CircleShape).testTag("pending-plans-close")){Text("×")}
                }
                val exiting=remember(role){mutableStateListOf<CompanionOpportunity>()}
                val visible=(queue+exiting).distinctBy{it.id}.sortedBy{it.notBefore}
                if(visible.isEmpty())Box(Modifier.fillMaxWidth().padding(vertical=18.dp),contentAlignment=Alignment.Center){
                    Text("暂无待发时间，点下方「+ 添加时间」或「重新规划」",color=Muted,style=MaterialTheme.typography.bodySmall)
                }else LazyColumn(Modifier.fillMaxWidth().heightIn(max=260.dp).testTag("pending-plans-grid"),
                    verticalArrangement=Arrangement.spacedBy(6.dp)){
                    visible.groupBy{local(it.notBefore).toLocalDate()}.forEach{(date,entries)->
                        item(key="day-$date"){
                            Text(displayTime(entries.first().notBefore).substringBefore(" "),style=MaterialTheme.typography.labelMedium,color=Muted)
                        }
                        items(entries,key={it.id}){item->
                            val show=remember(item.id){MutableTransitionState(true)}
                            val removed=item in exiting && queue.none{it.id==item.id}
                            show.targetState=!removed
                            LaunchedEffect(removed){if(removed){
                                snapshotFlow{show.isIdle && !show.currentState}.first{it}
                                exiting.remove(item)
                            }}
                            AnimatedVisibility(show,Modifier.animateItem()){
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).background(Chrome,pill).border(.5.dp,Line,pill).padding(start=14.dp),
                                    verticalAlignment=Alignment.CenterVertically){
                                    Text(displayTime(item.notBefore).substringAfter(" "),Modifier.weight(1f),color=Ink,fontWeight=FontWeight.Bold)
                                    TextButton({change{
                                        if(vm.cancelQueuedContact(role,item.id)){exiting.add(item);""}else "已开始处理，无法取消"
                                    }},Modifier.testTag("plan-delete-${item.id}"),enabled=!busy && !removed){Text("取消",color=Muted)}
                                }
                            }
                        }
                    }
                }
                if(note.isNotBlank())Text(note,color=Muted,style=MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    OutlinedButton({
                        val default=local(AppServices.companionClock()).plusHours(1)
                        pick(default.hour*60+default.minute){minute->
                            val now=AppServices.companionClock()
                            val target=DailyPlanSettings(minute=minute).nextPlanAt(now,QuietHours(enabled=false),ZoneId.systemDefault())
                            change{vm.addManualContactTime(role,target);"已添加 "+displayTime(target)}
                        }
                    },Modifier.weight(1f).height(46.dp).testTag("plan-add-time"),enabled=!busy,shape=pill){Text("+ 添加时间")}
                    Button({change(true){vm.replanDailyContacts(role);"已重新规划"}},Modifier.weight(1f).height(46.dp).testTag("plan-replan"),enabled=!busy,shape=pill){Text(if(planning)"规划中…" else "重新规划")}
                }
            }
        }
    }
}
