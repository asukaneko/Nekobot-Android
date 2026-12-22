package app.lianxu.independent

import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Test

/** Executes the same read-only query as ChatLedger against an in-memory SQLite database. */
class RecentProactiveQueryTest {
    @Test fun retirementIsRoleAndRevisionScopedAndKeepsOriginalMessages() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { sql ->
                listOf(
                    "CREATE TABLE memory_retired(friend_id TEXT, source_user_id INTEGER, source_version INTEGER)",
                    "CREATE TABLE chat_turns(friend_id TEXT,user_message_id INTEGER,assistant_message_id INTEGER,source_revision INTEGER)",
                    "CREATE TABLE messages(id INTEGER PRIMARY KEY,friend_id TEXT,body TEXT,mine INTEGER,created INTEGER)",
                    "CREATE TABLE companion_receipts(message_id INTEGER,opportunity_id TEXT)",
                    "CREATE TABLE companion_opportunities(id TEXT,source_id INTEGER,revision INTEGER,kind TEXT DEFAULT 'history')",
                    "CREATE TABLE message_state(message_id INTEGER,deleted INTEGER)",
                    "INSERT INTO chat_turns VALUES ('a',1,3,1),('b',5,NULL,1)",
                    "INSERT INTO companion_opportunities (id,source_id,revision) VALUES ('old',NULL,1),('linked',1,1),('fresh',NULL,1),('other',NULL,1)",
                    "INSERT INTO companion_receipts VALUES (2,'old'),(4,'linked'),(6,'fresh'),(7,'other')",
                    "INSERT INTO messages VALUES (2,'a','old',0,1),(4,'a','linked',0,2),(6,'a','fresh',0,3),(7,'b','other',0,4)"
                ).forEach { sql.execute(it) }
                fun recent(role: String) = db.prepareStatement(ChatLedger.RECENT_PROACTIVE).use { query ->
                    query.setString(1,role)
                    query.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.getString("body")) } }
                }
                assertEquals(listOf("old","linked","fresh"),recent("a"))
                sql.execute("INSERT INTO memory_retired VALUES ('a',1,1)")
                assertEquals(listOf("fresh"),recent("a"))
                assertEquals(listOf("other"),recent("b"))
                sql.execute("UPDATE chat_turns SET source_revision=2 WHERE friend_id='a'")
                assertEquals(listOf("old","fresh"),recent("a"))
                sql.executeQuery("SELECT COUNT(*) FROM messages").use { it.next(); assertEquals(4,it.getInt(1)) }
            }
        }
    }
}
