package app.lianxu.independent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun MemoryTimeline(shown:List<StoredMemory>,all:List<StoredMemory>,edges:List<MemoryRecall.Edge>,
    clarity:Map<String,Double>,pending:Set<String>,list:LazyListState,manual:Boolean,editable:Boolean,add:()->Unit,open:(String)->Unit) {
    val gold=MaterialTheme.colorScheme.tertiary
    val byId=remember(all){all.associateBy{it.id}}
    val links=remember(edges){edges.flatMap{listOf(it.sourceId to it.targetId,it.targetId to it.sourceId)}.groupBy({it.first},{it.second})}
    Box(Modifier.fillMaxSize().testTag("memory-timeline")) {
        LazyColumn(Modifier.fillMaxSize().testTag("memory-list"),state=list){
            if(manual)item{TextButton(add,enabled=editable,modifier=Modifier.testTag("memory-add")){Text("＋ 写一条想让她记住的事")}}
            if(shown.isEmpty())item{Text(if(manual)"写下希望她记住的小事。" else "还没有记下什么，多聊聊吧",Modifier.padding(vertical=32.dp),color=Muted)}
            items(shown,key={it.id}){m->
                val strength=((clarity[m.id]?:100.0)/100).toFloat().coerceIn(0f,1f)
                val ink=lerp(Muted,Ink,if(m.core)1f else strength)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)){
                    Canvas(Modifier.width(16.dp).fillMaxHeight()){
                        val center=Offset(8.dp.toPx(),22.dp.toPx())
                        drawLine(gold.copy(alpha=.53f),Offset(center.x,0f),Offset(center.x,size.height),1.dp.toPx())
                        if(m.core)drawCircle(Brush.radialGradient(listOf(gold.copy(alpha=.55f),gold.copy(alpha=0f)),center,14.dp.toPx()),14.dp.toPx(),center)
                        drawCircle(if(m.core)gold else ink,(if(m.core)5f else 2f+strength*2f).dp.toPx(),center)
                    }
                    val date=java.time.Instant.ofEpochMilli(m.createdAt).atZone(java.time.ZoneId.systemDefault())
                    Column(Modifier.padding(top=10.dp,end=8.dp)) {
                        Text("%02d".format(date.dayOfMonth),style=MaterialTheme.typography.titleSmall,color=Ink)
                        Text("${date.monthValue}月",style=MaterialTheme.typography.labelSmall,color=Muted)
                    }
                    Column(Modifier.weight(1f).padding(vertical=5.dp).background(Paper,backupPanel).padding(12.dp)){
                        Column(Modifier.fillMaxWidth().clickable{open(m.id)}.testTag("memory-${m.id}")){
                            val origin=m.evidence.firstOrNull()?.let { "来自 ${memoryUiDate(it.sourceAt)} 的聊天" }
                                ?: "记于 ${memoryUiDate(m.createdAt)}"
                            Text(origin,color=Muted,style=MaterialTheme.typography.labelSmall)
                            Text(m.text,Modifier.padding(vertical=5.dp),color=ink,fontFamily=FontFamily.Serif,style=MaterialTheme.typography.bodyLarge,maxLines=4,overflow=TextOverflow.Ellipsis)
                        }
                        val labels=listOfNotNull("有待确认提案".takeIf { m.id in pending }, "锁定".takeIf { m.locked },
                            "核心".takeIf { m.core }, when { !m.valid -> "来源已失效"; m.manual && m.evidence.isNotEmpty() -> "已人工确认"; m.manual -> "手动记录"; else -> "角色记忆" })
                        if(labels.isNotEmpty()) Text(labels.joinToString(" · "),Modifier.background(Chrome,backupPanel).padding(horizontal=7.dp,vertical=2.dp),
                            style=MaterialTheme.typography.labelSmall,color=Muted)
                        links[m.id].orEmpty().distinct().mapNotNull(byId::get).forEach{other->
                            Text("↪ 牵连："+other.text,Modifier.clickable{open(other.id)}.testTag("memory-link-${m.id}-${other.id}").padding(vertical=6.dp),
                                color=GreenText,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Canvas(Modifier.width(16.dp).fillMaxHeight()){
            val positions=list.layoutInfo.visibleItemsInfo.associate{it.key to (it.offset+22.dp.toPx())}
            val x=8.dp.toPx()
            edges.forEach{edge->
                val a=positions[edge.sourceId]?:return@forEach
                val b=positions[edge.targetId]?:return@forEach
                drawPath(Path().apply{moveTo(x,a);cubicTo(0f,a,0f,b,x,b)},gold.copy(alpha=.64f),style=Stroke(1.dp.toPx()))
            }
        }
    }
}
