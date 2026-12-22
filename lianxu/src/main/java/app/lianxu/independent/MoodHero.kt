package app.lianxu.independent

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class MoodSky(val a:Color,val b:Color,val c:Color,val x:Float,val outline:String) {
    MISSING(Color(0xFFEFD3A7),Color(0xFFD8C7B4),Color(0xFFE8C9BE),0.18f,"M27 7C15 7 8 16 10 26S25 42 36 32C20 36 13 18 27 7Z M36 9Q36 14 40 15Q36 16 35 21Q35 16 31 15Q35 14 36 9Z M43 5l.2 .2"),
    HAPPY(Color(0xFFF4DAB0),Color(0xFFF5E5C8),Color(0xFFEAD4B8),0.08f,"M25 16C36 15 38 31 28 33C15 36 12 18 25 16Z M26 4l-.6 6 M39 11l-4 4 M41 23l4-1 M37 35l4 3 M27 39l1 5 M15 35l-4 5 M10 26l-6 1 M14 14l-4-4"),
    CALM(Color(0xFFE8E2D6),Color(0xFFD9DFD5),Color(0xFFEFE8DC),0.42f,"M3 17Q7 18 9 14Q10 10 14 12Q18 4 23 12Q26 12 28 15 M5 37Q23 40 43 32 M19 24Q24 27 28 22C31 15 37 16 38 22L42 24L38 25C35 33 27 35 19 24Z M28 33l1 3 M31 32l2 3 M25 26q4 3 7-1"),
    SNOW(Color(0xFFD6DEE6),Color(0xFFDCE2E8),Color(0xFFCFD6DF),0.35f,"M24 6v36 M9 15l30 18 M39 15L9 33 M20 10l4 4 4-4 M20 38l4-4 4 4 M12 20l4-1-1-4 M36 28l-4 1 1 4 M36 20l-4-1 1-4 M12 28l4 1-1 4"),
    HURT(Color(0xFFCED5D6),Color(0xFFDCD6CE),Color(0xFFD4C9C2),0.67f,"M19 5C19 11 13 16 15 19Q19 23 20 17Q20 12 19 5Z M32 15C32 19 28 23 29 26Q32 29 33 25Q33 21 32 15Z M25 32C11 32 5 35 8 38C12 43 43 40 42 35Q40 32 34 32 M18 36q6 2 13 0")
}

private val reviewTime=DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA)
private val reviewDateTime=DateTimeFormatter.ofPattern("M月d日 HH:mm",Locale.CHINA)
internal fun reviewTimeLabel(at:Long,now:Long,zone:ZoneId):String {
    val reviewed=Instant.ofEpochMilli(at).atZone(zone)
    val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return reviewed.format(if(reviewed.toLocalDate()==today)reviewTime else reviewDateTime)
}

@Composable internal fun MoodHero(entry:DiaryEntry?,sky:MoodSky?,lastReviewedAt:Long?,now:Long,animateWeather:Boolean=false,onEdit:suspend (String,String)->Boolean){
    val zone=ZoneId.systemDefault()
    val hour=Instant.ofEpochMilli(now).atZone(zone).hour
    val period=when(hour){in 5..10->"清晨";in 11..16->"午后";in 17..19->"薄暮";else->"夜间"}
    val base=Chrome
    val ink=Ink
    var sources by remember(entry?.event?.id){mutableStateOf(false)}
    Box(Modifier.fillMaxWidth().background(base).testTag("mood-hero")){
        if(sky!=null){
            val outline=remember(sky){PathParser().parsePathString(sky.outline).toPath()}
            val phase = weatherPhase(animateWeather)
            Spacer(Modifier.matchParentSize().clipToBounds().weatherWash(sky, base, phase).testTag("weather-wash"))
            Spacer(Modifier.align(Alignment.TopEnd).padding(18.dp).size(28.dp).graphicsLayer {
                val p = phase.value
                when (sky) {
                    MoodSky.HAPPY, MoodSky.SNOW -> rotationZ = p * 360f
                    MoodSky.MISSING -> alpha = .805f + .125f * kotlin.math.sin(p * 12.566371f)
                    MoodSky.CALM -> translationY = kotlin.math.sin(p * 12.566371f) * 2.dp.toPx()
                    MoodSky.HURT -> Unit
                }
            }.drawWithCache {
                if (size.isEmpty()) return@drawWithCache onDrawBehind {}
                val factor = size.width / 48f
                val path = Path().apply {
                    addPath(outline)
                    transform(Matrix().apply { scale(factor, factor) })
                }
                val stroke = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                onDrawBehind { drawPath(path, ink.copy(alpha = .7f), style = stroke) }
            })
        }
        Column(Modifier.fillMaxWidth().animateContentSize().padding(horizontal=22.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Text(period+lastReviewedAt?.let{" · 截至 "+reviewTimeLabel(it,now,zone)}.orEmpty(),color=Muted,style=MaterialTheme.typography.labelSmall)
            if(entry==null){
                Text("此刻很安静",Modifier.padding(vertical=12.dp),fontFamily=FontFamily.Serif,fontSize=23.sp,color=ink)
            }else key(entry.event.id){
                DiaryInk(entry,onEdit){strike,act,enabled->
                    strike(23.sp)
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("源自你说「"+entry.quotes.firstOrNull()?.text.orEmpty()+"」",Modifier.weight(1f)
                            .clickable(enabled){sources=!sources}.padding(vertical=8.dp).testTag("atmosphere-origin"),
                            maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color=Muted,style=MaterialTheme.typography.labelSmall)
                        SoftTextButton({act("correct")},enabled=enabled){Text("记错了",color=Muted,style=MaterialTheme.typography.labelSmall)}
                    }
                    if(sources)DiaryQuotes(entry.quotes,now)
                }
            }
        }
    }
}
