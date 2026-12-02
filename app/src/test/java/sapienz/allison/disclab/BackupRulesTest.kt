package sapienz.allison.disclab

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Tests that the backup rules keep the exported recordings out of backups and device transfers. */
class BackupRulesTest {
    /**
     * Returns the exclude rules inside the [section] elements of the XML resource [fileName], each
     * as its domain and path separated by a space.
     */
    private fun excludes(fileName: String, section: String): List<String> {
        // The path is relative to the module directory.
        val file = File("src/main/res/xml/$fileName")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val sections = document.getElementsByTagName(section)
        return (0 until sections.length).flatMap { index ->
            val excludes = (sections.item(index) as Element).getElementsByTagName("exclude")
            (0 until excludes.length).map {
                val exclude = excludes.item(it) as Element
                "${exclude.getAttribute("domain")} ${exclude.getAttribute("path")}"
            }
        }
    }

    @Test
    fun recordingsAreLeftOutOfCloudBackupAndDeviceTransfer() {
        assertEquals(listOf("external recordings/"), excludes("data_extraction_rules.xml", "cloud-backup"))
        assertEquals(listOf("external recordings/"), excludes("data_extraction_rules.xml", "device-transfer"))
    }

    @Test
    fun recordingsAreLeftOutOfAutoBackupOnAndroid11AndLower() {
        assertEquals(listOf("external recordings/"), excludes("backup_rules.xml", "full-backup-content"))
    }
}
