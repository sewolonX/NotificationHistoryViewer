package app.sewolon.notificationhistoryviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryEntryMergeTest {
    @Test
    fun fileFillsMissingMemoryFieldsWithoutChangingOriginal() {
        val memory = HistoryReader.Entry().apply {
            time = 1234
            pkg = "example.app"
            title = ""
            text = "Known text"
            source = "@system-memory"
        }
        val icon = byteArrayOf(1, 2, 3)
        val file = HistoryReader.Entry().apply {
            time = 1234
            pkg = "example.app"
            title = "Recovered title"
            text = "Known text"
            userId = 10
            channelName = "Updates"
            channelId = "updates"
            iconData = icon
            source = "/system/history\n/backup/history"
        }

        val merged = memory.mergeMissingFrom(file)

        assertTrue(memory.matchesFile(file))
        assertEquals("Recovered title", merged.title)
        assertEquals("Known text", merged.text)
        assertEquals(10, merged.userId)
        assertEquals("Updates", merged.channelName)
        assertEquals("updates", merged.channelId)
        assertSame(icon, merged.iconData)
        assertEquals("@system-memory\n/system/history\n/backup/history", merged.source)
        assertEquals("", memory.title)
        assertNull(memory.iconData)
        file.title = "Different title"
        memory.title = "Known title"
        assertFalse(memory.matchesFile(file))
    }
}
