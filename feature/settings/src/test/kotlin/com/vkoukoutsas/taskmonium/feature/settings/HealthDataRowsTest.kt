package com.vkoukoutsas.taskmonium.feature.settings

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.FitnessImportState
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import org.junit.Test

/** HCD-12: Settings' groups, per-type states and counts. */
class HealthDataRowsTest {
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
        val rows = healthGroupRows(status, emptyMap())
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
        assertThat(dataReadSummary(status)).isEqualTo("3 of 5 types allowed")
    }

    @Test
    fun `a type that isn't allowed says so, never no data, and keeps what was stored before`() {
        val rows = healthGroupRows(status, mapOf(HealthDataType.WEIGHT to 3))
        assertThat(line(rows, HealthDataType.WEIGHT)).isEqualTo("Not allowed · 3 entries kept from before")
        assertThat(line(rows, HealthDataType.MENSTRUATION_FLOW)).isEqualTo("Not allowed")
    }

    @Test
    fun `an allowed type shows its import state and stored rows in its own unit`() {
        val counts = mapOf(HealthDataType.STEPS to 240, HealthDataType.EXERCISE to 1)
        val rows = healthGroupRows(status, counts)
        assertThat(line(rows, HealthDataType.STEPS)).isEqualTo("Allowed · 240 hours with data")
        assertThat(line(rows, HealthDataType.EXERCISE)).isEqualTo("Allowed · Waiting to import · 1 session")
        assertThat(line(rows, HealthDataType.SLEEP)).isEqualTo("Allowed · None in Health Connect")
        val importing = status.copy(import = FitnessImportState.IDLE.copy(running = true))
        assertThat(line(healthGroupRows(importing, emptyMap()), HealthDataType.EXERCISE))
            .isEqualTo("Allowed · Importing")
    }

    @Test
    fun `release offers steps and exercise only`() {
        val release = TestFitnessRepository.CONNECTED // DEFAULT_OFFERED
        assertThat(healthGroupRows(release, emptyMap()).map { it.group }).containsExactly(HealthDataGroup.ACTIVITY)
        assertThat(dataReadSummary(release)).isEqualTo("All 2 types allowed")
    }
}
