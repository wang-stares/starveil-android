package cn.wangstares.starveil

import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Caption
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.ExportOptions
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.Marker
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.ScenePreset
import cn.wangstares.starveil.model.ScenePresets
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.StarJson
import cn.wangstares.starveil.model.ZoomStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {

    private fun sampleProject() = Project(
        id = "prj_demo",
        name = "星幕示例",
        createdAt = "2026-12-30T00:00:00Z",
        updatedAt = "2026-12-30T00:00:00Z",
        asset = Asset(file = "source.mp4", width = 1920, height = 1080, duration = 12.5, fps = 30.0, hasAudio = true),
        clicks = listOf(ClickEvent("clk_1", 2.0, 0.4, 0.6, enabled = true), ClickEvent("clk_2", 5.0, 0.7, 0.2, enabled = false)),
        segments = listOf(Segment("seg_1", 0.0, 4.0), Segment("seg_2", 6.0, 10.0)),
        captions = listOf(Caption("cap_1", 0.5, 2.0, "你好", "Hello"), Caption("cap_2", 2.5, 3.0, "只有主行")),
        markers = listOf(Marker("mrk_1", 1.0, "重点")),
        scene = Scene(ratio = "9:16", bgName = "极光青", bgFrom = "#0C3A56", bgTo = "#101A3B", bgAngle = 140.0),
        zoom = ZoomStyle(scale = 2.0, dwell = 2.0, easing = "snappy"),
    )

    @Test fun project_roundTripsThroughJson() {
        val original = sampleProject()
        val json = StarJson.encodeToString(Project.serializer(), original)
        val back = StarJson.decodeFromString(Project.serializer(), json)
        assertEquals(original, back)
        // 与桌面端一致的 camelCase 字段名必须存在
        assertTrue(json.contains("\"createdAt\""))
        assertTrue(json.contains("\"bgFrom\""))
        assertTrue(json.contains("\"text2\""))
    }

    @Test fun decode_ignoresUnknownFieldsFromDesktop() {
        val json = """
            {
              "id": "prj_future",
              "name": "桌面端新版本保存的工程",
              "createdAt": "2026-12-30T00:00:00Z",
              "updatedAt": "2026-12-30T00:00:00Z",
              "asset": { "file": "source.mp4", "width": 1280, "height": 720, "duration": 5.0, "fps": 30.0, "hasAudio": false, "futureAssetField": 1 },
              "segments": [ { "id": "seg", "start": 0.0, "end": 5.0 } ],
              "someFutureArray": [1, 2, 3],
              "schemaVersion": 2
            }
        """.trimIndent()
        val p = StarJson.decodeFromString(Project.serializer(), json)
        assertEquals("prj_future", p.id)
        assertEquals(5.0, p.asset.duration, 0.0)
        // 缺省字段用默认值补齐
        assertEquals(Scene(), p.scene)
        assertEquals(ZoomStyle(), p.zoom)
        assertTrue(p.captions.isEmpty())
        assertEquals(false, p.audioMute)
    }

    @Test fun scene_defaults_matchDesign() {
        val s = Scene()
        assertEquals("16:9", s.ratio)
        assertEquals("星夜蓝", s.bgName)
        assertEquals("#22397D", s.bgFrom)
        assertEquals("#080D1F", s.bgTo)
        assertEquals(3.2, s.padding, 0.0)
        assertEquals(2.2, s.radius, 0.0)
        assertEquals(45.0, s.shadow, 0.0)
        assertEquals(88.5, s.captionBottom, 0.0)
        assertEquals("#FFFFFF", s.captionColor)
        assertEquals("none", s.frame)
        assertEquals(0.0, s.vignette, 0.0)
        assertEquals(0.0, s.grain, 0.0)
        assertEquals(0.0, s.spotlight, 0.0)
        assertTrue(s.showClicks)
    }

    @Test fun zoomStyle_defaults() {
        val z = ZoomStyle()
        assertTrue(z.enabled)
        assertEquals("classic", z.mode)
        assertEquals(1.9, z.scale, 0.0)
        assertEquals(2.4, z.dwell, 0.0)
        assertEquals("silky", z.easing)
    }

    @Test fun exportOptions_defaults() {
        val o = ExportOptions()
        assertEquals("mp4", o.format)
        assertEquals("h264", o.codec)
        assertEquals(30, o.fps)
        assertEquals(1080, o.height)
        assertEquals(20, o.quality)
    }

    @Test fun builtInPresets_areWellFormed() {
        assertEquals(9, ScenePresets.all.size)
        assertEquals(ScenePresets.all.size, ScenePresets.all.map { it.id }.distinct().size)
        assertEquals(ScenePresets.all.size, ScenePresets.all.map { it.name }.distinct().size)
        for (p in ScenePresets.all) {
            assertTrue(p.name.isNotBlank())
            assertTrue(p.scene.ratio in setOf("16:9", "9:16", "1:1", "4:3", "3:4", "21:9", "2.39:1", "1:2.39"))
            assertNotNull(p.scene.bgFrom)
            assertTrue(p.scene.bgFrom.startsWith("#") && p.scene.bgFrom.length == 7)
            assertTrue(p.scene.bgTo.startsWith("#") && p.scene.bgTo.length == 7)
            assertTrue(p.scene.padding in 0.0..10.0)
            assertTrue(p.scene.radius in 0.0..8.0)
        }
    }

    @Test fun scenePreset_roundTrips() {
        val preset = ScenePreset("user_1", "我的预设", Scene(ratio = "21:9", bgFrom = "#123456", bgTo = "#654321"), "blurb")
        val json = StarJson.encodeToString(ScenePreset.serializer(), preset)
        assertEquals(preset, StarJson.decodeFromString(ScenePreset.serializer(), json))
    }

    @Test fun ids_havePrefixAndAreUnique() {
        val a = Ids.new("cap")
        val b = Ids.new("cap")
        assertTrue(a.startsWith("cap_"))
        assertEquals("cap_".length + 10, a.length)
        assertTrue(a != b)
        val iso = Ids.nowIso()
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z").matches(iso))
    }
}