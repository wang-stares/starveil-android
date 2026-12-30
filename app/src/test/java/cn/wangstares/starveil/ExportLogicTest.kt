package cn.wangstares.starveil

import android.media.MediaFormat
import cn.wangstares.starveil.export.targetVideoCodec
import cn.wangstares.starveil.export.videoCodecMime
import org.junit.Assert.assertEquals
import org.junit.Test

class ExportLogicTest {

    @Test fun hevcIsUsedOnlyWhenRequestedAndSupported() {
        assertEquals("hevc", targetVideoCodec("hevc", true))
        assertEquals("h264", targetVideoCodec("hevc", false))
        assertEquals("h264", targetVideoCodec("h264", true))
        assertEquals("h264", targetVideoCodec("", true))
    }

    @Test fun codecMimeMapping() {
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, videoCodecMime("h264"))
        assertEquals(MediaFormat.MIMETYPE_VIDEO_HEVC, videoCodecMime("hevc"))
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, videoCodecMime("unknown"))
    }
}
