package com.fatcorn753.tabiato.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class GpxCodecTest {

    @Test
    fun `エクスポートしたGPXをパースして元の座標と時刻を復元できる`() {
        val points = listOf(
            TrackPointEntity(
                latitude = 35.681236,
                longitude = 139.767125,
                timeMillis = 1_700_000_000_000L,
                accuracyMeters = 10.0,
                speedMps = 1.4f,
                altitudeMeters = 12.5,
                usedForPaint = true,
            ),
            TrackPointEntity(
                latitude = 35.682000,
                longitude = 139.768000,
                timeMillis = 1_700_000_030_000L,
                accuracyMeters = 12.0,
                speedMps = 1.5f,
                altitudeMeters = null,
                usedForPaint = true,
            ),
        )

        val out = ByteArrayOutputStream()
        GpxCodec.export(points, out)
        val xml = out.toString(StandardCharsets.UTF_8.name())

        assertTrue("GPX 1.1 ヘッダが含まれるべき", xml.contains("""version="1.1""""))
        assertTrue("高度要素が出力されるべき", xml.contains("<ele>12.5</ele>"))

        val parsed = GpxCodec.parse(ByteArrayInputStream(out.toByteArray()))
        assertEquals(2, parsed.size)
        assertEquals(35.681236, parsed[0].latitude, 1e-6)
        assertEquals(139.767125, parsed[0].longitude, 1e-6)
        assertEquals(1_700_000_000_000L, parsed[0].timeMillis)
        assertEquals(1_700_000_030_000L, parsed[1].timeMillis)
    }

    @Test
    fun `時間が大きく空いた地点の前後でtrksegが分割される`() {
        val points = listOf(
            TrackPointEntity(
                latitude = 35.68, longitude = 139.76,
                timeMillis = 1_700_000_000_000L,
                accuracyMeters = 10.0, speedMps = null, altitudeMeters = null, usedForPaint = true,
            ),
            TrackPointEntity(
                latitude = 35.70, longitude = 139.78,
                timeMillis = 1_700_000_000_000L + 20 * 60_000L, // 20分後
                accuracyMeters = 10.0, speedMps = null, altitudeMeters = null, usedForPaint = true,
            ),
        )
        val out = ByteArrayOutputStream()
        GpxCodec.export(points, out)
        val xml = out.toString(StandardCharsets.UTF_8.name())

        val segCount = Regex("<trkseg>").findAll(xml).count()
        assertEquals("20分空いたので2セグメントに分かれるべき", 2, segCount)
    }

    @Test
    fun `タイムゾーン付き時刻とwptや不正座標を安全に処理できる`() {
        val sample = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <wpt lat="35.0" lon="135.0"><time>2026-05-01T09:00:00+09:00</time></wpt>
              <trk><trkseg>
                <trkpt lat="999.0" lon="139.0"><time>2026-05-01T00:00:00Z</time></trkpt>
                <trkpt lat="35.68" lon="139.76"><time>2026-05-01T00:05:00Z</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val fixes = GpxCodec.parse(ByteArrayInputStream(sample.toByteArray(StandardCharsets.UTF_8)))
        assertEquals("不正緯度(999.0)は除外され2点だけ残るべき", 2, fixes.size)
        assertTrue("有効な時刻がパースされているべき", fixes.all { it.timeMillis > 0L })
    }
}
