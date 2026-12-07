package com.vkoukoutsas.taskmonium

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import org.junit.Test

/** REV-22: explicit Light/Dark theme overrides OS dark mode for both theme and system bar styling. */
class ThemeModeResolutionTest {
    @Test
    fun `light mode forces light even when OS is dark`() {
        assertThat(resolveDarkTheme(ThemeMode.LIGHT, systemDarkTheme = true)).isFalse()
        assertThat(resolveDarkTheme(ThemeMode.LIGHT, systemDarkTheme = false)).isFalse()
    }

    @Test
    fun `dark mode forces dark even when OS is light`() {
        assertThat(resolveDarkTheme(ThemeMode.DARK, systemDarkTheme = false)).isTrue()
        assertThat(resolveDarkTheme(ThemeMode.DARK, systemDarkTheme = true)).isTrue()
    }

    @Test
    fun `system mode follows OS dark theme`() {
        assertThat(resolveDarkTheme(ThemeMode.SYSTEM, systemDarkTheme = false)).isFalse()
        assertThat(resolveDarkTheme(ThemeMode.SYSTEM, systemDarkTheme = true)).isTrue()
    }
}
