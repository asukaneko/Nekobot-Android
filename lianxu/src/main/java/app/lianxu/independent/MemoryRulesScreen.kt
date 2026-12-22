package app.lianxu.independent

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class CountField(val key:String,val title:String,val unit:String,val quick:List<Int>) {
    Recent("recent","近期保留原话","轮",listOf(20,40,60,80)),
    Summary("summary","每批总结记忆","轮",listOf(10,20,30,40)),
    Related("related","相关记忆上限","条",listOf(10,15,20,30)),
    Review("review","心情与关系回顾","分钟",listOf(0,10,15,30,60));

    fun value(r:MemoryRules)=when(this){
        Recent->r.recentRounds;Summary->r.summaryRounds;Related->r.relatedCount;Review->r.reviewIdleMinutes
    }
    fun apply(r:MemoryRules,n:Int)=when(this){
        Recent->r.copy(recentRounds=n,summaryRounds=minOf(r.summaryRounds,n))
        Summary->r.copy(summaryRounds=n)
        Related->r.copy(relatedCount=n)
        Review->r.copy(reviewIdleMinutes=n)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MemoryRulesScreen(vm:AppState){
    val dark=MaterialTheme.colorScheme.surface.luminance()<0.5f
    val colors=if(dark) darkColorScheme(
        background=Color(0xFF1B1815),surface=Color(0xFF231F1B),onSurface=Color(0xFFEFE7DC),
        onSurfaceVariant=Color(0xFFA19586),outlineVariant=Color(0xFF342E28),primary=Color(0xFF72A482),
        primaryContainer=Color(0xFF283A2E),outline=Color(0xFF3E5D49),surfaceVariant=Color(0xFF312B25)
    ) else lightColorScheme(
        background=Color(0xFFF4EFE6),surface=Color(0xFFFBF8F2),onSurface=Color(0xFF2D261F),
        onSurfaceVariant=Color(0xFF7C7062),outlineVariant=Color(0xFFE4DACB),primary=Color(0xFF3F6B4E),
        primaryContainer=Color(0xFFE5F0E7),outline=Color(0xFFB9D4BE),surfaceVariant=Color(0xFFE8DFD0)
    )
    var saved by remember { mutableStateOf<MemoryRules?>(null) }
    var editor by rememberSaveable { mutableStateOf<CountField?>(null) }
    var help by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    LaunchedEffect(vm){saved=vm.processing.memoryRules().first}
    fun save(next:MemoryRules){
        if(busy)return
        busy=true;failure=""
        scope.launch{
            try {
                val result=vm.processing.saveMemoryCounts(next)
                saved=result
                editor=null
                vm.refreshProcessing()
            } catch(e:CancellationException){throw e} catch(_:Exception){failure="保存未完成，请重试。"}
            finally{busy=false}
        }
    }
    MaterialTheme(colorScheme=colors){
        Column(Modifier.fillMaxSize().background(colors.background).testTag("memory-rules-page")){
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
                SoftIconButton({vm.back()},modifier=Modifier.testTag("back").semantics{contentDescription="返回"}){ControlIcon("back",colors.onSurface)}
                Text("记忆规则",Modifier.weight(1f),color=colors.onSurface,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
                SoftIconButton({help=true},modifier=Modifier.testTag("rules-info").semantics{contentDescription="规则说明"}){
                    Box(Modifier.size(30.dp).border(1.dp,colors.outlineVariant,CircleShape),contentAlignment=Alignment.Center){Text("i",color=colors.onSurfaceVariant)}
                }
            }
            val r=saved
            if(r!=null)Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)){
                RuleHeading("聊天与总结")
                RulePaper(Modifier.animateContentSize(tween(220, easing = rulesEasing))){
                    RuleModeSwitch(r.adaptiveContext, !busy) { save(r.copy(adaptiveContext = it)) }
                    if (r.adaptiveContext) {
                        AdaptiveWindowDemo()
                    } else {
                        Column(Modifier.padding(horizontal=15.dp).padding(bottom=14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                            val fraction by animateFloatAsState((r.summaryRounds.toFloat()/r.recentRounds).coerceIn(0f,1f),
                                tween(240, easing = rulesEasing), label = "总结轮数占比")
                            Box(Modifier.fillMaxWidth().height(8.dp).testTag("rules-fixed-track").clip(CircleShape).background(colors.surfaceVariant)){
                                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(colors.primary))
                            }
                            Text("满 ${r.recentRounds} 轮总结最早 ${r.summaryRounds} 轮，留 ${r.recentRounds-r.summaryRounds} 轮热聊 · 超 ${r.recentRounds.toLong()+r.summaryRounds} 轮暂停",
                                Modifier.horizontalScroll(rememberScrollState()).testTag("rules-rhythm"),softWrap=false,color=colors.onSurfaceVariant,fontSize=12.sp)
                            Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                for((recent,batch) in listOf(40 to 30,40 to 20,60 to 30)){
                                    RuleChip("$recent / $batch",r.recentRounds==recent&&r.summaryRounds==batch,!busy,Modifier.testTag("rules-preset-$recent-$batch")){
                                        save(r.copy(recentRounds=recent,summaryRounds=batch))
                                    }
                                }
                            }
                        }
                        RuleDivider()
                        CountRow(CountField.Recent,r,!busy){failure="";editor=it}
                        RuleDivider()
                        CountRow(CountField.Summary,r,!busy){failure="";editor=it}
                    }
                }
                Spacer(Modifier.height(12.dp))
                RuleHeading("回想与回顾")
                RulePaper{
                    if (r.adaptiveContext) {
                        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=15.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(CountField.Related.title, Modifier.weight(1f), color=colors.onSurface, fontSize=15.sp)
                            Text("最多自动带入 15 条相关记忆", color=colors.onSurfaceVariant, fontSize=13.sp)
                        }
                    } else CountRow(CountField.Related,r,!busy){failure="";editor=it}
                    RuleDivider()
                    CountRow(CountField.Review,r,!busy){failure="";editor=it}
                }
                if(failure.isNotEmpty()&&editor==null)Text(failure,color=colors.error)
            }
        }
        val field=editor
        val showHelp=help
        val rules=saved
        if(showHelp || (field!=null && rules!=null)){
            fun close(){if(!busy){help=false;editor=null;failure=""}}
            ModalBottomSheet(onDismissRequest={close()},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=colors.surface,
                dragHandle=null){
                Box(Modifier.fillMaxWidth().padding(vertical=12.dp),contentAlignment=Alignment.Center){Box(Modifier.size(36.dp,4.dp).background(colors.outlineVariant,CircleShape))}
                Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal=18.dp).padding(bottom=20.dp)
                    .testTag(if(showHelp)"rules-info-sheet" else "rules-${field?.key}-sheet"),verticalArrangement=Arrangement.spacedBy(16.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(if(showHelp)"规则说明" else field?.title.orEmpty(),Modifier.weight(1f),color=colors.onSurface,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
                        SoftIconButton({close()},enabled=!busy,modifier=Modifier.testTag("rules-close").semantics{contentDescription="关闭"}){
                            Box(Modifier.size(32.dp).background(colors.background,CircleShape),contentAlignment=Alignment.Center){Text("×",fontSize=20.sp,color=colors.onSurface)}
                        }
                    }
                    if(showHelp){
                        Text("所有角色共用这套规则，各自的记忆独立保存。修改立即生效，无需联网。",color=colors.onSurfaceVariant)
                        Text("总结只将原话移出近期上下文，聊天记录随时可看。",color=colors.onSurfaceVariant)
                        Text("固定轮数按你设定的轮数分批总结。容量不足时会提示，核心记忆会完整保留。",color=colors.onSurfaceVariant)
                        Text("切换为「自适应容量」后，短消息能保留更多轮。自适应最多自动带入 15 条相关记忆；近期对话达到约 64 轮或活跃上限 80% 时，后台会自动整理回约 48 轮、60%，模型其余空间留给长文与查资料。",color=colors.onSurfaceVariant)
                        Text("心情与关系回顾按停聊时间和对话份量自动整理，也可以设为仅手动，在心情页点「现在整理」。",color=colors.onSurfaceVariant)
                        RuleButton("知道了",true,Modifier.testTag("rules-info-done")){close()}
                    } else if(field!=null && rules!=null) CountEditor(field,rules,busy,failure,::save)
                }
            }
        }
    }
}

private val rulesEasing = CubicBezierEasing(.23f, 1f, .32f, 1f)

@Composable private fun RuleModeSwitch(adaptive: Boolean, enabled: Boolean, select: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position = animateFloatAsState(if (adaptive) 1f else 0f, tween(240, easing = rulesEasing), label = "窗口模式")
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val shape = RoundedCornerShape(12.dp)
    val thumb = RoundedCornerShape(9.dp)
    Box(Modifier.padding(horizontal = 15.dp, vertical = 14.dp).fillMaxWidth()
        .background(lerp(colors.background, colors.surfaceVariant, .4f), shape)
        .border(1.dp, colors.outlineVariant, shape).padding(3.dp)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxWidth(.5f).fillMaxHeight()
                .graphicsLayer { translationX = size.width * position.value * (if (rtl) -1 else 1) }
                .background(colors.surface, thumb).border(1.dp, colors.outline, thumb))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (isAdaptive in listOf(false, true)) {
                val selected = adaptive == isAdaptive
                Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(thumb)
                    .selectable(selected, enabled, role = Role.Tab) { if (!selected) select(isAdaptive) }
                    .testTag(if (isAdaptive) "rules-mode-adaptive" else "rules-mode-fixed"),
                    contentAlignment = Alignment.Center) {
                    Text(if (isAdaptive) "自适应容量" else "固定轮数", color = if (selected) colors.primary else colors.onSurfaceVariant,
                        fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable internal fun AdaptiveWindowDemo() {
    val colors = MaterialTheme.colorScheme
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor
    val motionEnabled = scale?.let { it > 0f } ?: android.animation.ValueAnimator.areAnimatorsEnabled()
    val phase = if (motionEnabled) {
        rememberInfiniteTransition(label = "容量演示").animateFloat(0f, 1f,
            infiniteRepeatable(tween(4600, easing = LinearEasing)), label = "归档周期")
    } else remember { mutableFloatStateOf(.34f) }
    fun pillPulse() = ramp(phase.value, .50f, .60f) - ramp(phase.value, .60f, .72f)
    val panel = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp).padding(bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().background(colors.background, panel).border(1.dp, colors.outlineVariant, panel)
            .padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("• 收进记忆", Modifier.graphicsLayer {
                    scaleX = 1f + .06f * pillPulse()
                    scaleY = scaleX
                }.clip(CircleShape).drawBehind {
                    drawRect(lerp(colors.primaryContainer, colors.primary, .16f * pillPulse()))
                }.border(1.dp, colors.outline, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 2.dp), color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("模型窗口", color = colors.onSurfaceVariant, fontSize = 11.sp)
            }
            Spacer(Modifier.height(14.dp))
            val track = RoundedCornerShape(11.dp)
            Canvas(Modifier.fillMaxWidth().height(44.dp).testTag("rules-window-track").background(colors.surface, track)
                .drawBehind { drawRoundRect(colors.outlineVariant, cornerRadius = CornerRadius(11.dp.toPx()), style = Stroke(1.dp.toPx())) }
                .padding(horizontal = 9.dp)) {
                val t = phase.value
                val w = size.width
                val h = 24.dp.toPx()
                val top = (size.height - h) / 2f
                val radius = CornerRadius(6.dp.toPx())
                val fold = ramp(t, .34f, .60f)
                val reset = ramp(t, .97f, 1f)
                val oldAlpha = 1f - fold + reset
                val folded = if (t < .92f) fold else 0f
                val oldWidth = .20f * w * (1f - .55f * folded)
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                if (motionEnabled) {
                    drawRoundRect(lerp(colors.primary, colors.surface, .2f),
                        Offset((w * .20f - oldWidth) / 2f, top - 33.dp.toPx() * folded),
                        Size(oldWidth, h * (1f - .55f * folded)), radius, alpha = oldAlpha)
                } else {
                    val old = Size(oldWidth, h)
                    drawRoundRect(colors.primaryContainer, Offset(0f, top), old, radius)
                    drawRoundRect(colors.primary, Offset(0f, top), old, radius, style = Stroke(1.dp.toPx(), pathEffect = dash))
                    val x = oldWidth / 2f
                    val tip = Offset(x - 9.dp.toPx(), -11.dp.toPx())
                    val arrow = Path().apply {
                        moveTo(x, 0f)
                        quadraticTo(x, -6.dp.toPx(), tip.x, tip.y)
                        moveTo(tip.x, tip.y + 4.dp.toPx())
                        lineTo(tip.x, tip.y)
                        lineTo(tip.x + 4.dp.toPx(), tip.y)
                    }
                    drawPath(arrow, colors.primary, style = Stroke(1.dp.toPx()))
                }
                val groupStart = .22f * w * (if (t < .97f) 1f - ramp(t, .54f, .76f) else 1f)
                val groupAlpha = 1f - ramp(t, .92f, .96f) + reset
                val gap = .02f * w
                val innerWidth = .58f * w - 2f * gap
                val first = innerWidth * 21f / 56f
                val second = innerWidth * 19f / 56f
                drawRoundRect(lerp(colors.primary, colors.surface, .10f), Offset(groupStart, top), Size(first, h), radius, alpha = groupAlpha)
                drawRoundRect(colors.primary, Offset(groupStart + first + gap, top), Size(second, h), radius, alpha = groupAlpha)
                val enter = ramp(t, 0f, .18f)
                drawRoundRect(lerp(colors.primary, colors.surface, .32f), Offset(groupStart + first + second + 2f * gap, top),
                    Size(innerWidth * 16f / 56f * enter, h), radius, alpha = enter * (1f - ramp(t, .92f, .96f)))
                for (mark in listOf(.6f, .8f)) drawLine(colors.primary.copy(alpha = .65f),
                    Offset(w * mark, 0f), Offset(w * mark, size.height), 1.dp.toPx(), pathEffect = dash)
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 9.dp).padding(top = 3.dp)) {
                for (mark in listOf(60, 80)) {
                    Text("${mark}%", Modifier.absoluteOffset(x = maxWidth * (mark / 100f))
                        .graphicsLayer { translationX = -size.width / 2f }, color = colors.primary, fontSize = 11.sp)
                }
            }
        }
        Text("聊满 80% 自动收拢旧话，回落到 60%", color = colors.onSurface, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

private fun ramp(t: Float, start: Float, end: Float) = rulesEasing.transform(((t - start) / (end - start)).coerceIn(0f, 1f))

@Composable private fun RuleHeading(text:String){
    Text(text,Modifier.padding(start=3.dp,top=8.dp,bottom=9.dp),color=Ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
}
@Composable private fun RulePaper(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Surface(shape=RoundedCornerShape(16.dp),color=Paper,border=BorderStroke(1.dp,Line)){Column(modifier.fillMaxWidth(),content=content)}
}
@Composable private fun RuleDivider(){HorizontalDivider(Modifier.padding(horizontal=15.dp),thickness=0.5.dp,color=Line)}
@Composable private fun CountRow(field:CountField,r:MemoryRules,enabled:Boolean,open:(CountField)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable(enabled=enabled){open(field)}.testTag("rules-${field.key}-open").padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically){
        Text(field.title,Modifier.weight(1f),color=Ink,fontSize=15.sp)
        val value=if(field==CountField.Review){if(r.reviewIdleMinutes==0)"仅手动" else "停聊 ${r.reviewIdleMinutes} 分钟"} else "${field.value(r)} ${field.unit}"
        Text("$value  ›",color=MaterialTheme.colorScheme.primary,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
    }
}
@Composable private fun RuleChip(label:String,on:Boolean,enabled:Boolean,modifier:Modifier=Modifier,click:()->Unit){
    val c=MaterialTheme.colorScheme
    Surface(onClick=click,enabled=enabled,modifier=modifier.semantics{selected=on},shape=CircleShape,
        color=if(on)c.primaryContainer else c.background,border=BorderStroke(1.dp,if(on)c.outline else c.outlineVariant)){
        Box(Modifier.padding(horizontal=11.dp,vertical=5.dp),contentAlignment=Alignment.Center){Text(label,color=if(on)c.primary else Muted,fontSize=12.sp,maxLines=1)}
    }
}
@Composable private fun RuleButton(label:String,enabled:Boolean,modifier:Modifier,onClick:()->Unit){
    val green=if(Paper.luminance()<0.5f)Color(0xFF496F53) else MaterialTheme.colorScheme.primary
    SoftButton(onClick,modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled,shape=RoundedCornerShape(14.dp),
        colors=ButtonDefaults.buttonColors(containerColor=green,contentColor=Color(0xFFFFFDF9))){Text(label)}
}
@Composable private fun CountEditor(field:CountField,r:MemoryRules,busy:Boolean,failure:String,save:(MemoryRules)->Unit){
    if(field==CountField.Review){
        val c=MaterialTheme.colorScheme
        var minutes by rememberSaveable(r.reviewIdleMinutes){mutableIntStateOf(r.reviewIdleMinutes)}
        Text("停聊多久后自动回味",color=c.onSurfaceVariant,fontSize=14.sp)
        FlowRow(maxItemsInEachRow=4,horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            field.quick.forEach { value ->
                RuleChip(if(value==0)"仅手动" else "$value 分钟",minutes==value,!busy,Modifier.testTag("rules-idle-$value")){minutes=value}
            }
        }
        Text("聊够 3 轮或说了超过 40 字，停聊满时间即自动回味；偶尔一两句短问候会自动留待下次合并，或满 4 小时兜底整理，不乱烧额度也不冻住情绪。",Modifier.fillMaxWidth().background(c.background,RoundedCornerShape(12.dp)).padding(12.dp),color=c.onSurfaceVariant,fontSize=13.sp,lineHeight=19.sp)
        if(failure.isNotEmpty())Text(failure,color=c.error)
        RuleButton("保存",!busy,Modifier.testTag("rules-save")){save(field.apply(r,minutes))}
        return
    }
    var raw by rememberSaveable(field){mutableStateOf(field.value(r).toString())}
    var direction by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val n=raw.toIntOrNull()
    val limit=when(field){
        CountField.Summary -> r.recentRounds
        CountField.Related, CountField.Review -> MemoryRules.EDITABLE_COUNT.last
        CountField.Recent -> Int.MAX_VALUE
    }
    val error=when{
        n==null || n<=0 || raw.any{it !in '0'..'9'}->"请输入可保存的正整数"
        n>limit && field!=CountField.Summary && n!=field.value(r)->"请输入 1 到 $limit 之间的正整数"
        field==CountField.Summary && n>limit->"不能超过近期保留的 ${r.recentRounds} 轮"
        else->""
    }
    val c=MaterialTheme.colorScheme
    val base=n?:field.value(r)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        @Composable fun step(label:String,tag:String,enabled:Boolean,click:()->Unit){
            Surface(onClick=click,enabled=enabled,modifier=Modifier.size(48.dp).testTag(tag),shape=RoundedCornerShape(14.dp),color=c.background,border=BorderStroke(1.dp,c.outlineVariant)){
                Box(contentAlignment=Alignment.Center){Text(label,color=Ink,fontSize=20.sp)}
            }
        }
        step("−","rules-minus",!busy && base>1){direction=-1;raw=(base-1).coerceIn(1,limit).toString()}
        BasicTextField(raw,{direction=0;raw=it},Modifier.onFocusChanged{focused=it.isFocused}.weight(1f).testTag("rules-value").semantics{contentDescription=field.title},enabled=!busy,singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
            textStyle=MaterialTheme.typography.titleLarge.copy(color=Ink,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold),
            cursorBrush=SolidColor(c.primary),decorationBox={input->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).border(1.dp,if(error.isEmpty())Line else c.error,RoundedCornerShape(14.dp)).padding(horizontal=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                    Box(Modifier.widthIn(min=28.dp,max=135.dp).width(IntrinsicSize.Min)){LianxuOdometerValue(raw,direction,focused,input)}
                    Spacer(Modifier.width(4.dp))
                    Text(field.unit,color=Muted,fontSize=13.sp)
                }
            })
        step("+","rules-plus",!busy && base<limit){direction=1;raw=(base.toLong()+1).coerceIn(1,limit.toLong()).toString()}
    }
    val hint=when{error.isNotEmpty()->error;failure.isNotEmpty()->failure;field==CountField.Recent && n!=null && n<r.summaryRounds->"保存后，每批总结也会调为 $n 轮";else->""}
    if(hint.isNotEmpty())Text(hint,Modifier.testTag("rules-hint"),color=if(error.isNotEmpty()||failure.isNotEmpty())c.error else Muted,fontSize=13.sp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        field.quick.filter{it<=limit}.forEach{v->RuleChip("$v ${field.unit}",n==v,!busy,Modifier.weight(1f).testTag("rules-quick-$v")){direction=0;raw=v.toString()}}
    }
    RuleButton("保存",!busy && error.isEmpty(),Modifier.testTag("rules-save")){save(field.apply(r,requireNotNull(n)))}
}
