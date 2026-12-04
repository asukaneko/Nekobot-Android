package app.lianxu.independent

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

/** Only the owner of the input event can arm a transition. A database refresh simply snaps. */
internal class InkAction {
    var requested: Boolean? by mutableStateOf(null)
    fun change(next: Boolean, commit: (Boolean) -> Unit) {
        requested = next
        commit(next)
    }
}

@Composable internal fun LianxuInkSwitch(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier,
    enabled: Boolean = true, accentColor: Color = MaterialTheme.colorScheme.primary,
    action: InkAction = remember { InkAction() }
) {
    val target = if (checked) 1f else 0f
    val progress = remember { Animatable(target) }
    val request = action.requested
    // While a writer disables the switch it can still publish its committed value.
    // Once idle, an unchanged value acknowledges a rejected click as well.
    SideEffect { if (enabled && request != null && request != checked) action.requested = null }
    LaunchedEffect(checked) {
        val animate = request == checked && android.animation.ValueAnimator.areAnimatorsEnabled()
        if (request == checked) action.requested = null
        if (animate) progress.animateTo(target, tween(520, easing = LinearEasing)) else progress.snapTo(target)
    }
    val input = if (onCheckedChange == null) modifier else modifier.toggleable(
        checked, enabled = enabled, role = Role.Switch, onValueChange = { action.change(it, onCheckedChange) }
    )
    val rail = MaterialTheme.colorScheme.surfaceContainerHighest
    val thumb = Paper
    Box(input.heightIn(min = 48.dp).widthIn(min = 52.dp).alpha(if (enabled) 1f else .55f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(52.dp, 30.dp)) {
            val t = progress.value
            val travel = size.width - size.height
            val radius = size.height / 2
            val center = Offset(radius, radius)
            val corner = CornerRadius(radius)
            drawRoundRect(rail, cornerRadius = corner)
            val track = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), corner)) }
            clipPath(track) {
                drawCircle(accentColor, size.width * t, center + Offset(travel * t, 0f))
            }
            val springTravel = (1 - exp(-6*t) * cos(7*t)) / (1 - exp(-6f)*cos(7f))
            val x = radius + travel * springTravel
            val squash = sin(PI*t).toFloat() * cos(2*PI*t).toFloat() * .16f
            val r = radius - 3.dp.toPx()
            scale(1+squash, 1-squash, Offset(x,radius)) { drawCircle(thumb, r, Offset(x,radius)) }
            val drop = 4.dp.toPx() * (1 - (t * 3).coerceAtMost(1f))
            val bead = Path().apply {
                moveTo(x, radius-drop*1.45f)
                cubicTo(x+drop*.4f,radius-drop*.6f,x+drop*1.6f,radius+drop,x,radius+drop)
                cubicTo(x-drop*1.6f,radius+drop,x-drop*.4f,radius-drop*.6f,x,radius-drop*1.45f)
                close()
            }
            drawPath(bead,accentColor)
            if (checked && t > 0 && t < 1) repeat(3) { i ->
                val angle = (-145 + i*54) * PI/180
                val distance = (9+18*t).dp.toPx()
                drawCircle(accentColor.copy(alpha=sin(PI*t).toFloat()), (1.8f-.25f*i).dp.toPx(),
                    Offset(radius+distance*cos(angle).toFloat(),radius+distance*sin(angle).toFloat()+7.dp.toPx()*t*t))
            }
        }
    }
}

@Composable internal fun <T:Any> LianxuPlanPicker(
    options: List<T>, selectedId: T?, enabled: Boolean = true, tag: (T)->String = { "" },
    select: (T)->Unit, content: @Composable ColumnScope.(T)->Unit
) {
    val bounds = remember { mutableStateMapOf<T, Pair<Int,Int>>() }
    val shape = RoundedCornerShape(16.dp)
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            options.forEach { item ->
                key(item) {
                    val label = tag(item)
                    Column(Modifier.fillMaxWidth().onGloballyPositioned {
                        bounds[item] = it.positionInParent().y.roundToInt() to it.size.height
                    }.clip(shape).background(Paper).border(1.dp,Line,shape)
                        .selectable(item==selectedId,enabled=enabled,role=Role.RadioButton){select(item)}
                        .then(if(label.isEmpty()) Modifier else Modifier.testTag(label)).padding(16.dp),content={content(item)})
                }
            }
        }
        selectedId?.let { bounds[it] }?.let { (top,height) ->
            val density=LocalDensity.current
            val y=remember { Animatable(top.toFloat()) }
            val h=remember { Animatable(height.toFloat()) }
            val squeeze=remember { Animatable(1f) }
            var last by remember { mutableStateOf(selectedId) }
            LaunchedEffect(top,height,selectedId) {
                if(last==selectedId || !android.animation.ValueAnimator.areAnimatorsEnabled()) { last=selectedId; y.snapTo(top.toFloat()); h.snapTo(height.toFloat()); squeeze.snapTo(1f) }
                else {
                    last=selectedId
                    coroutineScope {
                        launch { h.animateTo(height.toFloat(),spring(.85f,450f)) }
                        y.animateTo(top.toFloat(),spring(.8f,450f))
                    }
                    squeeze.snapTo(.976f)
                    squeeze.animateTo(1f,spring(.45f,600f))
                }
            }
            Box(Modifier.fillMaxWidth().offset { IntOffset(0,y.value.roundToInt()) }
                .height(with(density){h.value.toDp()}).graphicsLayer { scaleY=squeeze.value }.border(2.dp,accent,shape)) {
                Box(Modifier.align(Alignment.TopEnd).offset((-10).dp,(-7).dp).size(20.dp).background(accent,CircleShape)
                    .clearAndSetSemantics {},contentAlignment=Alignment.Center){ Text("✓",fontSize=13.sp,lineHeight=16.sp,color=MaterialTheme.colorScheme.onPrimary) }
            }
        }
    }
}

@Composable internal fun LianxuOdometerValue(value:String, direction:Int, focused:Boolean, field:@Composable ()->Unit) {
    val manager=LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    val delta=with(LocalDensity.current){12.dp.roundToPx()}
    val offset=remember { Animatable(0f) }
    LaunchedEffect(value,direction,focused) {
        if(android.animation.ValueAnimator.areAnimatorsEnabled() && direction!=0 && !focused && !manager.isTouchExplorationEnabled) {
            offset.snapTo(direction.toFloat())
            offset.animateTo(0f,tween(220))
        } else offset.snapTo(0f)
    }
    Box(Modifier.clipToBounds()){Box(Modifier.graphicsLayer {
        translationY=offset.value*delta
        alpha=1f-.7f*abs(offset.value)
    }){field()}}
}

@Composable internal fun LianxuCopyButton(label:String,modifier:Modifier=Modifier,copy:()->Unit) {
    var receipt by remember { mutableIntStateOf(0) }
    LaunchedEffect(receipt){if(receipt!=0){delay(1800);receipt=0}}
    TextButton({copy();receipt++},modifier) {
        Box(contentAlignment=Alignment.Center){
            Text(if(label.length>5)label else "✓ 已复制",Modifier.alpha(0f).clearAndSetSemantics {})
            Crossfade(receipt!=0,label="copy-receipt"){done->Text(if(done)"✓ 已复制" else label,color=if(done)ConfigSuccess else MaterialTheme.colorScheme.primary)}
        }
    }
}

@Composable internal fun LianxuStepTrack(step:Int) {
    val progress by animateFloatAsState(step.coerceIn(0,2).toFloat(),tween(350),label="import-progress")
    val accent=MaterialTheme.colorScheme.primary
    val base=Line
    Box(Modifier.fillMaxWidth()){
        Canvas(Modifier.fillMaxWidth().height(26.dp)){
            val start=Offset(size.width/6,size.height/2)
            val length=size.width/3
            drawLine(base,start,start+Offset(length*2,0f),2.dp.toPx())
            drawLine(accent,start,start+Offset(length*progress,0f),2.dp.toPx())
        }
        Row { listOf("读取文件","选择方式","核对范围").forEachIndexed { index,label->
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                val done=step>=index
                val bounce=remember { Animatable(1f) }
                var previous by remember { mutableStateOf(done) }
                LaunchedEffect(done){if(done && !previous && android.animation.ValueAnimator.areAnimatorsEnabled()){bounce.snapTo(.78f);bounce.animateTo(1f,spring(.45f,550f))};previous=done}
                Box(Modifier.size(26.dp).graphicsLayer {scaleX=bounce.value;scaleY=bounce.value}
                    .background(if(done)accent else Paper,CircleShape).border(1.dp,if(done)accent else base,CircleShape),
                    contentAlignment=Alignment.Center){Text(if(done)"✓" else "${index+1}",fontSize=13.sp,color=if(done)MaterialTheme.colorScheme.onPrimary else Muted)}
                Text(label,style=MaterialTheme.typography.labelSmall,color=if(done)Ink else Muted)
            }
        } }
    }
}
