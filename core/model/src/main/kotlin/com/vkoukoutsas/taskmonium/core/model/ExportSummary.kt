package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/** DATA-01: what an export in the open format (docs/EXPORT_FORMAT.md) wrote. */
data class ExportSummary(
    val bytes: Long,
    val sessionCount: Int,
    /** Local days with screen time, null when there is none yet. */
    val firstDay: LocalDate?,
    val lastDay: LocalDate?,
)
