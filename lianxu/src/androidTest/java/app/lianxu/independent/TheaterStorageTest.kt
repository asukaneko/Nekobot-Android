package app.lianxu.independent


import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TheaterStorageTest {
    @Test fun migrationPersistenceIsolationRetryAndAtomicFinish():Unit=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="theater-"+System.nanoTime()+".db"
        try{
            Store(context,name).use{old->
                old.add(listOf(Friend("a","阿星","角色"),Friend("b","小雨","角色")),false)
                old.writableDatabase.apply{
                    execSQL("DROP TABLE theater_messages");execSQL("DROP TABLE theater_sessions");version=25
                }
            }
            Store(context,name).use{store->
                // Reopening an old database must migrate straight to the current schema version (v28).
                assertEquals(28,store.readableDatabase.version)
                val repo=ProcessingRepository(store)
                val theater=TheaterRepository(repo)
                val memory=StoredMemory("main","a",MemoryCategory.STATE_FACT,"日常资料",manual=true,about=MemoryAbout.USER)
                repo.tx{db->
                    for(i in 1..15)repo.saveMemory(db,memory.copy(id="memory-$i",text="记忆$i",createdAt=i.toLong(),core=i<=2))
                }
                // Missing recall state makes an accidental initializing read observable, even with stable counts.
                store.writableDatabase.delete("memory_recall_state",null,null)
                suspend fun mainSnapshot()=repo.read{db->
                    db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND (name IN ('messages','chat_turns','memory_batches','memory_current','memory_recall_state','research_tasks','preferences') OR name LIKE 'companion_%') ORDER BY name",null).use{tables->
                        buildList{
                            while(tables.moveToNext()){
                                add(tables.getString(0))
                                db.rawQuery("SELECT * FROM "+tables.getString(0),null).use{rows->
                                    while(rows.moveToNext())add((0 until rows.columnCount).joinToString("|"){rows.getString(it).orEmpty()})
                                }
                            }
                        }
                    }
                }
                val before=mainSnapshot()
                val a=theater.save("a",TheaterSettings())
                val b=theater.save("b",TheaterSettings())
                assertTrue(theater.material(a).second.isEmpty())
                theater.draft(a.id,"开场草稿")
                val restored=requireNotNull(theater.session("a"))
                val edited=theater.save("a",TheaterSettings("学院","小星",true),restored)
                assertEquals("开场草稿",edited.draft)
                assertEquals(edited,theater.session("a"))
                assertEquals((listOf(2,1)+(15 downTo 6)).map{"记忆$it"},theater.material(edited).second)
                val first=theater.begin(a.id,"入场",null)
                val retry=theater.begin(a.id,first.input,first)
                assertFalse(theater.reply(b.id,retry,"迟到"))
                assertFalse(theater.reply(a.id,first,"过期"))
                assertTrue(theater.reply(a.id,retry,"欢迎"))
                assertFalse(theater.reply(a.id,retry,"重复"))
                theater.draft(a.id,"未发台词")
                assertEquals("未发台词",theater.session("a")!!.draft)
                assertEquals("欢迎",theater.turns(a.id).single().answer)
                assertEquals(before,mainSnapshot())
                assertTrue(runCatching{theater.finish(edited,"  ")}.isFailure)
                assertNotNull(theater.session("a"));assertEquals(1,theater.turns(a.id).size)
                theater.finish(edited,"我们合写了学院故事")
                assertNull(theater.session("a"));assertTrue(theater.turns(a.id).isEmpty())
                assertTrue(runCatching{theater.finish(edited,"双击")}.isFailure)
                assertEquals(1,repo.memories("a").count{"番外故事" in it.tags})
                theater.finish(b,null)
                assertTrue(repo.memories("b").isEmpty())
            }
        }finally{context.deleteDatabase(name)}
    }
}
