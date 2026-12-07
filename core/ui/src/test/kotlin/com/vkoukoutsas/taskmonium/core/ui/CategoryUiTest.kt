package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.ui.graphics.Color
import com.vkoukoutsas.taskmonium.core.model.CategoryColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CategoryUiTest {
    private val res get() = RuntimeEnvironment.getApplication().resources

    private fun name(argb: Long) = res.getString(categoryColorName(argb))

    @Test
    fun everyPaletteColorHasItsOwnName() {
        val names = CategoryColors.palette.map(::name)
        assertEquals(CategoryColors.palette.size, names.toSet().size)
        assert(names.none { it == "Custom color" })
        assertEquals("Teal", name(0xFF00897B))
        assertEquals("Amber", name(0xFFFFB300))
    }

    @Test
    @Config(qualifiers = "el")
    fun everyPaletteColorHasItsOwnGreekName() {
        val names = CategoryColors.palette.map(::name)
        assertEquals(CategoryColors.palette.size, names.toSet().size)
        assertEquals("Κεχριμπαρένιο", name(0xFFFFB300))
    }

    @Test
    fun colorOutsideThePaletteIsCustom() {
        assertEquals("Custom color", name(0xFF123456))
    }

    @Test
    fun checkMarkIsDarkOnAmberAndLightOnDeepPurple() {
        assertEquals(Color.Black, checkTintOn(0xFFFFB300))
        assertEquals(Color.White, checkTintOn(0xFF5E35B1))
        assertNotEquals(checkTintOn(0xFFFFB300), checkTintOn(0xFF5E35B1))
    }
}
