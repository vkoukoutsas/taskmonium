package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** REV-19: verifies 100 % EN↔EL key, plural quantity, and format specifier parity in feature:goals. */
class GoalsStringParityTest {

    @Test
    fun `English and Greek strings have identical keys and format specifiers`() {
        val en = parseStrings("values/strings.xml")
        val el = parseStrings("values-el/strings.xml")

        assertThat(el.strings.keys).containsExactlyElementsIn(en.strings.keys)
        en.strings.forEach { (key, value) ->
            assertThat(placeholders(el.strings.getValue(key))).isEqualTo(placeholders(value))
        }

        assertThat(el.plurals.keys).containsExactlyElementsIn(en.plurals.keys)
        en.plurals.forEach { (key, enQuantities) ->
            val elQuantities = el.plurals.getValue(key)
            assertThat(elQuantities.keys).containsExactlyElementsIn(enQuantities.keys)
            enQuantities.forEach { (qty, value) ->
                assertThat(placeholders(elQuantities.getValue(qty))).isEqualTo(placeholders(value))
            }
        }
    }

    private data class ParsedResources(
        val strings: Map<String, String>,
        val plurals: Map<String, Map<String, String>>,
    )

    private fun parseStrings(relativePath: String): ParsedResources {
        val file = listOf("src/main/res/$relativePath", "feature/goals/src/main/res/$relativePath")
            .map(::File)
            .first { it.exists() }
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val stringNodes = root.getElementsByTagName("string")
        val strings = buildMap {
            for (i in 0 until stringNodes.length) {
                val el = stringNodes.item(i) as Element
                put(el.getAttribute("name"), el.textContent)
            }
        }
        val pluralNodes = root.getElementsByTagName("plurals")
        val plurals = buildMap {
            for (i in 0 until pluralNodes.length) {
                val el = pluralNodes.item(i) as Element
                val items = el.getElementsByTagName("item")
                val map = buildMap {
                    for (j in 0 until items.length) {
                        val item = items.item(j) as Element
                        put(item.getAttribute("quantity"), item.textContent)
                    }
                }
                put(el.getAttribute("name"), map)
            }
        }
        return ParsedResources(strings, plurals)
    }

    private fun placeholders(text: String): Set<String> =
        Regex("%(?:\\d+\\$)?[\\d.]*[sdf]").findAll(text).map { it.value }.toSet()
}
