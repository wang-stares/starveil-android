package cn.wangstares.starveil

import cn.wangstares.starveil.core.FPS_DEFAULT
import cn.wangstares.starveil.core.FPS_MAX
import cn.wangstares.starveil.core.FPS_MIN
import cn.wangstares.starveil.core.FPS_PRESETS
import cn.wangstares.starveil.core.capFpsToHardware
import cn.wangstares.starveil.core.clampFps
import cn.wangstares.starveil.core.fpsFromAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FpsTest {
    @Test
    fun clampsToContinuousRange() {
        assertEquals(FPS_MIN, clampFps(0))
        assertEquals(FPS_MIN, clampFps(14))
        assertEquals(15, clampFps(15))
        assertEquals(37, clampFps(37))
        assertEquals(60, clampFps(60))
        assertEquals(61, clampFps(61))
        assertEquals(120, clampFps(120))
        assertEquals(165, clampFps(165))
        assertEquals(185, clampFps(185))
        assertEquals(240, clampFps(240))
        assertEquals(FPS_MAX, clampFps(241))
        assertEquals(FPS_MAX, clampFps(480))
    }

    @Test
    fun supportsEveryIntegerInRange() {
        val values = (FPS_MIN..FPS_MAX).map { clampFps(it) }
        assertEquals((FPS_MIN..FPS_MAX).toList(), values)
    }

    @Test
    fun derivesDefaultFromAssetFps() {
        assertEquals(30, fpsFromAsset(29.97))
        assertEquals(60, fpsFromAsset(59.94))
        assertEquals(24, fpsFromAsset(24.0))
        assertEquals(120, fpsFromAsset(119.88))
        assertEquals(144, fpsFromAsset(144.0))
        assertEquals(185, fpsFromAsset(185.0))
        assertEquals(240, fpsFromAsset(240.0))
        assertEquals(FPS_MAX, fpsFromAsset(300.0))
        assertEquals(FPS_DEFAULT, fpsFromAsset(12.0))
        assertEquals(FPS_DEFAULT, fpsFromAsset(Double.NaN))
    }

    @Test
    fun presetsAreUniqueAndInRange() {
        assertEquals(FPS_PRESETS.size, FPS_PRESETS.toSet().size)
        assertTrue(FPS_PRESETS.all { it in FPS_MIN..FPS_MAX })
        assertTrue(FPS_MAX == 240)
        assertTrue(FPS_PRESETS.containsAll(listOf(120, 165, 185, 240)))
    }

    @Test
    fun capsToHardwareWithoutGoingBelowMinOrAboveRequest() {
        assertEquals(120, capFpsToHardware(120, 240))
        assertEquals(120, capFpsToHardware(240, 120))
        assertEquals(60, capFpsToHardware(185, 60))
        assertEquals(240, capFpsToHardware(480, 480))
        assertEquals(FPS_MIN, capFpsToHardware(10, 60))
        assertEquals(120, capFpsToHardware(120, 0))
    }
}
