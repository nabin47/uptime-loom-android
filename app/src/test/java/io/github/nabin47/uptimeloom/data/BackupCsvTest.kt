package io.github.nabin47.uptimeloom.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupCsvTest {
    @Test fun splitsQuotedFields() {
        assertEquals(
            listOf("2026-11-30", "MON", "auto", "2026-11-30 08:26", "2026-11-30 08:35", "0.15", "IUBAT", "class, room 4 \"B\""),
            Backup.parseCsvLine("2026-11-30,MON,auto,2026-11-30 08:26,2026-11-30 08:35,0.15,\"IUBAT\",\"class, room 4 \"\"B\"\"\""),
        )
    }

    @Test fun emptyTrailingFields() {
        assertEquals(listOf("2026-11-29", "SUN", "day off", "", "", "", "", ""), Backup.parseCsvLine("2026-11-29,SUN,day off,,,,,\"\""))
    }
}
