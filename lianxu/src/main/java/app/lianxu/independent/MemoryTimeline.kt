package app.lianxu.independent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

/** 记忆来源分组（零数据库迁移）：有聊天原话的一律归「她记下的」，只有纯手写才归「我写的」。 */
internal fun StoredMemory.memoryGroupHers():Boolean=evidence.isNotEmpty()||!manual

/** 记忆在时间线上展示与排序所用的真实发生时间：优先首条有效原话时间，缺省回退记下时间。 */
internal fun StoredMemory.memoryDisplayTime():Long=evidence.firstOrNull()?.sourceAt?:createdAt

internal fun memorySearchTerms(query:String):List<String> =
    query.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}

/** 纯函数快速过滤：0 全部 / 1 ★ 核心 / 2 她记下的 / 3 我写的，再按多关键词 AND 匹配并按展示日期严格倒序。 */
internal fun filterMemories(memories:List<StoredMemory>,filter:Int,query:String):List<StoredMemory> {
    val base=when(filter){
        1->memories.filter{it.core}
        2->memories.filter{it.memoryGroupHers()}
        3->memories.filterNot{it.memoryGroupHers()}
        else->memories
    }
    val terms=memorySearchTerms(query).map{it.lowercase(Locale.ROOT)}
    val matched=if(terms.isEmpty())base else base.filter{m->
        val displayAt=m.memoryDisplayTime()
        val fields=listOf(
            m.text,m.category.label,m.tags.joinToString(" "),
            m.evidence.joinToString(" "){it.quote},
            memoryUiDate(m.createdAt),memoryUiDate(displayAt),memoryTimelineDate(displayAt)
        )
        terms.all{term->fields.any{it.lowercase(Locale.ROOT).contains(term)}}
    }
    return matched.sortedWith(
        compareByDescending<StoredMemory>{it.memoryDisplayTime()}
            .thenByDescending{it.createdAt}
            .thenBy{it.id}
    )
}

/** 纯函数：先按当前 Tab 筛选，再按余弦相似度（>= minScore）倒序取前 limit 条。 */
internal fun semanticSearchResults(
    memories:List<StoredMemory>,filter:Int,scores:Map<String,Double>,
    minScore:Double=0.35,limit:Int=30
):List<Pair<StoredMemory,Double>> {
    val base=when(filter){
        1->memories.filter{it.core}
        2->memories.filter{it.memoryGroupHers()}
        3->memories.filterNot{it.memoryGroupHers()}
        else->memories
    }
    return base.mapNotNull{m->scores["${m.id}@${m.version}"]?.takeIf{it>=minScore}?.let{m to it}}
        .sortedWith(compareByDescending<Pair<StoredMemory,Double>>{it.second}.thenByDescending{it.first.memoryDisplayTime()}.thenBy{it.first.id})
        .take(limit)
}

/** 大小写不敏感的字面量命中区间，合并重叠/相邻区间；正则特殊字符按普通字符处理。 */
internal fun memoryHighlightRanges(text:String,terms:List<String>):List<IntRange> {
    if(text.isEmpty())return emptyList()
    val needles=terms.map{it.trim()}.filter{it.isNotEmpty()}.distinctBy{it.lowercase(Locale.ROOT)}
    if(needles.isEmpty())return emptyList()
    val raw=mutableListOf<IntRange>()
    for(term in needles){
        var from=0
        while(from<=text.length-term.length){
            val at=text.indexOf(term,from,ignoreCase=true)
            if(at<0)break
            raw+=at until at+term.length
            from=at+term.length
        }
    }
    if(raw.isEmpty())return emptyList()
    val merged=mutableListOf<IntRange>()
    for(range in raw.sortedWith(compareBy<IntRange>{it.first}.thenBy{it.last})){
        val last=merged.lastOrNull()
        if(last!=null&&range.first<=last.last+1)merged[merged.lastIndex]=last.first..maxOf(last.last,range.last)
        else merged+=range
    }
    return merged
}

@Composable internal fun MemoryTimeline(
    shown:List<StoredMemory>,all:List<StoredMemory>,edges:List<MemoryRecall.Edge>,
    clarity:Map<String,Double>,pending:Set<String>,list:LazyListState,mineTab:Boolean,editable:Boolean,open:(String)->Unit,
    query:String="",searchTerms:List<String> = memorySearchTerms(query),
    scoreById:Map<String,Double>? = null,
    emptyActionLabel:String? = null,onEmptyAction:(()->Unit)? = null,
    emptyText:String = if(mineTab) "写下希望记住的小事。" else "还没有记下什么，多聊聊吧",
    showCoreDemote:Boolean=false,onDemote:(StoredMemory)->Unit={}
) {
    val dark=MaterialTheme.colorScheme.surface.luminance()<0.5f
    fun tone(light:Long,night:Long)=Color(if(dark)night else light)
    val gold=tone(0xFFB3803B,0xFFDEB274)
    val railColor=tone(0xFFDCD2C3,0xFF3E3830)
    val nodeStroke=tone(0xFFA79C8D,0xFF7D7366)
    val railBg=Chrome
    val scoreBg=if(dark)Color(0xFF283A2E) else Color(0xFFE5F0E7)
    val scoreFg=if(dark)Color(0xFF9ED0AC) else Color(0xFF3F6B4E)
    val highlight=if(dark)Color(0x47DEB274) else Color(0x3DCA924A)
    val byId=remember(all){all.associateBy{it.id}}
    val links=remember(edges){edges.flatMap{listOf(it.sourceId to it.targetId,it.targetId to it.sourceId)}.groupBy({it.first},{it.second})}
    Box(Modifier.fillMaxSize().testTag("memory-timeline")) {
        LazyColumn(Modifier.fillMaxSize().testTag("memory-list"),state=list,
            contentPadding=PaddingValues(top=8.dp,bottom=28.dp)){
            if(shown.isEmpty())item(key="memory-empty"){
                Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=40.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Text(emptyText,Modifier.fillMaxWidth(),color=Muted,style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
                    if(emptyActionLabel!=null&&onEmptyAction!=null)
                        SoftTextButton(onEmptyAction,modifier=Modifier.testTag("memory-semantic-try")){Text(emptyActionLabel,color=GreenText,style=MaterialTheme.typography.labelLarge)}
                }
            }
            itemsIndexed(shown,key={_,it->it.id}){index,m->
                val isFirst=index==0
                val isLast=index==shown.lastIndex
                val dateAt=m.memoryDisplayTime()
                val body=remember(m.text,searchTerms,highlight){
                    val ranges=memoryHighlightRanges(m.text,searchTerms)
                    if(ranges.isEmpty())AnnotatedString(m.text) else buildAnnotatedString {
                        append(m.text)
                        ranges.forEach{range->addStyle(SpanStyle(background=highlight),range.first,range.last+1)}
                    }
                }
                val notes=buildList{
                    if(m.locked)add("已锁定")
                    if(m.id in pending)add("待确认")
                    if(!m.valid)add("来源失效")
                }
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable{open(m.id)}
                        .testTag("memory-${m.id}")
                        .drawBehind {
                            val railX=10.dp.toPx()
                            val dotY=15.dp.toPx()
                            val strokeW=1.35.dp.toPx()
                            val topY=if(isFirst) dotY else 0f
                            val botY=if(isLast) dotY else size.height
                            if(botY>topY) drawLine(railColor,Offset(railX,topY),Offset(railX,botY),strokeWidth=strokeW)
                            val dotR=4.dp.toPx()
                            if(m.core){
                                drawCircle(gold.copy(alpha=.18f),dotR+3.dp.toPx(),Offset(railX,dotY))
                                drawCircle(gold,dotR,Offset(railX,dotY))
                            }else{
                                drawCircle(railBg,dotR,Offset(railX,dotY))
                                drawCircle(nodeStroke,dotR,Offset(railX,dotY),style=Stroke(1.6.dp.toPx()))
                            }
                        }
                        .padding(start=26.dp,end=4.dp,top=6.dp,bottom=16.dp)
                ) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                Text(memoryTimelineDate(dateAt),color=Muted,style=MaterialTheme.typography.labelSmall,maxLines=1)
                                if(m.core)Text("· 核心",color=gold,style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Medium,maxLines=1)
                                if(notes.isNotEmpty())Text("· "+notes.joinToString(" · "),
                                    color=if(!m.valid)MaterialTheme.colorScheme.error else Muted.copy(alpha=.82f),
                                    style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            if(showCoreDemote&&m.core){
                                Box(Modifier.clip(RoundedCornerShape(50)).clickable(enabled=editable,role=Role.Button){onDemote(m)}
                                    .testTag("core-demote-${m.id}").padding(horizontal=8.dp,vertical=2.dp),
                                    contentAlignment=Alignment.Center){
                                    Text("取消核心",color=gold,style=MaterialTheme.typography.labelSmall,maxLines=1)
                                }
                            }
                            scoreById?.get(m.id)?.let{score->
                                Box(Modifier.clip(RoundedCornerShape(50)).background(scoreBg)
                                    .testTag("memory-score-${m.id}").padding(horizontal=7.dp,vertical=2.dp),contentAlignment=Alignment.Center){
                                    Text("${(score*100).roundToInt().coerceIn(0,100)}% 相关",color=scoreFg,style=MaterialTheme.typography.labelSmall,maxLines=1)
                                }
                            }
                        }
                        Text(
                            body,
                            style=MaterialTheme.typography.bodyMedium.copy(
                                fontFamily=FontFamily.Serif,
                                fontSize=15.sp,
                                lineHeight=23.sp
                            ),
                            color=Ink,
                            maxLines=2,
                            overflow=TextOverflow.Ellipsis
                        )
                        links[m.id].orEmpty().distinct().mapNotNull(byId::get).forEach{other->
                            Text("↪ 牵连："+other.text,Modifier.clickable{open(other.id)}.testTag("memory-link-${m.id}-${other.id}").padding(top=2.dp),
                                color=GreenText,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
