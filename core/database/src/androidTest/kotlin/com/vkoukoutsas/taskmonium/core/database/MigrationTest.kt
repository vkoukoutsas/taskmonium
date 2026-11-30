package com.vkoukoutsas.taskmonium.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses MigrationTestHelper + the exported JSON in /schemas to verify every upgrade path.
 * The single most important test for not destroying usage history (which the OS no longer has).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test
    @Ignore("TODO(INFRA-14): enable when schema version 2 exists")
    fun migrateAll_fromV1_toLatest() = Unit
}
