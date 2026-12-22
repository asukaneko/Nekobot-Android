package app.lianxu.independent

import java.util.Locale
import kotlin.math.sqrt

/** Independent local implementation. Weights are engineering defaults, not trained optima. */
internal object MemoryRecall {
    const val SUMMARY_CONTEXT_LIMIT = 32
    const val RELATION_CANDIDATE_LIMIT = 12
    const val ENTRY_LIMIT = 8
    const val LINKS_PER_OPERATION = 3
    const val LINKS_PER_BATCH = 12
    const val STRONG_DIRECT = 0.55
    const val MIN_RELIABILITY = 0.8
    const val MAX_ASSOCIATION_BONUS = 0.20
    const val MAX_HOPS = 2
    const val SECOND_HOP_DECAY = 0.5
    const val MIN_SECOND_HOP_RELEVANCE = 0.10
    private const val ENTRY_WEIGHT = 0.10
    private const val RELIABILITY_WEIGHT = 0.10
    private const val KEYWORD_MAX = 1.0
    private const val DATE_MATCH_BONUS = 1.0
    private val reliabilities=mapOf("explicit_cause" to 0.9,"explicit_reference" to 0.85,"same_event" to 0.8)
    private val maxReliability=reliabilities.values.max()
    val MAX_FIRST_HOP_BONUS=minOf(MAX_ASSOCIATION_BONUS,ENTRY_WEIGHT+RELIABILITY_WEIGHT*maxReliability)
    val MAX_SECOND_HOP_BONUS=SECOND_HOP_DECAY*minOf(MAX_ASSOCIATION_BONUS,ENTRY_WEIGHT+RELIABILITY_WEIGHT*maxReliability*maxReliability)
    val MAX_RAW_SCORE=KEYWORD_MAX+DATE_MATCH_BONUS+maxOf(MAX_FIRST_HOP_BONUS,MAX_SECOND_HOP_BONUS)

    /** Fixed linear scale, not a probability or per-query min/max. Never used for sorting. */
    fun points(raw:Double):Double {
        require(raw.isFinite()&&raw>=0.0&&raw<=MAX_RAW_SCORE)
        return raw/MAX_RAW_SCORE*100.0
    }
    val strongDirectPoints get()=points(STRONG_DIRECT)
    val secondHopRelevancePoints get()=points(MIN_SECOND_HOP_RELEVANCE)
    data class ScorePoints(val total:Double,val direct:Double,val association:Double)

    data class Edge(val friendId:String,val sourceId:String,val sourceVersion:Int,val targetId:String,val targetVersion:Int,
        val kind:String,val reason:String,val quote:String,val targetQuote:String,val batchId:String) {
        val reliability:Double get()=reliabilities[kind]?:0.0
    }
    data class Hit(val memory:StoredMemory,val score:Double,val direct:Double,val via:String?=null,val reason:String="",val path:List<String> = emptyList()) {
        val points get()=ScorePoints(MemoryRecall.points(score),MemoryRecall.points(direct),MemoryRecall.points(score-direct))
    }
    /** Public-facing diagnostic values use the same scale for total, direct and contribution. */
    fun diagnostics(hits:List<Hit>)=hits.map{h->val p=h.points;mapOf("memoryId" to h.memory.id,"totalPoints" to p.total,"directPoints" to p.direct,"associationPoints" to p.association,"path" to h.path)}
    private val date=Regex("(?<!\\d)(\\d{4})[-年/](\\d{1,2})[-月/](\\d{1,2})日?")
    private fun dates(text:String)=date.findAll(text).map{m->m.groupValues.drop(1).map(String::toInt).joinToString("-")}.toSet()
    internal val CHINESE_STOPWORDS = setOf("我们","这个","那个","就是","还是","什么","知道","感觉","可以","没有","一个","不是","然后","但是","因为","所以","有点","觉得","其实","真的","怎么","这样","那样","你们","他们","她们","这些","那些","那种","这种","而且","不过","或者","可能","已经","如果","那么","这么","也是","还有")
    const val ASSOCIATION_SLOTS = 2
    // Android 8 的 ICU 和 JVM 都支持 sc=Han，保留基本区以外的汉字。
    private val wordPattern=Regex("[a-z0-9_]+|[\\p{sc=Han}]+")
    private fun terms(text:String):Map<String,Int> = wordPattern.findAll(text.lowercase(Locale.ROOT)).flatMap { m ->
        val run=m.value
        when {
            run.first().code<=127 -> sequenceOf(run)
            run.length%2==0 && run.chunked(2).all{it in CHINESE_STOPWORDS} -> emptySequence()
            else -> run.windowed(2).asSequence().filterNot { it in CHINESE_STOPWORDS }
        }
    }.groupingBy{it}.eachCount()
    private class Query(text:String){
        private val words=terms(text)
        private val norm=words.values.sumOf{it.toDouble()*it}
        private val days=dates(text)
        fun dateBonus(text:String)=if(days.isNotEmpty()&&dates(text).any{it in days})DATE_MATCH_BONUS else 0.0
        fun relevance(text:String,bonus:Double=dateBonus(text)):Double {
            if(words.isEmpty())return 0.0
            val other=terms(text)
            if(other.isEmpty())return 0.0
            val dot=other.entries.sumOf{(word,n)->n.toDouble()*(words[word]?:0)}
            return (if(dot==0.0)0.0 else dot/sqrt(norm*other.values.sumOf{it.toDouble()*it}))+bonus
        }
    }
    private fun searchText(m:StoredMemory)=m.text+" "+m.tags.joinToString(" ")+" "+m.eventDate.orEmpty()
    fun relevance(query:String,text:String)=Query(query).relevance(text)
    fun direct(query:String,m:StoredMemory)=relevance(query,searchText(m))
    private fun ranked(query:String,existing:List<StoredMemory>):List<Pair<StoredMemory,Double>> {
        val prepared=Query(query)
        return existing.map{it to prepared.relevance(searchText(it))}
    }
    private fun relationCandidates(scored:List<Pair<StoredMemory,Double>>)=scored.filter{it.second>0}
        .sortedWith(compareByDescending<Pair<StoredMemory,Double>>{it.second}.thenBy{it.first.id})
        .take(RELATION_CANDIDATE_LIMIT).map{it.first}
    fun relationCandidates(query:String,existing:List<StoredMemory>)=relationCandidates(ranked(query,existing))
    fun summaryContext(query:String,existing:List<StoredMemory>,targets:Set<SourceRef> = emptySet()):List<StoredMemory>{
        val scored=ranked(query,existing)
        val remaining=scored.sortedWith(compareByDescending<Pair<StoredMemory,Double>>{it.first.manual||it.first.locked}
            .thenByDescending{it.first.core}.thenByDescending{it.second}.thenBy{it.first.id})
        val ranked = (relationCandidates(scored) + remaining.map { it.first }).distinctBy { it.id }
        val (fromBatch, others) = ranked.partition { row -> row.evidence.any { it.source in targets } }
        return (fromBatch + others).take(SUMMARY_CONTEXT_LIMIT)
    }

    /** Callers supply only verified current rows. Score every direct candidate before selecting. */
    fun select(friendId:String,query:String,memories:List<StoredMemory>,edges:List<Edge>,limit:Int,vectors:Map<String,Double> = emptyMap(),
        minDirect:Double=0.0,lastRecalledAt:Map<String,Long> = emptyMap(),now:Long=0L,associationSlots:Int=0,
        available:(StoredMemory)->Boolean = { true }):List<Hit> {
        require(limit>0)
        val valid=memories.filter{it.friendId==friendId&&it.valid&&it.life==MemoryLife.ACTIVE&&(it.expiresAt==null||it.expiresAt>System.currentTimeMillis())}.distinctBy{it.id}.associateBy{it.id}
        val prepared=Query(query)
        fun hybrid(m:StoredMemory):Double {
            val text=searchText(m)
            val dateBonus=prepared.dateBonus(text)
            val lexical=prepared.relevance(text,dateBonus)
            val v=vectors["${m.id}@${m.version}"]?.takeIf{it.isFinite()&&it in 0.0..1.0}?:0.0
            return maxOf((lexical-dateBonus).coerceAtLeast(0.0),v)+dateBonus
        }
        fun cooldownLevel(id:String):Int {
            val last=lastRecalledAt[id]?:return 0
            if(last<=0 || now<last)return 0
            return when(now-last){in 0 until 86_400_000L -> 2; in 86_400_000L until 259_200_000L -> 1; else -> 0}
        }
        val scores=valid.values.associate{it.id to (hybrid(it)-0.06*cooldownLevel(it.id)).coerceAtLeast(0.0)}
        val ranked=valid.values.map{m->val s=scores.getValue(m.id);Hit(m,s,s)}
            .filter{it.direct>0 && it.direct>=minDirect}.sortedWith(compareByDescending<Hit>{it.direct}.thenBy{it.memory.id})
        if(ranked.isEmpty())return emptyList()
        val strong=ranked.filter{!it.memory.core&&it.direct>=STRONG_DIRECT}
        val hits=ranked.filter{!it.memory.core}.associateBy{it.memory.id}.toMutableMap()
        // Validate every edge endpoint before building adjacency; the repository also checks source evidence.
        val adjacent=mutableMapOf<String,MutableList<Pair<StoredMemory,Edge>>>()
        for(edge in edges){
            if(edge.friendId!=friendId||edge.sourceId==edge.targetId||edge.reliability<MIN_RELIABILITY)continue
            val source=valid[edge.sourceId]?:continue;val target=valid[edge.targetId]?:continue
            if(source.version!=edge.sourceVersion||target.version!=edge.targetVersion)continue
            adjacent.getOrPut(source.id){mutableListOf()}.add(target to edge)
            adjacent.getOrPut(target.id){mutableListOf()}.add(source to edge)
        }
        data class Walk(val node:StoredMemory,val ids:List<String>,val reasons:List<String>,val reliability:Double)
        // Roots stay frozen. Enumerate legal paths separately: global visited would discard better routes.
        for(entry in ranked.take(ENTRY_LIMIT)){
            var frontier=listOf(Walk(entry.memory,listOf(entry.memory.id),emptyList(),1.0))
            for(depth in 1..MAX_HOPS){
                val next=mutableListOf<Walk>()
                for(walk in frontier)for((neighbour,edge) in adjacent[walk.node.id].orEmpty()){
                    if(neighbour.id in walk.ids)continue
                    val own=scores.getValue(neighbour.id)
                    val reasonMatch=relevance(query,edge.reason).coerceAtMost(1.0)
                    if(own<=0&&reasonMatch<=0)continue
                    if(depth==2&&maxOf(own,reasonMatch)<MIN_SECOND_HOP_RELEVANCE)continue
                    val reliability=walk.reliability*edge.reliability
                    val decay=if(depth==1)1.0 else SECOND_HOP_DECAY
                    val rawBonus=decay*(ENTRY_WEIGHT*entry.direct.coerceAtMost(1.0)+RELIABILITY_WEIGHT*reliability*reasonMatch).coerceAtMost(MAX_ASSOCIATION_BONUS)
                    val bonus=if(own==0.0)rawBonus*(1.0-0.25*cooldownLevel(neighbour.id)) else rawBonus
                    val path=walk.ids+neighbour.id;val reasons=walk.reasons+edge.reason
                    val candidate=Hit(neighbour,own+bonus,own,entry.memory.id,reasons.joinToString("；"),path)
                    val previous=hits[neighbour.id]
                    // Never accumulate over paths; prefer a shorter path when scores are equal.
                    if(bonus>0 && !neighbour.core&&(previous==null||candidate.score>previous.score||
                            candidate.score==previous.score&&candidate.path.size<previous.path.size))hits[neighbour.id]=candidate
                    if(depth<MAX_HOPS)next+=Walk(neighbour,path,reasons,reliability)
                }
                frontier=next
                if(frontier.isEmpty())break
            }
        }
        val protected=strong.map{it.memory.id}.toSet()
        val rest=hits.values.filter{it.memory.id !in protected}.sortedWith(compareByDescending<Hit>{it.score}.thenByDescending{it.direct}.thenBy{it.memory.id})
        // Strong direct hits come first. A hit without usable text must not consume a slot.
        val selected=if(associationSlots==0)(strong.asSequence()+rest.asSequence()).filter { available(it.memory) }.take(limit).toList() else {
            val main=ranked.asSequence().filter{!it.memory.core && available(it.memory)}.take(limit).toList()
            val used=main.mapTo(mutableSetOf()){it.memory.id}
            main+rest.asSequence().filter{it.via!=null && it.memory.id !in used && available(it.memory)}.take(associationSlots)
        }
        return selected.also{selected->Diagnostics.event("memory.recall.ranked",mapOf("character" to friendId,"query" to Diagnostics.raw(query),"candidate_count" to valid.size,"edge_count" to edges.size,"limit" to limit,"selected" to diagnostics(selected)))}
    }
}

