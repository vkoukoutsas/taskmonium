package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/** DATA-08 / DATA-09a: whose history an export holds, as far as this phone is concerned. */
enum class ImportSource {
    /** This phone before a reinstall or a reset: added as this phone's history, before what is already stored. */
    THIS_PHONE,

    /** Another phone: kept apart (shown per phone later, DATA-10) and included in exports. */
    OTHER_PHONE,
}

/** What an import adds, keeps or replaces. "Skipped" rows are already on this phone. */
data class ImportCounts(
    val sessionsAdded: Int = 0,
    val sessionsSkipped: Int = 0,
    /** Another phone's sessions that a newer export of that phone replaces. */
    val sessionsRemoved: Int = 0,
    val categoriesAdded: Int = 0,
    /** Categories this phone already has (same id or same name): kept as they are. */
    val categoriesKept: Int = 0,
    val appsAdded: Int = 0,
    val goalsAdded: Int = 0,
    val goalsSkipped: Int = 0,
    val entriesAdded: Int = 0,
    val entriesSkipped: Int = 0,
) {
    val addsNothing: Boolean
        get() = sessionsAdded == 0 && sessionsRemoved == 0 && categoriesAdded == 0 && appsAdded == 0 &&
            goalsAdded == 0 && entriesAdded == 0
}

/**
 * A checked export, before anything is written. [knownSource] is null when the file's phone is unknown here: the user
 * says whether it is this phone ([suggestedSource] when the model matches) or another one.
 */
data class ImportPreview(
    val sourceLabel: String,
    val exportedAtMillis: Long,
    val firstDay: LocalDate?,
    val lastDay: LocalDate?,
    val sessionsInFile: Int,
    val knownSource: ImportSource?,
    val suggestedSource: ImportSource,
    val asThisPhone: ImportCounts,
    val asOtherPhone: ImportCounts,
) {
    fun counts(source: ImportSource): ImportCounts =
        if (source == ImportSource.THIS_PHONE) asThisPhone else asOtherPhone
}

/** An export that can't be imported, with a message for the user. */
class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)
