package app.lianxu.independent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable internal fun OnGuideResume(refresh: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(refresh)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) current() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

internal val GuideWarning: Color @Composable get() = if (Paper.luminance() < .5f) Color(0xFFD9695B) else Color(0xFFC85245)
internal data class GuideSteps(val brand: String, val lines: List<String>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun SystemGuideSheet(
    title: String, subtitle: String, status: String, ready: Boolean, steps: GuideSteps,
    sheetTag: String, closeTag: String, primary: String, primaryTag: String,
    close: () -> Unit, onPrimary: () -> Unit, secondary: @Composable () -> Unit
) {
    val dark = Paper.luminance() < .5f
    val greenTint = if (dark) Color(0xFF283A2E) else Color(0xFFE5F0E7)
    val warnTint = if (dark) Color(0xFF3D2623) else Color(0xFFF9E8E5)
    val tone = if (ready) GreenText else GuideWarning
    ModalBottomSheet(onDismissRequest=close, containerColor=Paper,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true), modifier=Modifier.testTag(sheetTag)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=20.dp,end=20.dp,bottom=22.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(title,style=MaterialTheme.typography.titleLarge,color=Ink)
                    Text(subtitle,style=MaterialTheme.typography.bodySmall,color=Muted)
                }
                SoftIconButton(close, Modifier.size(36.dp).background(Chrome,CircleShape).testTag(closeTag).semantics { contentDescription="关闭" }) {
                    Text("×",style=MaterialTheme.typography.titleLarge,color=Ink)
                }
            }
            Row(Modifier.background(if(ready) greenTint else warnTint,CircleShape).padding(horizontal=12.dp,vertical=6.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                Spacer(Modifier.size(6.dp).background(tone,CircleShape))
                Text(status,color=tone,style=MaterialTheme.typography.labelMedium)
            }
            val shape=RoundedCornerShape(16.dp)
            Column(Modifier.fillMaxWidth().background(Chrome,shape).border(.5.dp,Line,shape).padding(14.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("只需核对 2 处系统开关",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=Ink)
                    Text("已适配：${steps.brand}",style=MaterialTheme.typography.bodySmall,color=Muted)
                }
                steps.lines.forEachIndexed { index, line ->
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(20.dp).background(greenTint,RoundedCornerShape(6.dp)),contentAlignment=Alignment.Center) {
                            Text((index+1).toString(),style=MaterialTheme.typography.labelMedium,color=GreenText,fontWeight=FontWeight.Bold)
                        }
                        val ink=Ink
                        Text(buildAnnotatedString {
                            append(line)
                            Regex("「[^」]+」|耗电管理|允许后台运行|后台使用限制|休眠应用列表|自动管理").findAll(line).forEach { addStyle(SpanStyle(color=ink,fontWeight=FontWeight.SemiBold),it.range.first,it.range.last+1) }
                        },style=MaterialTheme.typography.bodyMedium,color=Muted)
                    }
                }
                HorizontalDivider(color=Line,thickness=.5.dp)
                Text("不同系统版本的开关名称可能略有差异",style=MaterialTheme.typography.bodySmall,color=Muted)
            }
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                SoftButton(onPrimary,Modifier.fillMaxWidth().heightIn(min=48.dp).testTag(primaryTag),shape=RoundedCornerShape(15.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=if(dark) Color(0xFF588A69) else Color(0xFF3F6B4E),contentColor=Color(0xFFFFFDF9))) {
                    Text(primary,fontWeight=FontWeight.SemiBold)
                }
                secondary()
            }
        }
    }
}

@Composable internal fun GuideSecondary(label:String,modifier:Modifier=Modifier,enabled:Boolean=true,click:()->Unit) {
    SoftOutlinedButton(click,modifier.heightIn(min=44.dp),enabled=enabled,shape=RoundedCornerShape(13.dp),
        border=BorderStroke(1.dp,Line),colors=ButtonDefaults.outlinedButtonColors(containerColor=Paper,contentColor=Ink)) { Text(label) }
}
