package app.lianxu.independent

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class KeepsakeNote(val date: String, val category: String, val text: String, val priority: Int, val at: Long)
internal class KeepsakeVolume(val friend: Friend) {
    private val days = sortedMapOf<LocalDate, Int>()
    private val hours = IntArray(24)
    var firstCreated: Long? = null; private set
    var messages = 0L; private set
    var tokens = 0L; private set
    var characters = 0L; private set
    val notes = mutableListOf<KeepsakeNote>()
    val firstDay get() = days.keys.firstOrNull()
    val activeDays get() = days.size
    val busiest get() = days.maxByOrNull { it.value }
    fun duration(today: LocalDate) = firstDay?.let { (ChronoUnit.DAYS.between(it,today)+1).coerceAtLeast(1) } ?: 0
    fun record(body: String, created: Long, zone: ZoneId) {
        firstCreated = minOf(firstCreated ?: created,created)
        val local = Instant.ofEpochMilli(created).atZone(zone)
        days.merge(local.toLocalDate(),1,Int::plus)
        hours[local.hour]++
        messages++
        tokens += ConservativeTokens.tokens(body)
        characters += body.codePointCount(0,body.length)
    }
    fun peak(): String? {
        if (messages == 0L) return null
        val start = hours.indices.filter { hours[it]>0 }.maxBy { h -> (0..2).sumOf { hours[(h+it)%24] } }
        val period = when(start) { in 0..4 -> "凌晨"; in 5..8 -> "清晨"; in 9..11 -> "上午"; in 12..17 -> "午后"; in 18..21 -> "夜晚"; else -> "深夜" }
        return String.format(Locale.ROOT,"%s %02d:00 – %02d:00",period,start,(start+3)%24)
    }
    fun groups() = notes.sortedWith(compareBy<KeepsakeNote>{it.priority}.thenByDescending{it.at}).chunked(3)
}
internal class KeepsakeShelf(volumes: List<KeepsakeVolume>) {
    val books = volumes.sortedByDescending { it.messages }
    val messages = books.sumOf { it.messages }
    val tokens = books.sumOf { it.tokens }
    val memories = books.sumOf { it.notes.size }
}
internal object KeepsakeRepository {
    suspend fun load(repo: ProcessingRepository, zone: ZoneId): KeepsakeShelf = repo.read { db ->
        val books = linkedMapOf<String,KeepsakeVolume>()
        db.rawQuery("SELECT id,name,bio FROM friends ORDER BY rowid",null).use { c ->
            while(c.moveToNext()) {
                val friend = Friend(c.getString(0),c.getString(1),c.getString(2))
                books[friend.id] = KeepsakeVolume(friend)
            }
        }
        db.rawQuery("""SELECT m.friend_id,m.body,m.created FROM messages m
            LEFT JOIN message_state s ON s.message_id=m.id WHERE coalesce(s.deleted,0)=0""",null).use { c ->
            while(c.moveToNext()) books[c.getString(0)]?.record(c.getString(1),c.getLong(2),zone)
        }
        db.rawQuery("SELECT friend_id,json FROM memory_current WHERE valid=1 ORDER BY id",null).use { c ->
            while(c.moveToNext()) {
                val m = runCatching { StoredMemory.from(JSONObject(c.getString(1))) }.getOrNull() ?: continue
                if(m.userDeleted) continue
                val at = m.createdAt.takeIf { m.createdAtStored || m.evidence.isNotEmpty() }
                val date = m.eventDate ?: m.dateExpression ?: at?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }.orEmpty()
                val priority = when { m.core -> 0; m.category in setOf(MemoryCategory.EXPERIENCE_MEMORY,MemoryCategory.EXPERIENCE) -> 1; else -> 2 }
                books[c.getString(0)]?.notes?.add(KeepsakeNote(date,m.category.label,m.text.take(100),priority,at ?: 0))
            }
        }
        KeepsakeShelf(books.values.toList())
    }
}
