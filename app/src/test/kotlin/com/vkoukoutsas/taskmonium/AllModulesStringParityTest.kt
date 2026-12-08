package com.vkoukoutsas.taskmonium

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * I18N-01 / REV-19: every module's English `strings.xml` has a Greek one with the same keys, plural quantities and
 * format arguments. One test over the whole tree, so a new module cannot slip through.
 */
class AllModulesStringParityTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private val englishFiles: List<File> = root.walkTopDown()
        .onEnter { it.name != "build" && it.name != ".gradle" && !it.name.startsWith(".") }
        .filter { it.name == "strings.xml" && it.parentFile?.name == "values" && it.path.contains("src") }
        .toList()

    @Test
    fun `every module with English strings is checked`() {
        val modules = englishFiles.map { it.relativeTo(root).path.substringBefore("${File.separator}src") }
        assertWithMessage("modules with strings").that(modules).containsAtLeast("app", "core${File.separator}ui")
    }

    @Test
    fun `English and Greek strings have the same keys, quantities and arguments in every module`() {
        englishFiles.forEach { enFile ->
            val elFile = File(enFile.parentFile?.parentFile, "values-el/strings.xml")
            val where = enFile.relativeTo(root).path
            assertWithMessage("$where has no Greek file").that(elFile.exists()).isTrue()
            val en = parse(enFile)
            val el = parse(elFile)
            assertWithMessage("$where: keys").that(el.keys).containsExactlyElementsIn(en.keys)
            en.forEach { (key, value) ->
                assertWithMessage("$where: $key").that(arguments(el.getValue(key))).isEqualTo(arguments(value))
            }
        }
    }

    /** `name` (string) or `name#quantity` (plural item) to its text; untranslatable strings are left out. */
    private fun parse(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val result = mutableMapOf<String, String>()
        val strings = doc.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val node = strings.item(i) as Element
            if (node.getAttribute("translatable") != "false") result[node.getAttribute("name")] = node.textContent
        }
        val plurals = doc.getElementsByTagName("plurals")
        for (i in 0 until plurals.length) {
            val plural = plurals.item(i) as Element
            val items = plural.getElementsByTagName("item")
            for (j in 0 until items.length) {
                val item = items.item(j) as Element
                result[plural.getAttribute("name") + "#" + item.getAttribute("quantity")] = item.textContent
            }
        }
        return result
    }

    private fun arguments(text: String): Set<String> = ARGUMENT.findAll(text).map { it.value }.toSet()

    private companion object {
        val ARGUMENT = Regex("""%(?:\d+\$)?[\d.]*[sdf]""")
    }
}
