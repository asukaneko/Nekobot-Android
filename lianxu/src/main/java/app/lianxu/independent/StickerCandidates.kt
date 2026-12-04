package app.lianxu.independent

import java.util.Locale

/** One immutable offer per chat attempt. Only the short IDs and labels travel over the wire. */
internal class StickerCandidates private constructor(val entries: Map<String, StickerEntry>) {
    companion object {
        private val terms = Regex("[\\p{L}\\p{N}]+")
        private fun words(value:String) = terms.findAll(value.lowercase(Locale.ROOT)).map { it.value }.toList()
        private fun pairs(value:String) = value.windowed(2).filter { pair -> pair.all { it in '\u3400'..'\u9fff' } }
        fun select(library:List<StickerEntry>, input:String, snapshot:String, recent:List<String>,
                   sent:List<String?>, valid:(StickerEntry)->Boolean = { true }): StickerCandidates? {
            val contexts=listOf(input to 5,snapshot to 4,recent.takeLast(2).joinToString(" ") to 1).map { (s,w) ->
                Triple(s.lowercase(Locale.ROOT), words(s).flatMap(::pairs).toSet(), w)
            }
            val frequency=sent.filterNotNull().groupingBy { it }.eachCount()
            val ranked=library.asSequence().filter { it.label.isNotBlank() }.map { item ->
                val tokens=words(item.label)
                val score=contexts.sumOf { (source,bigrams,weight) ->
                    weight*tokens.sumOf { word ->
                        (if(word.length>=2 && word in source) 8 else 0) + pairs(word).distinct().count { it in bigrams }
                    }
                }
                val used=sent.indexOf(item.hash)
                val repeatPenalty=if(used in 0..5) 6-used else 0
                Triple(item,score,score-repeatPenalty)
            }
                .sortedWith(compareByDescending<Triple<StickerEntry,Int,Int>> { it.second>0 }.thenByDescending { it.third }
                    .thenByDescending { frequency[it.first.hash]?:0 })
            val chosen=mutableListOf<StickerEntry>()
            var fallback=0
            for ((item,score,_) in ranked) {
                if (score==0 && (fallback>=2 || chosen.size>=4)) break
                if (!valid(item)) continue
                chosen+=item
                if(score==0) fallback++
                if(chosen.size==8) break
            }
            return chosen.takeIf { it.isNotEmpty() }?.let { StickerCandidates(it.mapIndexed { i,e -> "S${i+1}" to e }.toMap()) }
        }

        fun load(store:Store, turn:ChatTurn, context:ChatLedger.Context):StickerCandidates? {
            val db=store.readableDatabase
            val history=db.rawQuery("""SELECT st.hash FROM chat_turns t
                JOIN messages m ON m.id=t.assistant_message_id
                LEFT JOIN message_stickers st ON st.message_id=m.id AND st.mine=0
                WHERE t.friend_id=? AND t.user_message_id<? AND t.state IN ('COMPLETED','SUPERSEDED')
                AND NOT EXISTS(SELECT 1 FROM message_state ms WHERE ms.message_id=m.id AND ms.deleted=1)
                ORDER BY t.user_message_id DESC LIMIT 20""",arrayOf(turn.friendId,turn.userMessageId.toString())).use { c ->
                buildList { while(c.moveToNext()) add(c.getString(0)) }
            }
            return select(Stickers.list(db),context.input,context.sticker?.label.orEmpty(),
                context.recent.takeLast(2).map { it.searchText },history){Stickers.file(store,it.hash).isFile}
        }
    }
}
