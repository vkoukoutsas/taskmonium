package com.vkoukoutsas.taskmonium

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * HCD-09 (H4): `health_sensitive.db` (cycle tracking, sexual activity) is left out of every backup and device
 * transfer, while the main database (usage history, exercise routes, H2) stays in.
 */
class BackupRulesTest {
    private val sensitiveFiles = listOf("", "-wal", "-shm", "-journal").map { "health_sensitive.db$it" }

    @Test
    fun `cloud backup and device transfer exclude the sensitive database and keep the main one`() {
        val root = parse("data_extraction_rules.xml")
        for (section in listOf("cloud-backup", "device-transfer")) {
            val element = root.getElementsByTagName(section).item(0) as Element
            assertDatabaseRules(element, section)
        }
    }

    @Test
    fun `auto backup excludes the sensitive database and keeps the main one`() {
        assertDatabaseRules(parse("backup_rules.xml"), "full-backup-content")
    }

    private fun assertDatabaseRules(element: Element, where: String) {
        assertTrue("$where includes the databases", rules(element, "include").contains("."))
        assertEquals("$where excludes", sensitiveFiles.toSet(), rules(element, "exclude").toSet())
    }

    private fun rules(element: Element, tag: String): List<String> {
        val nodes = element.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("domain") == "database" }
            .map { it.getAttribute("path") }
    }

    private fun parse(name: String): Element {
        val file = listOf("src/main/res/xml/$name", "app/src/main/res/xml/$name").map(::File).first { it.exists() }
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
    }
}
