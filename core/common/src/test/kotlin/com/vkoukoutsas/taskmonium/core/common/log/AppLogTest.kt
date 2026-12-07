package com.vkoukoutsas.taskmonium.core.common.log

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test

/** INFRA-11: every level reaches the installed sink with its tag and error. */
class AppLogTest {
    @After
    fun tearDown() = AppLog.install { _, _, _, _ -> }

    @Test
    fun `lines go to the installed sink`() {
        val lines = mutableListOf<String>()
        AppLog.install { level, tag, message, error -> lines += "$level $tag $message ${error?.message}" }
        val boom = IllegalStateException("boom")

        AppLog.d("A", "one")
        AppLog.i("A", "two")
        AppLog.w("B", "three", boom)
        AppLog.e("C", "four")

        assertThat(
            lines,
        ).containsExactly("DEBUG A one null", "INFO A two null", "WARN B three boom", "ERROR C four null")
            .inOrder()
    }
}
