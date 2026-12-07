package com.vkoukoutsas.taskmonium.core.portability

import java.io.Writer

/** RFC 4180: comma separator, `\n` line ends, fields quoted only when they need it. */
internal object Csv {
    fun writeRow(out: Writer, fields: List<String?>) {
        fields.forEachIndexed { i, field ->
            if (i > 0) out.write(",")
            out.write(escape(field.orEmpty()))
        }
        out.write("\n")
    }

    private const val SPECIAL = ",\"\n\r"

    private fun escape(field: String): String = if (field.any { it in SPECIAL }) {
        "\"" + field.replace("\"", "\"\"") + "\""
    } else {
        field
    }

    /** Every record of [text], accepting `\n` and `\r\n`. A trailing line end ends the last record. */
    @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
    fun parse(text: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        var record = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                when {
                    c == '"' && text.getOrNull(i + 1) == '"' -> {
                        field.append('"')
                        i++
                    }

                    c == '"' -> quoted = false

                    else -> field.append(c)
                }
            } else {
                when (c) {
                    '"' -> {
                        if (field.isNotEmpty()) throw ExportFormatException("CSV: quote inside an unquoted field")
                        quoted = true
                    }

                    ',' -> {
                        record.add(field.toString())
                        field.clear()
                    }

                    '\r' -> if (text.getOrNull(i + 1) != '\n') field.append(c)

                    '\n' -> {
                        record.add(field.toString())
                        field.clear()
                        records.add(record)
                        record = mutableListOf()
                    }

                    else -> field.append(c)
                }
            }
            i++
        }
        if (quoted) throw ExportFormatException("CSV: unterminated quoted field")
        if (field.isNotEmpty() || record.isNotEmpty()) {
            record.add(field.toString())
            records.add(record)
        }
        return records
    }
}
