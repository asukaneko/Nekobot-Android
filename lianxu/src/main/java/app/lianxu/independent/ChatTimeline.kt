package app.lianxu.independent

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal const val CHAT_TIME_DIVIDER_GAP_MS = 5 * 60_000L
internal data class MessageCluster(val id:Long,val mine:Boolean,val friendId:String,val day:Long,val minute:Long,val messages:List<Message>)
internal sealed interface ChatRow {
    val key:String
    data class Date(val day:Long,val firstId:Long,val created:Long = 0L):ChatRow{override val key="date-$day-$firstId"}
    data class Group(val value:MessageCluster,val showTime:Boolean):ChatRow{override val key="group-${value.id}"}
    /** A committed memory batch, kept in history like any other chat state. */
    data class Pill(val value:MemoryPill):ChatRow{override val key="pill-${value.batchId}"}
}
internal fun clusterMessages(messages:List<Message>,zone:ZoneId=ZoneId.systemDefault(),standalone:Set<Long> = emptySet()):List<MessageCluster> = buildList {
    var dayStart=Long.MAX_VALUE
    var dayEnd=Long.MIN_VALUE
    var cachedDay=0L
    messages.forEach {message->
        val minute=message.created/60000
        val day=if(message.created in dayStart until dayEnd) cachedDay else {
            val localDate=Instant.ofEpochMilli(message.created).atZone(zone).toLocalDate()
            dayStart=localDate.atStartOfDay(zone).toInstant().toEpochMilli()
            dayEnd=localDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            localDate.toEpochDay().also{cachedDay=it}
        }
        val old=lastOrNull()
        val separateRoleSticker=!message.mine && (message.sticker!=null || old?.messages?.lastOrNull()?.sticker!=null)
        if(message.id !in standalone && old?.messages?.lastOrNull()?.id !in standalone && !separateRoleSticker&&old!=null&&old.friendId==message.friendId&&old.mine==message.mine&&old.minute==minute&&old.day==day){removeAt(lastIndex);add(old.copy(messages=old.messages+message))}
        else add(MessageCluster(message.id,message.mine,message.friendId,day,minute,listOf(message)))
    }
}
internal fun chatTimeline(messages:List<Message>,pills:List<MemoryPill> = emptyList(),standalone:Set<Long> = emptySet()):List<ChatRow> = buildList {
    val visible=messages.filterNot{it.deleted}
    val groups=clusterMessages(visible,standalone=standalone)
    // Defensive: a batch id is unique in storage, and a duplicated input may never repeat a list key.
    val orderedPills=pills.distinctBy{it.batchId}
    // A deleted old anchor falls back to the latest visible message at or before it; a batch older than
    // every visible message stays before the first message instead of sinking below the newest reply.
    val anchors=linkedMapOf<String,Long>()
    val leading=mutableListOf<MemoryPill>()
    if(visible.isNotEmpty()){
        for(pill in orderedPills){
            val fallback=visible.filter{it.id<=pill.afterMessageId}.maxOfOrNull{it.id}
            if(fallback!=null)anchors[pill.batchId]=fallback else leading+=pill
        }
    }
    leading.forEach{add(ChatRow.Pill(it))}
    val remaining=orderedPills.filter{it.batchId in anchors}.toMutableList()
    groups.forEachIndexed {index,group->
        val previous=groups.getOrNull(index-1)
        val firstAt=group.messages.first().created
        if(previous==null||previous.day!=group.day||firstAt-previous.messages.last().created>=CHAT_TIME_DIVIDER_GAP_MS)
            add(ChatRow.Date(group.day,group.id,firstAt))
        val showTime=previous==null||previous.minute!=group.minute
        // A pill is a boundary inside the merged group: later same-side messages must stay after it.
        // Stable sort by position inside the group: out-of-order input pills never rewind `start`.
        val anchored=remaining.mapNotNull{p->
            val at=group.messages.indexOfFirst{it.id==anchors.getValue(p.batchId)}
            if(at>=0)at to p else null
        }.sortedBy{it.first}
        if(anchored.isEmpty()){add(ChatRow.Group(group,showTime));return@forEachIndexed}
        var start=0;var firstPart=true
        anchored.forEach{(at,p)->
            if(at>=start){
                add(ChatRow.Group(group.copy(id=group.messages[start].id,messages=group.messages.subList(start,at+1).toList()),showTime&&firstPart))
                firstPart=false
            }
            add(ChatRow.Pill(p));remaining.remove(p);start=at+1
        }
        if(start<group.messages.size)add(ChatRow.Group(group.copy(id=group.messages[start].id,messages=group.messages.subList(start,group.messages.size).toList()),false))
    }
    // With no visible message left, committed batches are still kept; the list is empty, so they are the timeline.
    remaining.forEach{add(ChatRow.Pill(it))}
    if(visible.isEmpty())orderedPills.forEach{add(ChatRow.Pill(it))}
}
internal fun formatChatTimeDivider(created:Long,today:LocalDate=LocalDate.now(),zone:ZoneId=ZoneId.systemDefault()):String {
    val local=Instant.ofEpochMilli(created).atZone(zone)
    val date=local.toLocalDate()
    val time=local.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when{
        date==today->time
        date==today.minusDays(1)->"昨天 $time"
        date.year==today.year->"${date.monthValue}月${date.dayOfMonth}日 $time"
        else->"${date.year}年${date.monthValue}月${date.dayOfMonth}日 $time"
    }
}
