package app.lianxu.independent

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactWakeAndroidTest {
    @Test fun restoreActionsIncludeBootUpgradeAndScheduledDue() {
        assertEquals(setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, "app.lianxu.CONTACT_DUE"),
            ContactWake.restoreActions)
        assertEquals("lianxu_contact_wake_reconcile", ContactWake.RECONCILE_WORK)
        assertEquals("lianxu_companion:role", ContactWake.roleTag("role"))
    }
}
