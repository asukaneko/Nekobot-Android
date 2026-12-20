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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

/** 记忆来源分组（零数据库迁移）：有聊天原话的一律归「她记下的」，只有纯手写才归「我写的」。 */
internal fun StoredMemory.memoryGroupHers():Boolean=evidence.isNotEmpty()||!manual

internal fun memorySearchTerms(query:String):List<String> =
    query.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}

/** 纯函数快速过滤：0 全部 / 1 ★ 核心 / 2 她记下的 / 3 我写的，再按多关键词 AND 匹配并倒序。 */
internal fun filterMemories(memories:List<StoredMemory>,filter:Int,query:String):List<StoredMemory> {
    val base=when(filter){
        1->memories.filter{it.core}
        2->memories.filter{it.memoryGroupHers()}
        3->memories.filterNot{it.memoryGroupHers()}
        else->memories
    }
    val terms=memorySearchTerms(query).map{it.lowercase(Locale.ROOT)}
    val matched=if(terms.isEmpty())base else base.filter{m->
        val displayAt=m.evidence.firstOrNull()?.sourceAt?:m.createdAt
        val fields=listOf(m.text,m.category.label,m.tags.joinToString(" "),m.evidence.joinToString(" "){it.quote},memoryUiDate(m.createdAt),memoryUiDate(displayAt))
        terms.all{term->fields.any{it.lowercase(Locale.ROOT).contains(term)}}
    }
    return matched.sortedByDescending{it.createdAt}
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
        .sortedWith(compareByDescending<Pair<StoredMemory,Double>>{it.second}.thenByDescending{it.first.createdAt}.thenBy{it.first.id})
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
    val gold=tone(0xFFA67B3E,0xFFDEB274)
    val scoreBg=if(dark)Color(0xFF283A2E) else Color(0xFFE5F0E7)
    val scoreFg=if(dark)Color(0xFF9ED0AC) else Color(0xFF3F6B4E)
    val highlight=if(dark)Color(0x47DEB274) else Color(0x3DCA924A)
    val byId=remember(all){all.associateBy{it.id}}
    val links=remember(edges){edges.flatMap{listOf(it.sourceId to it.targetId,it.targetId to it.sourceId)}.groupBy({it.first},{it.second})}
    Box(Modifier.fillMaxSize().testTag("memory-timeline")) {
        LazyColumn(Modifier.fillMaxSize().testTag("memory-list"),state=list,
            contentPadding=PaddingValues(top=4.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            if(shown.isEmpty())item(key="memory-empty"){
                Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=40.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Text(emptyText,Modifier.fillMaxWidth(),color=Muted,style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
                    if(emptyActionLabel!=null&&onEmptyAction!=null)
                        SoftTextButton(onEmptyAction,modifier=Modifier.testTag("memory-semantic-try")){Text(emptyActionLabel,color=GreenText,style=MaterialTheme.typography.labelLarge)}
                }
            }
            items(shown,key={it.id}){m->
                val dateAt=m.evidence.firstOrNull()?.sourceAt?:m.createdAt
                val body=remember(m.text,searchTerms,highlight){
                    val ranges=memoryHighlightRanges(m.text,searchTerms)
                    if(ranges.isEmpty())AnnotatedString(m.text) else buildAnnotatedString {
                        append(m.text)
                        ranges.forEach{range->addStyle(SpanStyle(background=highlight),range.first,range.last+1)}
                    }
                }
                val notes=buildList{
                    if(m.locked)add("· 已锁定")
                    if(m.id in pending)add("· 待确认")
                    if(!m.valid)add("· 来源失效")
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Paper)
                    .clickable{open(m.id)}.testTag("memory-${m.id}").padding(horizontal=14.dp,vertical=12.dp)){
                    Text(body,style=MaterialTheme.typography.bodyLarge.copy(fontFamily=FontFamily.Serif),
                        color=Ink,maxLines=4,overflow=TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            if(m.core)Text("★ 核心",color=gold,style=MaterialTheme.typography.labelSmall,maxLines=1)
                            Text(m.category.label,Modifier.weight(1f,fill=false),color=Muted,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(notes.isNotEmpty())Text(notes.joinToString(" "),color=if(!m.valid)MaterialTheme.colorScheme.error else Muted,
                                style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        if(showCoreDemote&&m.core){
                            Box(Modifier.clip(RoundedCornerShape(50)).clickable(enabled=editable,role=Role.Button){onDemote(m)}
                                .testTag("core-demote-${m.id}").padding(horizontal=8.dp,vertical=4.dp),
                                contentAlignment=Alignment.Center){
                                Text("取消核心",color=gold,style=MaterialTheme.typography.labelSmall,maxLines=1)
                            }
                        }
                        scoreById?.get(m.id)?.let{score->
                            Box(Modifier.clip(RoundedCornerShape(50)).background(scoreBg)
                                .testTag("memory-score-${m.id}").padding(horizontal=7.dp,vertical=3.dp),contentAlignment=Alignment.Center){
                                Text("${(score*100).roundToInt().coerceIn(0,100)}% 相关",color=scoreFg,style=MaterialTheme.typography.labelSmall,maxLines=1)
                            }
                        }
                        Text(memoryUiDate(dateAt),color=Muted,style=MaterialTheme.typography.labelSmall,maxLines=1)
                    }
                    links[m.id].orEmpty().distinct().mapNotNull(byId::get).forEach{other->
                        Text("↪ 牵连："+other.text,Modifier.clickable{open(other.id)}.testTag("memory-link-${m.id}-${other.id}").padding(top=6.dp),
                            color=GreenText,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
