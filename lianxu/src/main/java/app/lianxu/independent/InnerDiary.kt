package app.lianxu.independent

import androidx.core.database.sqlite.transaction

internal data class DiaryQuote(val text:String,val at:Long)
internal data class DiaryEntry(val event:InnerEvent,val line:String,val quotes:List<DiaryQuote>,val settlement:DiaryQuote?)
internal data class InnerDiary(val atmosphere:DiaryEntry?,val thoughts:List<DiaryEntry>,val traces:List<DiaryEntry>)

internal suspend fun CompanionRepository.diary(role:String)=ProcessingRepository(store).read { db ->
    db.transaction {
        val quotes=mutableMapOf<SourceRef,DiaryQuote>()
        val rows=InnerEvents.validRows(db,role,quotes)
        diaryEntries(rows,quotes,clock())
    }
}

internal fun diaryEntries(rows:List<InnerEvent>,quotes:Map<SourceRef,DiaryQuote>,now:Long):InnerDiary {
    val byId=rows.associateBy { it.id }
    val view=InnerEvents.project(rows,InnerPurpose.NOW,now)
    fun entry(event:InnerEvent):DiaryEntry {
        val settled=event.op=="settle"
        val prior=if(settled)byId[event.previous] else null
        val reason=if(settled)byId[event.id]?.evidence?.firstOrNull()?.let { quotes[it.ref] } else null
        return DiaryEntry(event,prior?.line?:event.line,event.evidence.mapNotNull { quotes[it.ref] },reason)
    }
    return InnerDiary(view.atmosphere?.let(::entry),view.thoughts.map(::entry),view.traces.map(::entry))
}

internal suspend fun CompanionRepository.visibleLegacyCutoff(role:String)=ProcessingRepository(store).read { db ->
    db.rawQuery("SELECT cutoff FROM inner_legacy WHERE role=? AND hidden=0",arrayOf(role)).use { if(it.moveToFirst())it.getLong(0) else null }
}
