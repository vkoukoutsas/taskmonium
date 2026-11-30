package com.vkoukoutsas.taskmonium.feature.settings

import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    // The ViewModel reads versionName from a Context: these need Robolectric
    // (or move the version lookup behind an interface, SET-02).
    @Test
    @Ignore("TODO(SET-01)")
    fun `emits Success with current preferences and access state`() = Unit

    @Test
    @Ignore("TODO(SET-02)")
    fun `changing theme persists via repository`() = Unit
}
