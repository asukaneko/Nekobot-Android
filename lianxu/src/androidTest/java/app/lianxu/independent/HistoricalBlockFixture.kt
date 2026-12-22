package app.lianxu.independent

/** Reconstruct a previously withdrawn source to test read-only legacy data. */
internal suspend fun CompanionRepository.forget(role:String,id:Long){
    val repo=ProcessingRepository(store)
    repo.tx { db ->
        require(db.rawQuery("SELECT 1 FROM messages WHERE id=? AND friend_id=?",arrayOf(id.toString(),role)).use{it.moveToFirst()})
        db.execSQL("INSERT OR IGNORE INTO companion_blocks(role,source_id) VALUES(?,?)",arrayOf<Any>(role,id))
        db.execSQL("DELETE FROM companion_vectors WHERE role=? AND source_id=?",arrayOf<Any>(role,id))
        // Locks protect ordinary editing, not a user's withdrawal of AI-use permission.
        val affected=mutableSetOf<String>()
        repo.memories(db,role).forEach{m->
            if(m.evidence.any{e->(e.source.characterId==role&&e.source.turnId==id)||(e.image?.imageSource?.characterId==role&&e.image?.imageSource?.turnId==id)}){
                affected.add(m.id)
                if(m.valid)repo.saveMemory(db,m.copy(version=m.version+1,valid=false))
            }
        }
        repo.candidates(db,role).filter{it.targetId in affected||it.proposed.evidence.any{e->(e.source.characterId==role&&e.source.turnId==id)||(e.image?.imageSource?.characterId==role&&e.image?.imageSource?.turnId==id)}}.forEach{repo.invalidateCandidate(db,role,it.id)}
        CompanionRepository.bump(db,role)
        relationship(db,role)
        }
}
