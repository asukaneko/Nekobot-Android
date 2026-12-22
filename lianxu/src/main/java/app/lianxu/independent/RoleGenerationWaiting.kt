package app.lianxu.independent

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.cos

/** Presentation only: request ownership and cancellation stay in AppState. */
@Composable internal fun RoleGenerationWaiting(compact:Boolean=false,onFrame:((Float,Boolean)->Unit)?=null){
    val resolver=LocalContext.current.contentResolver
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var resumed by remember{mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    fun reduced()=Settings.Global.getFloat(resolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f
    var reduce by remember{mutableStateOf(reduced())}
    DisposableEffect(lifecycle,resolver){
        val observer=LifecycleEventObserver{_,_->resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)}
        val setting=object:ContentObserver(Handler(Looper.getMainLooper())){override fun onChange(selfChange:Boolean){reduce=reduced()}}
        lifecycle.addObserver(observer)
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),false,setting)
        onDispose{lifecycle.removeObserver(observer);resolver.unregisterContentObserver(setting)}
    }
    val animate=resumed&&!reduce
    var phase by remember{mutableFloatStateOf(0f)}
    val report by rememberUpdatedState(onFrame)
    LaunchedEffect(animate){
        report?.invoke(phase,animate)
        if(animate){
            var previous=withFrameNanos { it }
            while(true) withInfiniteAnimationFrameNanos { now ->
                phase=(phase+(now-previous)/18_000_000_000f)%1f
                previous=now
                report?.invoke(phase,true)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical=if(compact)8.dp else 40.dp).testTag("role-generation-waiting").semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite},horizontalAlignment=Alignment.CenterHorizontally){
        val paper=Paper
        val primary=GreenText
        val line=Line
        val muted=Muted
        val soft=MaterialTheme.colorScheme.surfaceContainerHigh
        val back=MaterialTheme.colorScheme.surfaceContainerLow
        Canvas(Modifier.size(if(compact)157.dp else 196.dp,if(compact)118.dp else 148.dp)){
            val t=if(animate)phase else 0f
            val wave=(1f-cos(t*8f*PI.toFloat()))/2f
            val unit=size.width/196f
            withTransform({ scale(unit,unit,Offset.Zero) }) {
                val middle=Offset(98f,74f)
                val radius=70f+7f*wave
                drawCircle(Brush.radialGradient(listOf(primary.copy(alpha=.22f),primary.copy(alpha=0f)),middle,radius),radius,middle)
                rotate(t*360f,middle){
                    drawCircle(line.copy(alpha=.8f),66f,middle,style=Stroke(.75f))
                    drawCircle(primary.copy(alpha=.8f),2.8f,Offset(98f,8f))
                }
                fun card(side:Int) {
                    val main=side==0
                    val x=98f+side*(27f+wave*4f)
                    val y=74f+(if(main) 2f-8f*wave else 7f-6f*wave)
                    withTransform({
                        translate(x,y)
                        rotate(side*(11f+2f*wave),Offset.Zero)
                        if(!main)scale(.92f,.92f,Offset.Zero)
                    }){
                        val bounds=Size(78f,102f)
                        val start=Offset(-39f,-51f)
                        val corner=CornerRadius(15f)
                        drawRoundRect(if(main) paper else lerp(back,paper,.65f),start,bounds,corner)
                        drawRoundRect(line,start,bounds,corner,style=Stroke(.8f))
                        drawRoundRect(soft,Offset(-14f,-36f),Size(28f,28f),CornerRadius(10f))
                        drawLine(primary.copy(alpha=.34f),Offset(-19f,3f),Offset(19f,3f),5f,StrokeCap.Round)
                        drawLine(muted.copy(alpha=.22f),Offset(-24f,14f),Offset(24f,14f),4f,StrokeCap.Round)
                        drawLine(muted.copy(alpha=.16f),Offset(-15f,25f),Offset(15f,25f),4f,StrokeCap.Round)
                        if(main && animate){
                            val xSweep=(t*7f%1f)*170f-85f
                            drawRoundRect(Brush.linearGradient(listOf(soft.copy(alpha=0f),soft.copy(alpha=.34f),soft.copy(alpha=0f)),
                                Offset(xSweep-17f,-8f),Offset(xSweep+17f,0f)),start,bounds,corner)
                        }
                    }
                }
                card(-1)
                card(1)
                card(0)
            }
        }
        Text("正在构思角色…",Modifier.padding(top=12.dp),style=MaterialTheme.typography.bodyMedium,color=Ink)
        if(compact)Text("上一组候选仍保留",style=MaterialTheme.typography.bodySmall,color=Muted,modifier=Modifier.padding(top=4.dp))
    }
}
