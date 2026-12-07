package com.vkoukoutsas.taskmonium.core.portability

import java.io.Reader
import java.io.StringReader
import java.io.Writer

/**
 * RFC 4180: comma separator, `\n` line ends, fields quoted only when they need it. Free-text columns also carry the
 * formula guard of docs/EXPORT_FORMAT.md §4.1 ([guard] on write, [unguard] on read); callers apply it per column.
 */
internal object Csv {
    fun writeRow(out: Writer, fields: List<String?>) {
        fields.forEachIndexed { i, field ->
            if (i > 0) out.write(",")
            out.write(escape(field.orEmpty()))
        }
        out.write("\n")
    }

    private const val SPECIAL = ",\"\n\r"

    /** What a spreadsheet may read as the start of a formula (CSV injection, §4.1). */
    private const val FORMULA_START = "=+-@\t\r"

    private const val BUFFER = 16 * 1024
    private const val END = -1
    private val COMMA = ','.code
    private val QUOTE = '"'.code
    private val LF = '\n'.code
    private val CR = '\r'.code

    private fun escape(field: String): String = if (field.any { it in SPECIAL }) {
        "\"" + field.replace("\"", "\"\"") + "\""
    } else {
        field
    }

    /**
     * §4.1: a free-text value that would start a formula once its leading `'`s are skipped gets one more `'` in front,
     * so a spreadsheet shows it as text. Any other value is written as it is.
     */
    fun guard(text: String?): String? = if (text != null && looksLikeFormula(text)) "'$text" else text

    /** Undoes [guard]: a guarded value loses its first `'`; any other value is returned as it is. */
    fun unguard(text: String): String =
        if (text.startsWith('\'') && looksLikeFormula(text)) text.substring(1) else text

    private fun looksLikeFormula(text: String): Boolean {
        val first = text.firstOrNull { it != '\'' } ?: return false
        return first in FORMULA_START
    }

    /** Every record of [text]; see the streaming [parse]. */
    fun parse(text: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        parse(StringReader(text)) { records.add(it) }
        return records
    }

    /**
     * Streams each record of [input] to [onRecord] as soon as it is complete, so neither the whole text nor all its
     * records are held at once. Accepts `\n` and `\r\n`; a trailing line end ends the last record. A quoted field must
     * be followed by a comma, a line end or the end of the input (REV-14).
     */
    fun parse(input: Reader, onRecord: (List<String>) -> Unit) {
        val chars = Chars(input)
        val field = StringBuilder()
        while (chars.peek() != END) {
            val record = ArrayList<String>()
            do {
                if (chars.peek() == QUOTE) quoted(chars, field) else plain(chars, field)
                record.add(field.toString())
                field.setLength(0)
                val more = when (chars.next()) {
                    COMMA -> true
                    LF, END -> false
                    CR -> if (chars.next() == LF) false else throw trailingText()
                    else -> throw trailingText()
                }
            } while (more)
            onRecord(record)
        }
    }

    private fun trailingText() = ExportFormatException("CSV: text after a closing quote")

    /** An unquoted field, up to (not including) its comma or line end; a lone `\r` is part of the text. */
    @Suppress("LoopWithTooManyJumpStatements")
    private fun plain(chars: Chars, field: StringBuilder) {
        while (true) {
            when (val c = chars.peek()) {
                END, COMMA, LF -> return
                QUOTE -> throw ExportFormatException("CSV: quote inside an unquoted field")
                CR -> {
                    chars.next()
                    if (chars.peek() == LF) return
                    field.append('\r')
                }

                else -> {
                    chars.next()
                    field.append(c.toChar())
                }
            }
        }
    }

    /** A quoted field, from its opening quote to its closing one; `""` is a quote. */
    @Suppress("LoopWithTooManyJumpStatements")
    private fun quoted(chars: Chars, field: StringBuilder) {
        chars.next()
        while (true) {
            when (val c = chars.next()) {
                END -> throw ExportFormatException("CSV: unterminated quoted field")
                QUOTE -> if (chars.peek() == QUOTE) {
                    chars.next()
                    field.append('"')
                } else {
                    return
                }

                else -> field.append(c.toChar())
            }
        }
    }

    /** Buffered characters with one character of look-ahead. */
    private class Chars(private val reader: Reader) {
        private val buffer = CharArray(BUFFER)
        private var size = 0
        private var at = 0

        fun peek(): Int {
            if (at == size) {
                size = reader.read(buffer).coerceAtLeast(0)
                at = 0
            }
            return if (at < size) buffer[at].code else END
        }

        fun next(): Int = peek().also { if (it != END) at++ }
    }
}
