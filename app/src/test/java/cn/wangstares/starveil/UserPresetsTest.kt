package cn.wangstares.starveil

import cn.wangstares.starveil.core.UserPresets
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.ScenePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserPresetsTest {

    @Test fun encodeDecode_roundTrips() {
        val list = listOf(
            ScenePreset("upre_1", "我的预设 1", Scene(ratio = "9:16", bgName = "自定义渐变", bgFrom = "#123456", bgTo = "#ABCDEF", bgAngle = 210.0), "我的画布"),
            ScenePreset("upre_2", "课堂录屏", Scene(ratio = "16:9", padding = 1.5, radius = 4.0, shadow = 20.0, captionColor = "#FFC97A"), "我的画布"),
        )
        val back = UserPresets.decode(UserPresets.encode(list))
        assertEquals(list, back)
    }

    @Test fun decode_garbageReturnsEmpty() {
        assertTrue(UserPresets.decode("").isEmpty())
        assertTrue(UserPresets.decode("not json").isEmpty())
        assertTrue(UserPresets.decode("{\"unexpected\": true}").isEmpty())
        assertTrue(UserPresets.decode("[]").isEmpty())
    }

    @Test fun makePreset_trimsAndLimitsLength() {
        val p = UserPresets.makePreset("   星幕风格   ", Scene(bgImage = "background.jpg"), emptyList())
        assertEquals("", p.scene.bgImage)
        assertEquals("星幕风格", p.name)
        assertTrue(p.id.startsWith("upre_"))
        assertEquals("我的画布", p.blurb)
        assertEquals(Scene(), p.scene)

        val long = UserPresets.makePreset("一二三四五六七八九十甲乙丙丁戊己庚辛", Scene(), emptyList())
        assertTrue(long.name.length <= 14)

        val blank = UserPresets.makePreset("   ", Scene(), emptyList())
        assertEquals("我的预设", blank.name)
    }

    @Test fun makePreset_deduplicatesNames() {
        val first = UserPresets.makePreset("我的预设", Scene(), emptyList())
        val second = UserPresets.makePreset("我的预设", Scene(), listOf(first))
        assertNotEquals(first.name, second.name)
        assertEquals("我的预设 2", second.name)
        val third = UserPresets.makePreset("我的预设", Scene(), listOf(first, second))
        assertEquals("我的预设 3", third.name)
        assertNotEquals(second.id, third.id)
    }

    @Test fun makePreset_keepsCurrentSceneValues() {
        val scene = Scene(ratio = "1:1", bgFrom = "#010203", bgTo = "#FEFEFE", bgAngle = 33.0, captionSize = 6.0)
        val preset = UserPresets.makePreset("方形", scene, emptyList())
        assertEquals(scene, preset.scene)
    }
}