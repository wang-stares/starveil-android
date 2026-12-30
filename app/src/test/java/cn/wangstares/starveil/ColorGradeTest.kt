package cn.wangstares.starveil

import cn.wangstares.starveil.core.ColorFilters
import cn.wangstares.starveil.core.ColorGrade
import cn.wangstares.starveil.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorGradeTest {
    @Test fun neutralGradeSkipsFilter() {
        assertNull(ColorGrade.matrix(Scene()))
        assertTrue(ColorGrade.isNeutral(Scene(filterId = "clear")))
    }

    @Test fun saturationMinus100ProducesGrayscale() {
        val m = ColorGrade.matrix(Scene(saturation = -100.0))!!
        val rgb = ColorGrade.applyMatrix(m, 255.0, 100.0, 20.0)
        assertEquals(rgb[0], rgb[1], 0.01)
        assertEquals(rgb[1], rgb[2], 0.01)
        assertTrue(rgb[0] in 0.0..255.0)
    }

    @Test fun brightnessAndContrastClampToWhite() {
        val m = ColorGrade.matrix(Scene(brightness = 100.0, contrast = 50.0))!!
        val rgb = ColorGrade.applyMatrix(m, 250.0, 250.0, 250.0)
        assertEquals(255.0, rgb[0], 0.01)
        assertEquals(255.0, rgb[2], 0.01)
    }

    @Test fun presetsMatchDesktopValues() {
        val warm = ColorFilters.byId("warm")
        assertEquals(5.0, warm.brightness, 0.0)
        assertEquals(-8.0, warm.hue, 0.0)
        val mono = ColorFilters.byId("mono")
        assertEquals(-100.0, mono.saturation, 0.0)
        assertNotNull(ColorGrade.matrix(Scene(filterId = "mono", saturation = mono.saturation)))
    }
}
