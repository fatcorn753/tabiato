package com.fatcorn753.tabiato.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt

class MeshRasterizerTest {

    private val grid = MeshGrid()

    // ---- 描画の性質 ----------------------------------------------------------

    @Test
    fun `訪問済みが1つも無いタイルは描画を省略できる`() {
        val r = MeshRasterizer(grid)
        assertNull("空タイルは null を返して地図側の負荷を減らす", r.rasterize(VisitedCellIndex.EMPTY, 0, 0, 10))
    }

    @Test
    fun `タイルの継ぎ目に隙間ができない`() {
        // 横一直線に塗ったマス列が、タイル境界をまたいでも途切れないことを確かめる。
        // ここが崩れると、地図上に格子状の白い筋が出る。
        val meshZoom = grid.zoom
        val tileZoom = meshZoom - 3 // 1タイル = 8マス
        val tileX = 1000
        val tileY = 500
        val cellY = tileY * 8 + 3

        val cells = (tileX * 8 until (tileX + 2) * 8).map { MeshGrid.packCell(it, cellY) }
        val index = VisitedCellIndex.of(cells)
        val r = MeshRasterizer(grid, MeshStyle(visitedColor = 0xFFFF0000.toInt()))

        val left = r.rasterize(index, tileX, tileY, tileZoom, 256)!!
        val right = r.rasterize(index, tileX + 1, tileY, tileZoom, 256)!!

        val row = (3 * 256 / 8) + 2 // 塗った行の内側
        assertTrue("左タイルの右端が塗られていない", left[row * 256 + 255] != 0)
        assertTrue("右タイルの左端が塗られていない", right[row * 256 + 0] != 0)
    }

    @Test
    fun `重なって描かれても色が濃くならない`() {
        // 地図をうんと引くとマス同士が1px未満になり重なる。合成ではなく上書きにしてあるので
        // どこも同じ色でなければならない（濃淡が出ると塗りムラに見える）。
        val color = 0x804FC3A1.toInt()
        val baseX = 5000
        val baseY = 3000
        val cells = (0 until 400).flatMap { x -> (0 until 400).map { y -> MeshGrid.packCell(baseX + x, baseY + y) } }

        // 1タイル=1024マスにすると1マスが 0.25px になり、隣同士が必ず重なる。
        val shift = 10
        val tileZoom = grid.zoom - shift
        val r = MeshRasterizer(grid, MeshStyle(visitedColor = color))
        val px = r.rasterize(VisitedCellIndex.of(cells), baseX shr shift, baseY shr shift, tileZoom, 256)!!

        val distinct = px.filter { it != 0 }.distinct()
        assertEquals("塗られた色は1種類であるべき: $distinct", listOf(color), distinct)
    }

    @Test
    fun `地図を引いてもマスが消えない`() {
        // マス1個が1px未満になるズームでも、点として残ること。
        val index = VisitedCellIndex.of(listOf(grid.cellOf(35.681236, 139.767125)))
        val cell = MeshGrid.cellX(index.toLongArray()[0]) to MeshGrid.cellY(index.toLongArray()[0])
        val tileZoom = 8
        val shift = grid.zoom - tileZoom
        val px = MeshRasterizer(grid).rasterize(index, cell.first shr shift, cell.second shr shift, tileZoom, 256)
        assertNotNull("引いたときにマスが消えている", px)
        assertTrue(px!!.count { it != 0 } >= 1)
    }

    @Test
    fun `霧モードでは未訪問が覆われ訪問済みが抜ける`() {
        val fogColor = 0xFF000000.toInt()
        val index = VisitedCellIndex.of(listOf(MeshGrid.packCell(1000 * 8 + 4, 500 * 8 + 4)))
        val r = MeshRasterizer(grid, MeshStyle(fogColor = fogColor, fog = true))
        val px = r.rasterize(index, 1000, 500, grid.zoom - 3, 256)!!
        assertTrue("霧が張られていない", px.any { it == fogColor })
        assertTrue("訪問済みが抜けていない", px.any { it == 0 })
    }

    @Test
    fun `ヒートマップモードでは訪問回数に応じた色で塗り分けられる`() {
        val tileX = 1000
        val tileY = 500
        val c1 = MeshGrid.packCell(tileX * 8 + 1, tileY * 8 + 1)
        val c2 = MeshGrid.packCell(tileX * 8 + 3, tileY * 8 + 1)
        val c3 = MeshGrid.packCell(tileX * 8 + 5, tileY * 8 + 1)
        val c4 = MeshGrid.packCell(tileX * 8 + 7, tileY * 8 + 1)

        val index = VisitedCellIndex.ofCounts(mapOf(c1 to 1, c2 to 3, c3 to 7, c4 to 15))
        assertEquals(1, index.visitCountOf(c1))
        assertEquals(15, index.visitCountOf(c4))

        val style = MeshStyle(mode = RenderMode.HEATMAP)
        val px = MeshRasterizer(grid, style).rasterize(index, tileX, tileY, grid.zoom - 3, 256)!!

        val expected = MeshStyle.DEFAULT_HEATMAP_COLORS.toSet()
        val actual = px.filter { it != 0 }.toSet()
        assertEquals("4段階のヒートマップ色がすべて描かれているべき", expected, actual)
    }

    @Test
    fun `引いたズームでヒートマップのマスが重なると訪問回数が多い色が優先される`() {
        val baseX = 8000
        val baseY = 4000
        // 同じ 1px に潰れる隣り合う2マスに、1回と12回を配置する。
        val low = MeshGrid.packCell(baseX, baseY)
        val high = MeshGrid.packCell(baseX + 1, baseY)
        val index = VisitedCellIndex.ofCounts(mapOf(low to 1, high to 12))

        val shift = 10
        val style = MeshStyle(mode = RenderMode.HEATMAP)
        val px = MeshRasterizer(grid, style).rasterize(index, baseX shr shift, baseY shr shift, grid.zoom - shift, 256)!!

        val highColor = style.heatmapColorFor(12)
        assertTrue("訪問回数が多いマス($highColor)が優先されて残るべき", px.any { it == highColor })
    }

    // ---- 目視確認用の書き出し ------------------------------------------------

    /**
     * 合成した移動ログを塗って PNG に書き出す。
     * 地図SDKもAPIキーも実機も要らずに、塗り跡の見た目を確認できる。
     */
    @Test
    fun `合成した移動ログを画像に書き出す`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 20.0))
        val cells = LinkedHashSet<Long>()
        var t = 0L

        fun move(fromN: Double, fromE: Double, toN: Double, toE: Double, speedMps: Double, intervalSec: Long) {
            val dist = Math.hypot(toN - fromN, toE - fromE)
            val steps = maxOf(1, (dist / (speedMps * intervalSec)).roundToInt())
            for (i in 0..steps) {
                val f = i.toDouble() / steps
                cells += painter.accept(
                    fixAt(fromN + (toN - fromN) * f, fromE + (toE - fromE) * f, t),
                ).cells.toList()
                t += intervalSec * 1000
            }
        }

        // 街区を一周する散歩（歩き 1.4m/s、10秒間隔）
        move(0.0, 0.0, 0.0, 700.0, 1.4, 10)
        move(0.0, 700.0, 500.0, 700.0, 1.4, 10)
        move(500.0, 700.0, 500.0, 0.0, 1.4, 10)
        move(500.0, 0.0, 0.0, 0.0, 1.4, 10)
        // 自転車で北東へ（6m/s、10秒間隔＝60mおき）
        move(0.0, 0.0, 1400.0, 1400.0, 6.0, 10)
        // 車で東へ（15m/s、10秒間隔＝150mおき。補間が無ければ確実に点線になる区間）
        move(1400.0, 1400.0, 1500.0, 3400.0, 15.0, 10)

        val index = VisitedCellIndex.of(cells)
        // 経路は約6.4km。約63mのマスに幅20mの筆なので、100本強の芯が1〜2マス幅に太る。
        assertTrue("塗られたマスが少なすぎる: ${index.size}", index.size in 150..400)

        val outDir = File("build/mesh-preview").apply { mkdirs() }
        writeStitched(index, tileZoom = 16, outFile = File(outDir, "01-zoom16-塗りつぶし.png"))
        writeStitched(index, tileZoom = 18, outFile = File(outDir, "02-zoom18-拡大.png"))
        writeStitched(index, tileZoom = 13, outFile = File(outDir, "03-zoom13-引き.png"))
        writeStitched(
            index, tileZoom = 16, outFile = File(outDir, "04-zoom16-霧モード.png"),
            style = MeshStyle(fog = true),
        )
        println("書き出し先: ${outDir.absolutePath}")
    }

    // ---- ここから下は補助 ----------------------------------------------------

    private fun fixAt(metersNorth: Double, metersEast: Double, timeMillis: Long): Fix {
        val baseLat = 35.681236
        val baseLon = 139.767125
        return Fix(
            latitude = baseLat + metersNorth / 111_320.0,
            longitude = baseLon + metersEast / (111_320.0 * cos(baseLat * Math.PI / 180.0)),
            timeMillis = timeMillis,
            accuracyMeters = 12.0,
        )
    }

    /** 訪問範囲を覆うタイルを並べて描き、1枚の PNG にする。 */
    private fun writeStitched(
        index: VisitedCellIndex,
        tileZoom: Int,
        outFile: File,
        style: MeshStyle = MeshStyle(),
        tileSize: Int = 256,
    ) {
        val all = index.toLongArray()
        val shift = grid.zoom - tileZoom
        var tx0 = Int.MAX_VALUE; var tx1 = Int.MIN_VALUE
        var ty0 = Int.MAX_VALUE; var ty1 = Int.MIN_VALUE
        for (c in all) {
            val tx = MeshGrid.cellX(c) shr shift
            val ty = MeshGrid.cellY(c) shr shift
            if (tx < tx0) tx0 = tx; if (tx > tx1) tx1 = tx
            if (ty < ty0) ty0 = ty; if (ty > ty1) ty1 = ty
        }
        val cols = tx1 - tx0 + 1
        val rows = ty1 - ty0 + 1
        val w = cols * tileSize
        val h = rows * tileSize

        // 地図の代わりに紙色を敷き、タイル境界に薄い線を引いて継ぎ目を見えるようにする。
        val canvas = IntArray(w * h) { 0xFFF2F0EB.toInt() }
        val line = 0xFFD8D4CC.toInt()
        for (i in 0..cols) {
            val x = (i * tileSize).coerceAtMost(w - 1)
            for (y in 0 until h) canvas[y * w + x] = line
        }
        for (i in 0..rows) {
            val y = (i * tileSize).coerceAtMost(h - 1)
            for (x in 0 until w) canvas[y * w + x] = line
        }

        val rasterizer = MeshRasterizer(grid, style)
        for (ty in ty0..ty1) {
            for (tx in tx0..tx1) {
                val px = rasterizer.rasterize(index, tx, ty, tileZoom, tileSize) ?: continue
                for (y in 0 until tileSize) {
                    for (x in 0 until tileSize) {
                        val src = px[y * tileSize + x]
                        if (src ushr 24 == 0) continue
                        val di = ((ty - ty0) * tileSize + y) * w + (tx - tx0) * tileSize + x
                        canvas[di] = blend(src, canvas[di])
                    }
                }
            }
        }

        PngWriter.write(outFile, w, h, canvas)
    }

    /** 半透明の src を dst の上に重ねる。実際の地図上での見え方を再現するため。 */
    private fun blend(src: Int, dst: Int): Int {
        val a = (src ushr 24) and 0xFF
        if (a == 255) return src
        val ia = 255 - a
        fun ch(shift: Int) =
            ((((src shr shift) and 0xFF) * a + ((dst shr shift) and 0xFF) * ia) / 255) and 0xFF
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
