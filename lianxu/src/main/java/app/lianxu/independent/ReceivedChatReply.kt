package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase

/** The result of a completed tool loop, separate from the already displayed transcript. */
internal data class ReceivedChatReply(
    val bubbles:List<String>,
    val reasoning:String,
    val contextStamp:String,
    val referencesStamp:String,
    val configStamp:String,
    val companion:CompanionSnapshot,
    val images:ReceivedImageEffects,
    val memory:ReceivedMemoryEffects,
    val recordAccepted:Boolean,
    val replyLayout:String?=null,
    val voiceTarget:VoiceTarget?=null,
    val sticker:StickerSnapshot?=null,
    val followMinutes:Int=0,
    val stickerShown:Boolean=false,
    /** Compact same-turn research source snapshot; null on old receipts and when no source was retrieved. */
    val research:ReceivedResearchSnapshot?=null,
    /** Transient director modifiers per voice segment; only for cold delivery recovery, removed with receipt. */
    val voiceTones:List<String?>?=emptyList(),
    val voiceGuidances:List<Double?>?=emptyList(),
    /** Same-hop tool prose already present in the final bubbles; cleared from receipts in the reply transaction. */
    val absorbedBeforeIds:List<String>?=null,
    /** Runtime same-fact correction proof: failed write activity id -> committed operation digest. */
    val recoveredWrites:Map<String,String>?=null
) {
    companion object {
        fun create(db:SQLiteDatabase){
            db.execSQL("""CREATE TABLE IF NOT EXISTS received_chat_replies(
                turn_id TEXT NOT NULL REFERENCES chat_turns(id) ON DELETE CASCADE,
                attempt INTEGER NOT NULL, companion_epoch INTEGER NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(turn_id,attempt))""")
            // Covers stop, failure, retry and completion regardless of which repository changed the row.
            db.execSQL("""CREATE TRIGGER IF NOT EXISTS discard_received_reply AFTER UPDATE OF state,attempt,source_revision ON chat_turns
                WHEN NEW.state!='PENDING' OR NEW.attempt!=OLD.attempt OR NEW.source_revision!=OLD.source_revision
                BEGIN DELETE FROM received_chat_replies WHERE turn_id=OLD.id; END""")
        }
    }
}

internal data class ReceivedMemoryEffects(val recalls:Map<String,RecallSource>, val at:Long,val rulesStamp:String)
/** Restorable compact source snapshot for a saved inline research reply (summaries only, at most three). */
internal data class ReceivedResearchSnapshot(
    val taskId:String,
    val attempt:Int=0,
    val revision:Long=0,
    val progress:ResearchProgress=ResearchProgress(),
    val sources:List<ResearchEvidence> = emptyList(),
    val stamp:String="",
    val backend:String="",
    val question:String="",
    val steps:Int=0
)
internal data class ReceivedObservation(val ref:ChatImageRef,val revision:Long,val model:String,val text:String)
internal data class ReceivedImageEffects(
    val sensitive:Boolean,val route:String,val revisions:Map<Long,Long>,val used:List<ChatImageRef>,
    val observations:List<ReceivedObservation>,val auxiliaryConfig:String?,val cachedQuestions:List<SourceRef>?=null,val stickerIds:Set<Long>?=null
)
