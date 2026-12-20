package app.lianxu.independent

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.unit.dp
import java.net.URI

private enum class ReceiptIcon { Recall, Write, Source, Chevron }

@Composable private fun ReceiptGlyph(kind:ReceiptIcon,ink:Color,modifier:Modifier=Modifier) {
    Canvas(modifier.size(if(kind==ReceiptIcon.Chevron)12.dp else 15.dp)) {
        scale(size.width/24f, size.height/24f, Offset.Zero) {
            fun stroke(vararg points:Pair<Int,Int>) {
                val path=Path().apply {
                    moveTo(points.first().first.toFloat(),points.first().second.toFloat())
                    points.drop(1).forEach { (x,y)->lineTo(x.toFloat(),y.toFloat()) }
                }
                drawPath(path,ink,style=Stroke(1.7f,cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
            when(kind) {
                ReceiptIcon.Recall -> { stroke(10 to 4,12 to 10,18 to 12,12 to 14,10 to 20,8 to 14,2 to 12,8 to 10,10 to 4);stroke(18 to 3,18 to 8);stroke(16 to 5,21 to 5) }
                ReceiptIcon.Write -> { stroke(4 to 19,5 to 14,16 to 3,20 to 7,9 to 18,4 to 19);stroke(14 to 5,18 to 9) }
                ReceiptIcon.Source -> stroke(6 to 3,18 to 3,18 to 21,12 to 17,6 to 21,6 to 3)
                ReceiptIcon.Chevron -> stroke(9 to 5,16 to 12,9 to 19)
            }
        }
    }
}

internal fun ChatToolActivity.belowReply() = state !in setOf("running","staged",ChatToolActivity.SUPERSEDED) &&
    (tool in ChatToolActivity.RECALL_TOOLS || tool=="agent_memory_update" ||
        (tool==ResearchRuntime.TOOL && state=="success"))

internal fun visibleReceiptBatches(batches:List<MemoryPill>,hasOtherActivity:Boolean):List<MemoryPill> {
    val positive=batches.filter{it.savedCount>0}.sortedWith(compareBy<MemoryPill>({it.created},{it.batchId}))
    if(positive.isNotEmpty())return positive
    if(hasOtherActivity)return emptyList()
    return batches.take(1)
}

internal class ReplyReceipt(
    val recalls: List<ChatToolActivity>,
    val writes: List<ChatToolActivity>,
    val batches: List<MemoryPill>,
    val sources: List<ResearchEvidence>
) {
    val recalled = recalls.flatMap { it.recallRefs.orEmpty().filterNotNull() }.distinctBy { it.kind to it.id }.size
    val saved = writes.count { it.canOpenMemory } + batches.sumOf { it.savedCount }
    val hasMemory = recalls.isNotEmpty() || writes.isNotEmpty() || batches.isNotEmpty()
    val hasDetails = recalls.isNotEmpty() || writes.any { it.canOpenMemory || it.detail.isNotBlank() } ||
        batches.any { it.savedCount > 0 } || sources.isNotEmpty()
    val isEmpty = !hasMemory && sources.isEmpty()
    /** 真正执行过的回想：跳过和已停止的记录不算命中，也不算没命中。 */
    private val activeRecalls = recalls.filter { it.state != ChatToolActivity.SKIPPED && it.state != ChatToolActivity.STOPPED }
    internal val recallsFound = activeRecalls.isNotEmpty() &&
        activeRecalls.all { it.state=="success" && !it.recallRefs.isNullOrEmpty() && null !in it.recallRefs }
    private val counted = (recalls.isEmpty() || recallsFound) &&
        writes.all { it.canOpenMemory } && batches.all { it.savedCount>0 }

    val summary: String get() {
        if (!hasMemory) return sources.first().title
        if (sources.isEmpty() && writes.isEmpty() && batches.isEmpty()) return if (counted)
            "想起了 $recalled 段回忆" else RecallReceiptGroup(recalls).label()
        if (sources.isEmpty() && recalls.isEmpty()) {
            if (batches.size==1 && writes.isEmpty()) return batches.single().text
            if (batches.isEmpty() && writes.size==1 && !writes.single().canOpenMemory) return writes.single().label()
            if (counted) return "记下了 $saved 件事"
        }
        val kinds = buildList {
            if (recalls.isNotEmpty()) add("回忆")
            if (writes.isNotEmpty() || batches.isNotEmpty()) add(if (saved>0 && counted) "记下" else "记忆记录")
            if (sources.isNotEmpty()) add("来源")
        }
        return kinds.joinToString(" · ")+(if(counted) "（"+(recalled+saved+sources.size)+"）" else "")
    }
}

internal fun replyReceiptWrites(finished:List<ChatToolActivity>):List<ChatToolActivity> {
    val rawWrites=finished.filter { it.tool=="agent_memory_update" }
    val landedOps=rawWrites.filter { it.canOpenMemory && !it.retracts && !it.operation.isNullOrBlank() }
        .map { it.attempt to it.operation!! }.toSet()
    return rawWrites.filterNot { item ->
        item.state=="failed" && !item.retracts && (
            item.operation==ChatToolActivity.PARAM_ERROR_WRITE ||
            item.operation?.startsWith(ChatToolActivity.RETRIED_WRITE_PREFIX)==true &&
                (item.attempt to item.operation.removePrefix(ChatToolActivity.RETRIED_WRITE_PREFIX)) in landedOps
        )
    }
}

@Composable internal fun rememberReplyReceipt(activities:List<ChatToolActivity>,research:ResearchTask?,batches:List<MemoryPill>) =
    remember(activities,research,batches) {
        val finished = activities.filter { it.belowReply() }
        val recalls=finished.filter { it.tool in ChatToolActivity.RECALL_TOOLS }
        val writes=replyReceiptWrites(finished)
        val sources=if (research?.state=="done") ResearchEvidence.decode(research.evidence) else emptyList()
        ReplyReceipt(recalls,writes,
            visibleReceiptBatches(batches,recalls.isNotEmpty()||writes.isNotEmpty()||sources.isNotEmpty()),sources)
    }

@Composable internal fun ReceiptChip(receipt:ReplyReceipt,tag:String,modifier:Modifier=Modifier,onClick:(()->Unit)?) {
    if(receipt.isEmpty)return
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val reduced=rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor==0f
    val scale by animateFloatAsState(if(pressed && !reduced).97f else 1f,if(reduced)snap() else spring(stiffness=460f),label="轻按")
    val dark=Paper.luminance()<.5f
    val ink=if(dark)Color(0xFFD8CEC4) else Color(0xFF574B41)
    val fill=if(dark){if(pressed)Color(0xFF453D36) else Color(0xFF3A332D)}else{if(pressed)Color(0xFFDFD5C8) else Color(0xFFE8E0D6)}
    val icon=when {receipt.recalls.isNotEmpty()->ReceiptIcon.Recall;receipt.hasMemory->ReceiptIcon.Write;else->ReceiptIcon.Source}
    val action=onClick?.takeIf { receipt.hasDetails }
    Row(modifier.scale(scale).clip(RoundedCornerShape(50)).background(fill).then(
        if(action!=null) Modifier.clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=action) else Modifier
    ).testTag(tag).padding(horizontal=10.dp,vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
        ReceiptGlyph(icon,ink)
        Text(receipt.summary,Modifier.weight(1f,fill=false),color=ink,style=MaterialTheme.typography.labelMedium,
            maxLines=if(receipt.sources.isNotEmpty())1 else Int.MAX_VALUE,overflow=TextOverflow.Ellipsis)
        if (!receipt.hasMemory && receipt.sources.size > 1) {
            Text("· 等 ${receipt.sources.size} 处来源", color=ink, style=MaterialTheme.typography.labelMedium,
                maxLines=1, softWrap=false, overflow=TextOverflow.Ellipsis)
        }
        if(action!=null) ReceiptGlyph(ReceiptIcon.Chevron,ink)
    }
}

internal enum class ReceiptTab(val key:String) { WRITE("write"), RECALL("recall"), RECORD("record"), SOURCE("source") }
private data class ReceiptSection(val tab:ReceiptTab,val tabLabel:String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ReplyReceiptSheet(receipt:ReplyReceipt,
    loadRecall:suspend(List<ChatToolActivity>)->List<RecallContentPart>,loadMemory:suspend(String)->StoredMemory?,
    loadBatch:suspend(String)->MemoryPillDetails,ownerId:Any?=null,onDismiss:()->Unit) {
    val windowHeight=with(LocalDensity.current){LocalWindowInfo.current.containerSize.height.toDp()}
    val title=when {
        receipt.sources.isEmpty() -> "这条回复的记忆记录"
        !receipt.hasMemory -> "参考来源（"+receipt.sources.size+"）"
        else -> "这条回复的记忆与来源"
    }
    val hasMemoryGroup=receipt.writes.isNotEmpty()||receipt.batches.isNotEmpty()
    val writesDone=hasMemoryGroup&&receipt.saved>0&&receipt.writes.all{it.canOpenMemory}
    val recallsDone=receipt.recalled>0&&receipt.recallsFound
    val sections=buildList {
        if(hasMemoryGroup)add(ReceiptSection(if(writesDone)ReceiptTab.WRITE else ReceiptTab.RECORD,if(writesDone)"刚记下" else "记忆记录"))
        if(receipt.recalls.isNotEmpty())add(ReceiptSection(ReceiptTab.RECALL,if(recallsDone)"想起的回忆" else "回想记录"))
        if(receipt.sources.isNotEmpty())add(ReceiptSection(ReceiptTab.SOURCE,"参考来源"))
    }
    val defaultTab=when {
        sections.any{it.tab==ReceiptTab.WRITE}->ReceiptTab.WRITE
        sections.any{it.tab==ReceiptTab.RECALL}->ReceiptTab.RECALL
        sections.any{it.tab==ReceiptTab.RECORD}->ReceiptTab.RECORD
        else->ReceiptTab.SOURCE
    }
    var selectedTab by remember(ownerId,sections.map{it.tab}) { mutableStateOf(defaultTab) }
    val activeTab=if(sections.any{it.tab==selectedTab})selectedTab else defaultTab
    val showTabs=sections.size>=2
    ModalBottomSheet(onDismissRequest=onDismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=ChatBarBackground,shape=RoundedCornerShape(topStart=22.dp,topEnd=22.dp),
        dragHandle=null,modifier=Modifier.testTag("receipt-sheet")) {
        Column(Modifier.fillMaxWidth().heightIn(max=windowHeight*.7f).padding(horizontal=18.dp)) {
            Spacer(Modifier.align(Alignment.CenterHorizontally).padding(top=10.dp).size(34.dp,4.dp)
                .background(Muted.copy(alpha=.35f),RoundedCornerShape(50)))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=Ink)
                SoftIconButton(onClick=onDismiss,modifier=Modifier.testTag("receipt-close").semantics{contentDescription="关闭详情"}) {
                    Box(Modifier.size(26.dp).background(Accent,RoundedCornerShape(50)),contentAlignment=Alignment.Center){Text("×",color=Ink,style=MaterialTheme.typography.titleMedium)}
                }
            }
            if(showTabs){
                Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=8.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    sections.forEach{section->
                        val active=section.tab==activeTab
                        Box(Modifier.clip(RoundedCornerShape(50)).background(if(active)Accent else Paper)
                            .border(.5.dp,if(active)Accent else Line,RoundedCornerShape(50))
                            .clickable(role=Role.Tab){selectedTab=section.tab}
                            .testTag("receipt-tab-${section.tab.key}").padding(horizontal=12.dp,vertical=6.dp)) {
                            Text(section.tabLabel,style=MaterialTheme.typography.labelMedium,color=if(active)Ink else Muted,maxLines=1)
                        }
                    }
                }
            }
            key(ownerId,activeTab){
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(activeTab==ReceiptTab.RECALL&&receipt.recalls.isNotEmpty()) {
                        val allFound=recallsDone
                        SectionLabel(if(allFound)"想起的回忆（"+receipt.recalled+"）" else "回想记录")
                        val parts by key(receipt.recalls,loadRecall) { produceState<List<RecallContentPart>?>(null) {
                            value=try { loadRecall(receipt.recalls) } catch(e:CancellationException){throw e}
                            catch(_:Exception){unavailableRecallContents(receipt.recalls)}
                        } }
                        if(parts==null) DetailCard { DetailText("正在读取…") }
                        parts.orEmpty().forEachIndexed { index, part -> DetailCard {
                            when(part) {
                                is RecallContentPart.Text -> FoldableRecallText(part.value,index)
                                is RecallContentPart.Status -> {DetailText(part.value);if(part.detail.isNotBlank())DetailText(part.detail)}
                                RecallContentPart.Deleted -> DetailText("内容已删除")
                                RecallContentPart.Unavailable -> DetailText("详情不可用")
                            }
                        } }
                    }
                    if((activeTab==ReceiptTab.WRITE||activeTab==ReceiptTab.RECORD)&&hasMemoryGroup) {
                        SectionLabel(if(writesDone) "刚记下的事（"+receipt.saved+"）" else "记忆记录")
                        receipt.writes.forEach { item -> DetailCard {
                            if(!item.canOpenMemory) {DetailText(item.label());if(item.detail.isNotBlank())DetailText(item.detail)}
                            else {
                                val memory by key(item.memoryId,loadMemory) {produceState<ChatMemoryPeek>(ChatMemoryPeek.Loading) {
                                    value=try{memoryPeekOf(loadMemory(requireNotNull(item.memoryId)))}catch(e:CancellationException){throw e}catch(_:Exception){ChatMemoryPeek.Unreadable}
                                }}
                                val text=when(val peek=memory) { ChatMemoryPeek.Loading->"正在读取…";ChatMemoryPeek.Deleted->"这条记忆已删除"
                                    ChatMemoryPeek.Unreadable->"暂时读不到这条记忆";is ChatMemoryPeek.Saved->peek.text }
                                Text(text,Modifier.testTag("memory-peek-"+item.id),color=Ink,style=MaterialTheme.typography.bodyMedium)
                            }
                        } }
                        receipt.batches.forEach { pill ->
                            val batch by key(pill.batchId,loadBatch) { produceState<MemoryPillDetails?>(null) {
                                value=try{loadBatch(pill.batchId)}catch(e:CancellationException){throw e}catch(_:Exception){MemoryPillDetails.Unavailable}
                            } }
                            when(val details=batch) {
                                null->DetailCard { DetailText("正在读取…") }
                                MemoryPillDetails.Unavailable->DetailCard { DetailText("详情不可用") }
                                is MemoryPillDetails.Available->if(details.items.isEmpty())DetailCard { DetailText("本次没有新增或更新的记忆") }
                                    else details.items.forEach { row->DetailCard {
                                        if(row.updated){
                                            Row(Modifier.clip(RoundedCornerShape(50)).background(Accent).padding(horizontal = 8.dp, vertical = 2.dp)
                                                .testTag("batch-memory-updated-${row.id}"),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)){
                                                Box(Modifier.size(5.dp).background(GreenText.copy(alpha = 0.75f),CircleShape))
                                                Text("已更新旧记忆",color = GreenText,style = MaterialTheme.typography.labelSmall,maxLines = 1)
                                            }
                                        }
                                        DetailText(row.text ?: "已删除")
                                    } }
                            }
                        }
                    }
                    if(activeTab==ReceiptTab.SOURCE&&receipt.sources.isNotEmpty()) {
                        if(receipt.hasMemory) SectionLabel("参考来源（"+receipt.sources.size+"）")
                        Column(Modifier.fillMaxWidth().testTag("research-sources"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            receipt.sources.forEachIndexed { index, source -> key(source.url) { SourceDetailCard(source, index) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun FoldableRecallText(text:String,index:Int){
    var expanded by remember(text){mutableStateOf(false)}
    var overThreeLines by remember(text){mutableStateOf(false)}
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(text,Modifier.testTag("recall-text-$index"),style=MaterialTheme.typography.bodyMedium,color=Ink,
            maxLines=if(expanded)Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,
            onTextLayout={layout->if(!expanded&&layout.hasVisualOverflow)overThreeLines=true})
        if(overThreeLines) Box(Modifier.testTag("recall-toggle-$index").clip(RoundedCornerShape(50))
            .clickable(role=Role.Button){expanded=!expanded}.minimumInteractiveComponentSize().padding(horizontal=4.dp),contentAlignment=Alignment.Center){
            Text(if(expanded)"收起" else "展开全文",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
        }
    }
}

private val sourceHeading = Regex("""(^|：)[ \t]*#{1,6}[ \t]+""")
private val sourceTableRule = Regex("""\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?""")
private val sourceInline = Regex("""`+([^`]+)`+|(\*\*|__)(?=\S)(.+?)(?<=\S)\2|(?<![a-zA-Z0-9])([*_])(?=\S)(.+?)(?<=\S)\4(?![a-zA-Z0-9])""")

/** Formatting for the receipt sheet only. Stored excerpts, provenance and model inputs keep their original text. */
internal fun sourceDisplayExcerpt(raw: String): String {
    val lines = raw.lineSequence().map(String::trim).toList()
    fun divider(line: String) = '|' in line && sourceTableRule.matches(line)
    var table = false
    return lines.mapIndexedNotNull { index, line ->
        if (divider(line)) {
            table = true
            return@mapIndexedNotNull null
        }
        if ('|' !in line) table = false
        if (line.isEmpty() || line.startsWith("```") && !line.drop(3).contains("```")) return@mapIndexedNotNull null
        val isTableRow = table || line.startsWith('|') || line.endsWith('|') || lines.getOrNull(index+1)?.let(::divider)==true
        val cells = if (isTableRow) line.trim('|').split('|').joinToString(" · ") { it.trim() } else line
        val plain = sourceHeading.replace(cells) { it.groupValues[1] }
        sourceInline.replace(plain) { it.groups[1]?.value ?: it.groups[3]?.value ?: it.groupValues[5] }.replace("`", "")
    }.joinToString("\n")
}

@Composable private fun SourceDetailCard(source: ResearchEvidence, index: Int) {
    val browserLabel="浏览器读正文"
    val browserSource=source.excerpt.startsWith("$browserLabel：")
    val excerpt = remember(source.excerpt) { sourceDisplayExcerpt(source.excerpt.removePrefix("$browserLabel：")) }
    val domain = remember(source.url) { URI(source.url).host.removePrefix("www.") }
    val uri = LocalUriHandler.current
    var expanded by remember(excerpt) { mutableStateOf(false) }
    var overThreeLines by remember(excerpt) { mutableStateOf(false) }
    DetailCard {
        if(browserSource) Text(browserLabel,Modifier.testTag("receipt-browser-source-$index")
            .background(Accent,RoundedCornerShape(50)).padding(horizontal=8.dp,vertical=3.dp),
            color=GreenText,style=MaterialTheme.typography.labelSmall)
        Text(source.title, style=MaterialTheme.typography.titleSmall, color=Ink)
        Text(excerpt, style=MaterialTheme.typography.bodySmall, color=Muted,
            maxLines=if (expanded) Int.MAX_VALUE else 3, overflow=TextOverflow.Ellipsis,
            onTextLayout={ overThreeLines = it.lineCount > 3 || it.hasVisualOverflow })
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                Text("$domain ↗", Modifier.clip(RoundedCornerShape(50)).background(Accent)
                    .clickable(role=Role.Button) { runCatching { uri.openUri(source.url) } }
                    .padding(horizontal=8.dp, vertical=3.dp), maxLines=1, overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.labelSmall, color=MaterialTheme.colorScheme.primary)
            }
            if (overThreeLines) {
                Box(Modifier.testTag("receipt-source-toggle-$index").clip(RoundedCornerShape(50)).clickable(role=Role.Button) { expanded = !expanded }
                    .minimumInteractiveComponentSize().padding(horizontal=4.dp), contentAlignment=Alignment.Center) {
                    Text(if (expanded) "收起" else "展开全文", style=MaterialTheme.typography.labelMedium,
                        color=MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable private fun DetailCard(content:@Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp),color=Paper,border=BorderStroke(.5.dp,Line)) {
        Column(Modifier.padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp),content=content)
    }
}
@Composable private fun SectionLabel(text:String) { Text(text,Modifier.padding(top=4.dp),style=MaterialTheme.typography.labelLarge,color=Muted) }
@Composable private fun DetailText(text:String) { Text(text,style=MaterialTheme.typography.bodyMedium,color=Ink) }
