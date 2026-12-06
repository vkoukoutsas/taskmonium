package com.vkoukoutsas.taskmonium.core.healthconnect

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import org.junit.Test

/** HCD-02: the catalog and Health Connect's record classes match one to one. */
class HealthRecordTypesTest {
    @Test
    fun `every type has its own record class and maps back to itself`() {
        val classes = HealthDataType.entries.map { it.recordClass() }
        assertThat(classes).containsNoDuplicates()
        HealthDataType.entries.forEach { type -> assertThat(typeOfRecordClass(type.recordClass())).isEqualTo(type) }
    }

    @Test
    fun `item keys are unique across types and steps and exercise keep their FIT-06 keys`() {
        val keys = HealthDataType.entries.flatMap { it.itemKeys }
        assertThat(keys).containsNoDuplicates()
        assertThat(HealthDataType.STEPS.itemKeys).containsExactly("metric:steps")
        assertThat(HealthDataType.EXERCISE.itemKeys).contains("activity:biking")
        keys.forEach { assertThat(HealthDataType.ofItem(it)).isNotNull() }
    }
}
