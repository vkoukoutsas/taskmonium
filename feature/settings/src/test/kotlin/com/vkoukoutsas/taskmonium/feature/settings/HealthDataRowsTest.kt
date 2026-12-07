package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.FitnessImportState
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** HCD-12: Settings' groups, per-type states and counts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HealthDataRowsTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources
    private val offered = setOf(
        HealthDataType.STEPS,
        HealthDataType.EXERCISE,
        HealthDataType.SLEEP,
        HealthDataType.WEIGHT,
        HealthDataType.MENSTRUATION_FLOW,
    )
    private val status = TestFitnessRepository.CONNECTED.copy(
        permissions = HealthPermissionState.NONE.copy(
            steps = true,
            exercise = true,
            otherTypes = setOf(HealthDataType.SLEEP),
            offered = offered,
        ),
        importedTypes = setOf(HealthDataType.STEPS, HealthDataType.SLEEP),
    )

    private fun line(rows: List<HealthGroupRow>, type: HealthDataType) =
        rows.flatMap { it.lines }.single { it.type == type }.text

    @Test
    fun `only offered groups are shown, in order, with how many are allowed`() {
        val rows = healthGroupRows(res, status, emptyMap())
        assertThat(rows.map { it.group }).containsExactly(
            HealthDataGroup.ACTIVITY,
            HealthDataGroup.BODY,
            HealthDataGroup.SLEEP,
            HealthDataGroup.CYCLE,
        ).inOrder()
        assertThat(rows.first().summary).isEqualTo("All 2 allowed")
        assertThat(rows.single { it.group == HealthDataGroup.BODY }.summary).isEqualTo("Not allowed")
        assertThat(rows.single { it.group == HealthDataGroup.CYCLE }.summary)
            .isEqualTo("Not allowed · kept on this phone only, never backed up")
        assertThat(dataReadSummary(res, status)).isEqualTo("3 of 5 types allowed")
    }

    @Test
    fun `a type that isn't allowed says so, never no data, and keeps what was stored before`() {
        val rows = healthGroupRows(res, status, mapOf(HealthDataType.WEIGHT to 3))
        assertThat(line(rows, HealthDataType.WEIGHT)).isEqualTo("Not allowed · 3 entries kept from before")
        assertThat(line(rows, HealthDataType.MENSTRUATION_FLOW)).isEqualTo("Not allowed")
    }

    @Test
    fun `an allowed type shows its import state and stored rows in its own unit`() {
        val counts = mapOf(HealthDataType.STEPS to 240, HealthDataType.EXERCISE to 1)
        val rows = healthGroupRows(res, status, counts)
        assertThat(line(rows, HealthDataType.STEPS)).isEqualTo("Allowed · 240 hours with data")
        assertThat(line(rows, HealthDataType.EXERCISE)).isEqualTo("Allowed · Waiting to import · 1 session")
        assertThat(line(rows, HealthDataType.SLEEP)).isEqualTo("Allowed · None in Health Connect")
        val importing = status.copy(import = FitnessImportState.IDLE.copy(running = true))
        assertThat(line(healthGroupRows(res, importing, emptyMap()), HealthDataType.EXERCISE))
            .isEqualTo("Allowed · Importing")
    }

    @Test
    fun `release offers steps and exercise only`() {
        val release = TestFitnessRepository.CONNECTED // DEFAULT_OFFERED
        assertThat(healthGroupRows(res, release, emptyMap()).map { it.group }).containsExactly(HealthDataGroup.ACTIVITY)
        assertThat(dataReadSummary(res, release)).isEqualTo("All 2 types allowed")
    }

    @Test
    fun `the delete confirmation says what stays and how data comes back`() {
        val connected = res.getString(deleteFitnessMessage(connected = true))
        val disconnected = res.getString(deleteFitnessMessage(connected = false))
        assertThat(connected).contains("disconnects from Health Connect")
        assertThat(disconnected).doesNotContain("disconnects")
        assertThat(disconnected).contains("Nothing in Health Connect changes")
        assertThat(disconnected).contains("imported again")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek stored counts use plurals`() {
        assertThat(storedText(res, HealthDataType.SLEEP, 1)).isEqualTo("1 νύχτα")
        assertThat(storedText(res, HealthDataType.STEPS, 3)).isEqualTo("3 ώρες με δεδομένα")
        assertThat(dataReadSummary(res, status)).isEqualTo("Επιτρέπονται 3 από 5 τύπους")
    }
}
