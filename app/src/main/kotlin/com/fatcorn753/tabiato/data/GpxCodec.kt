package com.fatcorn753.tabiato.data

import com.fatcorn753.tabiato.mesh.Fix
import org.w3c.dom.Element
import java.io.BufferedWriter
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 標準 GPX 1.1 形式のインポート / エクスポート。
 * Android SDK に依存しないため、JVM 上でそのまま単体テストできる。
 */
object GpxCodec {

    private const val SEGMENT_GAP_MILLIS = 10 * 60_000L
    private const val DEFAULT_GPX_ACCURACY_METERS = 15.0

    /** 生の測位ログを GPX 1.1 XML として書き出す。 */
    fun export(points: List<TrackPointEntity>, out: OutputStream) {
        val writer = BufferedWriter(OutputStreamWriter(out, StandardCharsets.UTF_8))
        writer.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        writer.appendLine(
            """<gpx version="1.1" creator="tabiato" xmlns="http://www.topografix.com/GPX/1/1">""",
        )
        writer.appendLine("  <trk>")
        writer.appendLine("    <name>tabiato footprints</name>")

        if (points.isNotEmpty()) {
            val sorted = points.sortedBy { it.timeMillis }
            writer.appendLine("    <trkseg>")
            var prevTime = sorted.first().timeMillis
            for (pt in sorted) {
                if (pt.timeMillis - prevTime > SEGMENT_GAP_MILLIS) {
                    writer.appendLine("    </trkseg>")
                    writer.appendLine("    <trkseg>")
                }
                writer.append("""      <trkpt lat="${pt.latitude}" lon="${pt.longitude}">""")
                writer.newLine()
                pt.altitudeMeters?.let { ele ->
                    writer.appendLine("        <ele>$ele</ele>")
                }
                writer.appendLine("        <time>${Instant.ofEpochMilli(pt.timeMillis)}</time>")
                writer.appendLine("      </trkpt>")
                prevTime = pt.timeMillis
            }
            writer.appendLine("    </trkseg>")
        }

        writer.appendLine("  </trk>")
        writer.appendLine("</gpx>")
        writer.flush()
    }

    /** GPX XML から測位列（`<trkpt>` および `<wpt>`）を読み取る。 */
    fun parse(input: InputStream): List<Fix> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // XXE 対策
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(input)
        val result = ArrayList<Fix>()

        for (tag in listOf("trkpt", "wpt")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val elem = nodes.item(i) as? Element ?: continue
                val lat = elem.getAttribute("lat").toDoubleOrNull() ?: continue
                val lon = elem.getAttribute("lon").toDoubleOrNull() ?: continue
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

                val timeText = elem.getElementsByTagName("time")
                    .takeIf { it.length > 0 }
                    ?.item(0)
                    ?.textContent
                    ?.trim()
                val timeMillis = parseTimeMillis(timeText) ?: 0L

                result += Fix(
                    latitude = lat,
                    longitude = lon,
                    timeMillis = timeMillis,
                    accuracyMeters = DEFAULT_GPX_ACCURACY_METERS,
                )
            }
        }
        return result
    }

    private fun parseTimeMillis(text: String?): Long? {
        if (text.isNullOrBlank()) return null
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
    }
}
