package app.lianxu.independent

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class KeepsakeTest {
    private val zone=ZoneId.of("Asia/Shanghai")
    private fun volume(id:String)=KeepsakeVolume(Friend(id,id,""))
    @Test fun localDaysRollingWindowAndTotals(){
        val first=volume("甲");val second=volume("乙");val empty=volume("丙")
        val text="见面了🌷"
        listOf("2026-01-01T14:00:00Z","2026-01-01T15:30:00Z","2026-01-01T16:30:00Z").forEach{
            first.record(text,Instant.parse(it).toEpochMilli(),zone)
        }
        second.record("hi",Instant.parse("2026-01-01T14:00:00Z").toEpochMilli(),zone)
        val shelf=KeepsakeShelf(listOf(empty,second,first))
        assertEquals(listOf(first,second,empty),shelf.books)
        assertEquals(3L,first.duration(LocalDate.parse("2026-01-03")))
        assertEquals(2,first.activeDays)
        assertEquals("深夜 22:00 – 01:00",first.peak())
        assertEquals(LocalDate.parse("2026-01-01"),first.busiest?.key)
        assertEquals(2,first.busiest?.value)
        assertEquals(12L,first.characters)
        assertEquals(4L,shelf.messages)
        assertEquals(3L*ConservativeTokens.tokens(text)+ConservativeTokens.tokens("hi"),shelf.tokens)
        assertNull(empty.firstDay);assertNull(empty.peak());assertNull(empty.busiest)
        assertEquals(0L,empty.duration(LocalDate.now(zone)))
    }
    @Test fun priorityChronologyAndGroups(){
        val a=volume("甲");val b=volume("乙")
        for(i in 1..5) a.notes+=KeepsakeNote("","",i.toString(),if(i==1)0 else 1,i.toLong())
        assertEquals(listOf(listOf("1","5","4"),listOf("3","2")),a.groups().map{group->group.map{it.text}})
        val shelf=KeepsakeShelf(listOf(b,a))
        assertEquals(listOf(b,a),shelf.books);assertEquals(5,shelf.memories)
    }
}
