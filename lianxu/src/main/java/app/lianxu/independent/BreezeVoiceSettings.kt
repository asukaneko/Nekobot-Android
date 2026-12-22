package app.lianxu.independent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable internal fun rememberBreezeAccount():BreezeVoiceAccount {
    val app = LocalContext.current.applicationContext
    return remember(app) { BreezeVoiceAccount(app) }
}

@Composable internal fun VoiceSection(title:String, content:@Composable ColumnScope.()->Unit) {
    Surface(shape=RoundedCornerShape(UiSpace.radius), color=Paper, modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title, style=MaterialTheme.typography.titleSmall, color=Ink)
            content()
        }
    }
}

@Composable internal fun VoiceGuideBanner(text:String, tag:String) {
    Surface(shape=RoundedCornerShape(14.dp),color=ConfigSuccess.copy(alpha=.12f),modifier=Modifier.fillMaxWidth().testTag(tag)) {
        Text(text,Modifier.padding(14.dp),color=Ink,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable internal fun BreezeRoleSettings(vm:AppState) {
    val role=vm.friends.find { it.id==vm.activeId } ?: return
    val account=rememberBreezeAccount()
    val catalog by account.catalogChanges.collectAsState(Triple("",0L,false))
    key(role.id,catalog) {
        var enabled by remember { mutableStateOf(account.enabled(role.id)) }
        val voices=remember { account.voices() }
        var selected by remember { mutableStateOf(account.selected(role.id)) }
        var picking by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var directorEnabled by remember { mutableStateOf(account.directorEnabled(role.id)) }
        var toneMode by remember { mutableStateOf(account.directorToneMode(role.id)) }
        var toneInput by remember { mutableStateOf(account.directorToneCustom(role.id)) }
        var toneCustom by remember { mutableStateOf(account.directorToneCustom(role.id)) }
        var toneOpen by remember { mutableStateOf(false) }
        var guidanceMode by remember { mutableStateOf(account.directorGuidanceMode(role.id)) }
        var manualGuidance by remember { mutableFloatStateOf(account.directorGuidanceManual(role.id)) }
        var guidanceOpen by remember { mutableStateOf(false) }
        val allowInk=remember(role.id){InkAction()}
        val directorInk=remember(role.id){InkAction()}
        Column(Modifier.fillMaxSize().background(Chrome).testTag("role-voice-page")){
            AppTopBar("语音设置",{vm.back()},extra={
                Text(role.name,Modifier.padding(end=16.dp),style=MaterialTheme.typography.bodyMedium,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
            })
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=UiSpace.page,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                vm.voiceGuideNotice?.let { VoiceGuideBanner(it, "role-voice-guide-banner") }
                JournalCard {
                    Row(Modifier.fillMaxWidth().height(52.dp).toggleable(enabled,role=Role.Switch,onValueChange={
                        allowInk.change(it){ next -> account.enable(role.id,next);enabled=next }
                    }).testTag("voice-allow").padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("允许发语音",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=Ink)
                        LianxuInkSwitch(enabled,null,action=allowInk)
                    }
                    JournalDivider()
                    val canChoose=catalog.third&&voices.isNotEmpty()
                    Row(Modifier.fillMaxWidth().height(52.dp).then(if(canChoose)Modifier.clickable(role=Role.Button){picking=true} else Modifier)
                        .testTag("voice-choose").padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("音色",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=Ink)
                        Text(voices.find{it.id==selected}?.name ?: "选择音色",style=MaterialTheme.typography.bodyMedium,
                            color=if(selected!=null&&voices.any{it.id==selected})Ink else Muted,maxLines=1,overflow=TextOverflow.Ellipsis,
                            modifier=Modifier.widthIn(max=170.dp))
                        Spacer(Modifier.width(4.dp))
                        JournalRightArrow()
                    }
                }
                if(!catalog.third||voices.isEmpty())Text("请前往「大模型配置 → 语音」连接 BreezeBlue，再打开「AI 语音」准备音色。",
                    Modifier.padding(horizontal=16.dp),color=Muted,style=MaterialTheme.typography.bodySmall)
                if(error.isNotEmpty())Text(error,Modifier.padding(horizontal=16.dp),color=Muted,style=MaterialTheme.typography.bodySmall)

                Text("语气导演",Modifier.padding(start=16.dp),style=MaterialTheme.typography.labelSmall,color=Muted)
                JournalCard {
                    Row(Modifier.fillMaxWidth().height(52.dp).toggleable(directorEnabled,role=Role.Switch,onValueChange={
                        directorInk.change(it){ next -> account.setDirectorEnabled(role.id,next);directorEnabled=next }
                    }).testTag("voice-director-toggle").padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("开启导演",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=Ink)
                        LianxuInkSwitch(directorEnabled,null,action=directorInk)
                    }
                    AnimatedVisibility(visible=directorEnabled,enter=fadeIn(tween(180))+expandVertically(tween(200)),exit=fadeOut(tween(140))+shrinkVertically(tween(180))){
                        Column {
                            JournalDivider()
                            val toneSummary=if(toneMode=="custom"&&toneCustom.isNotBlank())toneCustom else "AI 自动"
                            Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable(role=Role.Button){toneOpen=!toneOpen}
                                .testTag("voice-director-tone-row").padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text("导演词",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=Ink)
                                Text(toneSummary,style=MaterialTheme.typography.bodyMedium,color=if(toneMode=="custom"&&toneCustom.isNotBlank())Ink else Muted,
                                    maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=170.dp))
                                Spacer(Modifier.width(4.dp))
                                JournalDownArrow(toneOpen)
                            }
                            AnimatedVisibility(visible=toneOpen,enter=fadeIn(tween(160))+expandVertically(tween(180)),exit=fadeOut(tween(120))+shrinkVertically(tween(150))){
                                Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    JournalSegmented(
                                        options=listOf("AI 自动","自定义"),
                                        selected=if(toneMode=="custom")1 else 0,
                                        tags=listOf("voice-director-tone-auto","voice-director-tone-custom"),
                                        onSelect={ index ->
                                            val mode=if(index==1)"custom" else "auto"
                                            toneMode=mode
                                            account.setDirectorToneMode(role.id,mode)
                                            toneCustom=account.directorToneCustom(role.id)
                                        }
                                    )
                                    if(toneMode=="custom"){
                                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Chrome)
                                            .border(.5.dp,Line.copy(alpha=.65f),RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=10.dp)) {
                                            BasicTextField(
                                                value=toneInput,
                                                onValueChange={ raw ->
                                                    val limited=truncateCodePoints(raw,300)
                                                    toneInput=limited
                                                    account.setDirectorToneCustom(role.id,limited)
                                                    toneCustom=account.directorToneCustom(role.id)
                                                },
                                                modifier=Modifier.fillMaxWidth().testTag("voice-director-tone-input"),
                                                textStyle=MaterialTheme.typography.bodyMedium.copy(color=Ink),
                                                cursorBrush=androidx.compose.ui.graphics.SolidColor(Ink),
                                                maxLines=3,
                                                decorationBox={ inner ->
                                                    Box {
                                                        if(toneInput.isEmpty())Text("写一句希望角色说话时的语气导演…",style=MaterialTheme.typography.bodyMedium,color=Muted)
                                                        inner()
                                                    }
                                                }
                                            )
                                        }
                                    }else{
                                        Text("每次发语音时随当下情境自动生成",Modifier.testTag("voice-director-tone-note"),
                                            style=MaterialTheme.typography.bodySmall,color=Muted)
                                    }
                                }
                            }
                            JournalDivider()
                            val guidanceSummary=if(guidanceMode=="manual")String.format(Locale.US,"%.1f",manualGuidance) else "AI 自动"
                            Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable(role=Role.Button){guidanceOpen=!guidanceOpen}
                                .testTag("voice-director-guidance-row").padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text("戏感力度",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=Ink)
                                Text(guidanceSummary,style=MaterialTheme.typography.bodyMedium.let{
                                    if(guidanceMode=="manual")it.copy(fontFeatureSettings="tnum") else it
                                },color=if(guidanceMode=="manual")Ink else Muted,maxLines=1)
                                Spacer(Modifier.width(4.dp))
                                JournalDownArrow(guidanceOpen)
                            }
                            AnimatedVisibility(visible=guidanceOpen,enter=fadeIn(tween(160))+expandVertically(tween(180)),exit=fadeOut(tween(120))+shrinkVertically(tween(150))){
                                Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    JournalSegmented(
                                        options=listOf("AI 自动","手动调节"),
                                        selected=if(guidanceMode=="manual")1 else 0,
                                        tags=listOf("voice-director-guidance-auto","voice-director-guidance-manual"),
                                        onSelect={ index ->
                                            val mode=if(index==1)"manual" else "auto"
                                            guidanceMode=mode
                                            account.setDirectorGuidanceMode(role.id,mode)
                                            manualGuidance=account.directorGuidanceManual(role.id)
                                        }
                                    )
                                    if(guidanceMode=="manual"){
                                        JournalGuidanceSlider(manualGuidance){ next ->
                                            manualGuidance=next
                                            account.setDirectorGuidanceManual(role.id,next)
                                        }
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                            Text("1.0",style=MaterialTheme.typography.labelSmall,color=Muted)
                                            Text("3.0",style=MaterialTheme.typography.labelSmall,color=Muted)
                                        }
                                        Text(String.format(Locale.US,"%.1f",manualGuidance)+" · "+guidanceLevelLabel(manualGuidance),
                                            Modifier.testTag("voice-director-guidance-readout"),style=MaterialTheme.typography.bodySmall,color=Muted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if(picking) AlertDialog(onDismissRequest={picking=false},title={Text("选择音色")}, text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                voices.forEach { voice ->
                    Row(Modifier.fillMaxWidth().selectable(voice.id==selected,role=Role.RadioButton,onClick={
                        try {account.bind(role.id,voice,catalog.first);selected=voice.id}
                        catch(_:IllegalArgumentException){error="音色列表已更新，请重新选择"}
                        picking=false
                    }).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(voice.id==selected,null);Spacer(Modifier.width(10.dp));Text(voice.name)
                    }
                }
            }
        },confirmButton={SoftTextButton({picking=false}){Text("关闭")}})
    }
}

@Composable private fun JournalCard(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Paper)
        .border(.5.dp,Line,RoundedCornerShape(18.dp)),content=content)
}

@Composable private fun JournalDivider() {
    Box(Modifier.fillMaxWidth().padding(start=16.dp).height(.5.dp).background(Line.copy(alpha=.72f)))
}

@Composable private fun JournalRightArrow(color:Color=Muted) {
    Box(Modifier.size(24.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(12.dp)) {
            val path=Path().apply {
                moveTo(size.width*.36f,size.height*.22f)
                lineTo(size.width*.68f,size.height*.5f)
                lineTo(size.width*.36f,size.height*.78f)
            }
            drawPath(path,color,style=Stroke(width=1.6.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

@Composable private fun JournalDownArrow(expanded:Boolean,color:Color=Muted) {
    val angle by animateFloatAsState(if(expanded)180f else 0f,tween(180),label="director-arrow")
    Box(Modifier.size(24.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(12.dp).rotate(angle)) {
            val path=Path().apply {
                moveTo(size.width*.22f,size.height*.38f)
                lineTo(size.width*.5f,size.height*.68f)
                lineTo(size.width*.78f,size.height*.38f)
            }
            drawPath(path,color,style=Stroke(width=1.6.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

@Composable private fun JournalSegmented(options:List<String>,selected:Int,tags:List<String>,onSelect:(Int)->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(50)).background(Chrome).padding(2.dp)) {
        val pillWidth=(maxWidth-4.dp)/options.size
        val offset by animateDpAsState(if(selected<=0)0.dp else pillWidth*(selected.coerceAtMost(options.lastIndex)),tween(220),label="director-segment")
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(offset.roundToPx(),0) }.width(pillWidth).fillMaxHeight().clip(RoundedCornerShape(50)).background(Paper)
            .border(.5.dp,Line.copy(alpha=.8f),RoundedCornerShape(50)))
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index,label ->
                Box(Modifier.weight(1f).fillMaxHeight().clickable(role=Role.Tab){onSelect(index)}.testTag(tags[index]),contentAlignment=Alignment.Center) {
                    Text(label,style=MaterialTheme.typography.labelMedium,color=if(selected==index)Ink else Muted,maxLines=1)
                }
            }
        }
    }
}

@Composable private fun JournalGuidanceSlider(value:Float,onChange:(Float)->Unit) {
    val track=Line
    val active=MaterialTheme.colorScheme.primary
    val paper=Paper
    var widthPx by remember { mutableIntStateOf(1) }
    val density=LocalDensity.current
    val thumbPad=10.dp
    fun valueAt(x:Float):Float {
        val w=widthPx.coerceAtLeast(1).toFloat()
        val usable=(w-with(density){thumbPad.toPx()}*2f).coerceAtLeast(1f)
        val ratio=((x-with(density){thumbPad.toPx()})/usable).coerceIn(0f,1f)
        return clampDirectorGuidance(1f+ratio*2f)
    }
    Canvas(Modifier.fillMaxWidth().height(36.dp).testTag("voice-director-guidance-slider")
        .onSizeChanged{widthPx=it.width}
        .pointerInput(Unit){detectTapGestures{offset->onChange(valueAt(offset.x))}}
        .pointerInput(Unit){detectDragGestures{change,_->change.consume();onChange(valueAt(change.position.x))}}
        .semantics {
            progressBarRangeInfo=ProgressBarRangeInfo(value,1f..3f)
            setProgress { target -> onChange(clampDirectorGuidance(target));true }
        }) {
        val left=thumbPad.toPx();val right=size.width-thumbPad.toPx();val centerY=size.height/2f
        val x=left+(value.coerceIn(1f,3f)-1f)/2f*(right-left)
        drawLine(track,Offset(left,centerY),Offset(right,centerY),strokeWidth=1.dp.toPx(),cap=StrokeCap.Round)
        drawLine(active,Offset(left,centerY),Offset(x,centerY),strokeWidth=1.dp.toPx(),cap=StrokeCap.Round)
        drawCircle(paper,7.dp.toPx(),Offset(x,centerY))
        drawCircle(active,5.dp.toPx(),Offset(x,centerY))
    }
}

private fun guidanceLevelLabel(value:Float):String=when{
    value<=1.5f->"平稳讲述"
    value<=2.4f->"日常情绪起伏"
    else->"强烈戏感"
}
