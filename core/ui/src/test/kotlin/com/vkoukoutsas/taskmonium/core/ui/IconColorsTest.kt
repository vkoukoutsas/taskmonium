package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IconColorsTest {
    private val red = 0xFFE53935.toInt()
    private val blue = 0xFF1E88E5.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val transparent = 0x00000000

    @Test
    fun `the dominant colour is the strongest hue, ignoring white, black and transparent pixels`() {
        val pixels = IntArray(100) { white } +
            IntArray(40) { black } +
            IntArray(30) { red } +
            IntArray(10) { blue } +
            IntArray(200) { transparent }
        assertThat(IconColors.dominant(pixels)).isEqualTo(red)
    }

    @Test
    fun `a grey-only icon falls back to its average, a transparent one to nothing`() {
        val grey = 0xFF808080.toInt()
        assertThat(IconColors.dominant(IntArray(10) { grey })).isEqualTo(grey)
        assertThat(IconColors.dominant(IntArray(10) { transparent })).isNull()
        assertThat(IconColors.dominant(IntArray(0))).isNull()
    }

    @Test
    fun `contrast follows WCAG`() {
        assertThat(IconColors.contrast(black, white)).isWithin(0.01).of(21.0)
        assertThat(IconColors.contrast(red, red)).isWithin(0.001).of(1.0)
    }

    @Test
    fun `a pale colour is darkened on a light surface and a dark one lightened on a dark surface`() {
        val paleYellow = 0xFFFFF59D.toInt()
        val lightSurface = 0xFFF3EDF7.toInt()
        val onLight = IconColors.readableOn(paleYellow, lightSurface)
        assertThat(IconColors.contrast(onLight, lightSurface)).isAtLeast(IconColors.MIN_GRAPHIC_CONTRAST)

        val navy = 0xFF0D1B3E.toInt()
        val darkSurface = 0xFF1D1B20.toInt()
        val onDark = IconColors.readableOn(navy, darkSurface)
        assertThat(IconColors.contrast(onDark, darkSurface)).isAtLeast(IconColors.MIN_GRAPHIC_CONTRAST)
    }

    @Test
    fun `a colour that is already readable is kept`() {
        assertThat(IconColors.readableOn(blue, white)).isEqualTo(blue)
    }
}
