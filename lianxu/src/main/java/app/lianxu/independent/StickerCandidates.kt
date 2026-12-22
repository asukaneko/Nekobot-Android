package app.lianxu.independent

/** One immutable offer per chat attempt. Only the short IDs and labels travel over the wire. */
internal class StickerCandidates private constructor(val entries: Map<String, StickerEntry>) {
    val guide:String by lazy { SendSticker.candidateGuide(this) }
    val byLabel:Map<String, StickerEntry> by lazy { StickerBracketFallback.index(this) }

    companion object {
        fun select(library:List<StickerEntry>,valid:(StickerEntry)->Boolean = { true }):StickerCandidates? {
            val entries=linkedMapOf<String,StickerEntry>()
            for(item in library) if(item.label.isNotBlank() && valid(item)){
                entries["S${entries.size+1}"]=item
            }
            return entries.takeIf{it.isNotEmpty()}?.let(::StickerCandidates)
        }

        fun load(store:Store):StickerCandidates? =
            select(Stickers.list(store.readableDatabase)){Stickers.file(store,it.hash).isFile}
    }
}
