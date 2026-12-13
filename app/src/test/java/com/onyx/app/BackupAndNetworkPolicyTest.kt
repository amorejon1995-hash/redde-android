package com.onyx.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * **The backup and network policies, as files (1.3.122).**
 *
 * PR #2 (Claude, `claude/respaldo`) ruled that conversations and the
 * Goals/Lists cache never leave the phone in a backup; its integration here
 * completed the ruling where the app actually keeps those things — the
 * conversations are a **file** (`conversations.json`) and the drafts a
 * preference file (`onyx_drafts.xml`), neither of which the PR's
 * `database` exclude would have reached (this app keeps no database).
 * And the same slice blocks cleartext HTTP everywhere but the loopback, by
 * the owner's decision. Both policies live in these XML files and nowhere
 * else, so the files are what the tests read.
 */
class BackupAndNetworkPolicyTest {

    private fun source(path: String): File =
        listOf(File(path), File("../$path")).first { it.isFile }

    private fun excludes(name: String): List<Pair<String, String?>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(source("app/src/main/res/xml/$name"))
        val nodes = doc.getElementsByTagName("exclude")
        return (0 until nodes.length).map { i ->
            val el = nodes.item(i) as Element
            el.getAttribute("domain") to el.getAttribute("path").ifEmpty { null }
        }
    }

    @Test
    fun `the backup rules keep the conversations, the drafts and the goals cache on the phone`() {
        val rules = excludes("backup_rules.xml")
        assertTrue("conversations file excluded", ("file" to "conversations.json") in rules)
        assertTrue("drafts excluded", ("sharedpref" to "onyx_drafts.xml") in rules)
        assertTrue("goals/lists cache excluded", ("sharedpref" to "onyx_goal_lists.xml") in rules)
        assertTrue("secure prefs excluded", ("sharedpref" to "onyx_secure_prefs.xml") in rules)
    }

    @Test
    fun `the extraction rules say the same for the cloud and for a device transfer`() {
        val rules = excludes("data_extraction_rules.xml")
        // Each exclusion appears twice: once under <cloud-backup>, once under <device-transfer>.
        assertEquals(2, rules.count { it == ("file" to "conversations.json") })
        assertEquals(2, rules.count { it == ("sharedpref" to "onyx_drafts.xml") })
        assertEquals(2, rules.count { it == ("sharedpref" to "onyx_goal_lists.xml") })
        assertEquals(2, rules.count { it == ("sharedpref" to "onyx_secure_prefs.xml") })
    }

    @Test
    fun `cleartext is refused everywhere but the loopback`() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(source("app/src/main/res/xml/network_security_config.xml"))
        val base = doc.getElementsByTagName("base-config").item(0) as Element
        assertEquals("false", base.getAttribute("cleartextTrafficPermitted"))
        val configs = doc.getElementsByTagName("domain-config")
        val permitted = (0 until configs.length)
            .map { configs.item(it) as Element }
            .filter { it.getAttribute("cleartextTrafficPermitted") == "true" }
        assertEquals("one cleartext exception only", 1, permitted.size)
        val domains = permitted.single().getElementsByTagName("domain")
        val names = (0 until domains.length).map { (domains.item(it) as Element).textContent.trim() }
        assertEquals(setOf("localhost", "127.0.0.1"), names.toSet())
        assertFalse(
            "no LAN or external host is excepted",
            names.any { it.contains("192.168") || it.contains("10.") || it.contains(".com") },
        )
        // The manifest still points at this very file.
        val manifest = source("app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
    }
}
