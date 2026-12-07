package com.vkoukoutsas.taskmonium.core.database.safety

import org.junit.Assume

/**
 * Robolectric's native SQLite fails with SQLITE_CANTOPEN on WAL-mode files on Windows (the Linux CI runs these tests).
 * Recorded as skipped there, never hidden: see docs/TESTING.md.
 */
internal fun assumeWalFilesOpenable() = Assume.assumeFalse(
    "WAL files cannot be opened by Robolectric on Windows",
    System.getProperty("os.name").orEmpty().startsWith("Windows"),
)
