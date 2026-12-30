package cn.wangstares.starveil

import cn.wangstares.starveil.core.FPS_DEFAULT
import cn.wangstares.starveil.core.FPS_MAX
import cn.wangstares.starveil.core.FPS_MIN
import cn.wangstares.starveil.core.FPS_PRESETS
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
        assertEquals(FPS_MAX, clampFps(61))
        assertEquals(FPS_MAX, clampFps(240))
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
        assertEquals(FPS_DEFAULT, fpsFromAsset(12.0))
        assertEquals(FPS_DEFAULT, fpsFromAsset(Double.NaN))
        assertEquals(FPS_MAX, fpsFromAsset(120.0))
    }

    @Test
    fun presetsAreUniqueAndInRange() {
        assertEquals(FPS_PRESETS.size, FPS_PRESETS.toSet().size)
        assertTrue(FPS_PRESETS.all { it in FPS_MIN..FPS_MAX })
    }
}
