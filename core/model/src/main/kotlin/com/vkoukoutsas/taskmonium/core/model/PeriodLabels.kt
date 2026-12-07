package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Date spans for period titles. Pure java.time so they are unit-testable on the JVM. The words around them ("Week",
 * "Today", ...) are string resources in core:ui (I18N-01: PeriodTexts).
 */

/** "23–29 Nov 2026", "30 Nov – 6 Dec 2026", "29 Dec 2025 – 4 Jan 2026". */
fun dateSpan(first: LocalDate, last: LocalDate, locale: Locale): String {
    val full = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    return when {
        first.year != last.year -> "${first.format(full)} – ${last.format(full)}"

        first.month != last.month -> "${first.format(
            DateTimeFormatter.ofPattern("d MMM", locale),
        )} – ${last.format(full)}"

        else -> "${first.dayOfMonth}–${last.format(full)}"
    }
}
