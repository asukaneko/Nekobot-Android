package app.lianxu.independent

import java.sql.DriverManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class StopRemindingTest {
    @Test fun modelRequestCancelsOnlyPendingRemindersAndKeepsTheOriginalSource() {
        val request = "请别再提醒我这件事了"
        val args = JSONObject().put("action", "stop_reminding").put("authorization", "current_direct_request")
            .put("targets", JSONArray().put(21)).put("quote", request)
        val proposal = JointControl.parse(args, request, 1000L, setOf(21L, 22L), null)
        assertEquals("stop_reminding", proposal.control)
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { sql ->
                sql.execute("CREATE TABLE messages(id INTEGER PRIMARY KEY,body TEXT)")
                sql.execute("CREATE TABLE companion_sources(role TEXT,source_id INTEGER,revision INTEGER,proposal TEXT)")
                sql.execute("CREATE TABLE companion_opportunities(id INTEGER PRIMARY KEY,role TEXT,source_id INTEGER,state TEXT)")
                sql.execute("INSERT INTO messages VALUES(21,'周五有面试')")
                sql.execute("INSERT INTO companion_sources VALUES('a',21,1,'面试经历')")
                sql.execute("""INSERT INTO companion_opportunities VALUES
                    (1,'a',21,'queued'), (2,'a',21,'running'), (3,'a',21,'send'),
                    (4,'a',22,'queued'), (5,'b',21,'running'), (6,'a',NULL,'queued')""")
                db.prepareStatement(CompanionRepository.CANCEL_PENDING_REMINDERS).use { update ->
                    update.setString(1, "a")
                    update.setLong(2, proposal.targets.single())
                    assertEquals(2, update.executeUpdate())
                }
                sql.executeQuery("SELECT state FROM companion_opportunities ORDER BY id").use { rows ->
                    val states = buildList { while (rows.next()) add(rows.getString(1)) }
                    assertEquals(listOf("cancelled", "cancelled", "send", "queued", "running", "queued"), states)
                }
                sql.executeQuery("""SELECT m.body,s.proposal FROM companion_sources s JOIN messages m ON m.id=s.source_id
                    WHERE s.role='a' AND s.source_id=21 AND s.revision=1""").use { rows ->
                    val originals = buildList { while (rows.next()) add(rows.getString(1) to rows.getString(2)) }
                    assertEquals(listOf("周五有面试" to "面试经历"), originals)
                }
            }
        }
    }
}
