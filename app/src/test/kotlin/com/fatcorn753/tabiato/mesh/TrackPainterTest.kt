package com.fatcorn753.tabiato.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class TrackPainterTest {

    private val grid = MeshGrid()

    /** 東京駅あたりを基点に、北へ metersNorth・東へ metersEast 進んだ地点。 */
    private fun at(metersNorth: Double, metersEast: Double, timeMillis: Long, accuracy: Double = 10.0): Fix {
        val baseLat = 35.681236
        val baseLon = 139.767125
        val lat = baseLat + metersNorth / 111_320.0
        val lon = baseLon + metersEast / (111_320.0 * cos(baseLat * Math.PI / 180.0))
        return Fix(lat, lon, timeMillis, accuracy)
    }

    /**
     * マスの集合がひと続きか（斜め隣接も許す）を調べる。
     * ここが false になるのが、この種のアプリで最も起きやすい「塗り跡が点線になる」不具合。
     */
    private fun isConnected(cells: Set<Long>): Boolean {
        if (cells.isEmpty()) return true
        val seen = HashSet<Long>()
        val stack = ArrayDeque<Long>()
        stack.addLast(cells.first())
        seen.add(cells.first())
        while (stack.isNotEmpty()) {
            val c = stack.removeLast()
            val cx = MeshGrid.cellX(c)
            val cy = MeshGrid.cellY(c)
            for (dx in -1..1) for (dy in -1..1) {
                if (dx == 0 && dy == 0) continue
                val n = MeshGrid.packCell(cx + dx, cy + dy)
                if (n in cells && seen.add(n)) stack.addLast(n)
            }
        }
        return seen.size == cells.size
    }

    // ---- 補間が効いていること ------------------------------------------------

    @Test
    fun `10秒ごとの車の速さでも塗り跡が途切れない`() {
        // 時速60km = 10秒で約167m進む。マス(約63m)より遥かに大きいので、
        // 補間が無ければ確実に点線になる。
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        val all = LinkedHashSet<Long>()
        for (i in 0..20) {
            val r = painter.accept(at(metersNorth = 0.0, metersEast = i * 167.0, timeMillis = i * 10_000L))
            assertTrue("採用されるはず", r.accepted)
            if (i > 0) assertTrue("補間されるはず(i=$i): ${r.note}", r.interpolated)
            all.addAll(r.cells.toList())
        }
        assertTrue("塗り跡がひと続きでない＝点線になっている", isConnected(all))
        // 3.3km を約63mのマスで塗るので、最低でも50マスは並ぶ
        assertTrue("マス数が少なすぎる: ${all.size}", all.size >= 50)
    }

    @Test
    fun `斜めに歩いても塗り跡が途切れない`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        val all = LinkedHashSet<Long>()
        for (i in 0..30) {
            val r = painter.accept(at(i * 40.0, i * 95.0, i * 5_000L))
            all.addAll(r.cells.toList())
        }
        assertTrue("斜め移動で点線になっている", isConnected(all))
    }

    @Test
    fun `補間が無い場合は実際に点線になる`() {
        // 上のテストが「補間のおかげで繋がっている」ことを示すための対照実験。
        // 各測位を独立に扱う（＝毎回 reset）と、同じ入力でも繋がらないはず。
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        val all = LinkedHashSet<Long>()
        for (i in 0..20) {
            painter.reset()
            all.addAll(painter.accept(at(0.0, i * 167.0, i * 10_000L)).cells.toList())
        }
        assertFalse("補間なしでも繋がってしまうならテストが無意味", isConnected(all))
    }

    // ---- 足切りが効いていること ----------------------------------------------

    @Test
    fun `誤差の大きい測位は捨てられる`() {
        val painter = TrackPainter(grid)
        val r = painter.accept(at(0.0, 0.0, 0L, accuracy = 120.0))
        assertFalse(r.accepted)
        assertEquals(0, r.cells.size)
    }

    @Test
    fun `誤差の大きい測位は次の線の基点にもならない`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        painter.accept(at(0.0, 0.0, 0L))
        painter.accept(at(0.0, 50_000.0, 10_000L, accuracy = 300.0)) // 遠くの外れ値
        val r = painter.accept(at(0.0, 100.0, 20_000L))
        assertTrue(r.accepted)
        assertTrue("外れ値ではなく直前の正常な点から結ばれるべき", r.interpolated)
    }

    @Test
    fun `飛行機の速さでは線で結ばない`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        painter.accept(at(0.0, 0.0, 0L))
        // 10秒で5km＝時速1800km
        val r = painter.accept(at(0.0, 5_000.0, 10_000L))
        assertTrue(r.accepted)
        assertFalse("通っていない土地が一直線に塗られてしまう", r.interpolated)
        assertTrue(r.cells.isNotEmpty())
    }

    @Test
    fun `長時間空いたら線で結ばない`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        painter.accept(at(0.0, 0.0, 0L))
        val r = painter.accept(at(0.0, 300.0, 60 * 60_000L)) // 1時間後
        assertFalse(r.interpolated)
    }

    @Test
    fun `記録開始直後は点だけ塗る`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        val r = painter.accept(at(0.0, 0.0, 0L))
        assertTrue(r.accepted)
        assertFalse(r.interpolated)
        assertEquals("筆の太さ0なら1マスだけ", 1, r.cells.size)
    }

    // ---- 筆の太さ ------------------------------------------------------------

    @Test
    fun `筆を太くすると塗られるマスが増える`() {
        val thin = TrackPainter(grid, PaintConfig(brushMeters = 0.0)).accept(at(0.0, 0.0, 0L))
        val thick = TrackPainter(grid, PaintConfig(brushMeters = 100.0)).accept(at(0.0, 0.0, 0L))
        assertEquals(1, thin.cells.size)
        assertTrue("100m の筆なら周囲も塗られるはず: ${thick.cells.size}", thick.cells.size >= 9)
    }

    // ---- 異常系 --------------------------------------------------------------

    @Test
    fun `日付変更線をまたいでも処理が爆発しない`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 25.0))
        painter.accept(Fix(0.0, 179.999, 0L, 10.0))
        val r = painter.accept(Fix(0.0, -179.999, 10_000L, 10.0))
        assertTrue(r.accepted)
        assertFalse(r.interpolated)
        assertTrue("塗るマスが爆発している: ${r.cells.size}", r.cells.size < 100)
    }

    @Test
    fun `時刻が巻き戻っても線で結ばない`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        painter.accept(at(0.0, 0.0, 10_000L))
        val r = painter.accept(at(0.0, 100.0, 0L))
        assertFalse(r.interpolated)
    }

    @Test
    fun `同じ場所に留まっても同じマスを返し続ける`() {
        val painter = TrackPainter(grid, PaintConfig(brushMeters = 0.0))
        val first = painter.accept(at(0.0, 0.0, 0L)).cells.single()
        for (i in 1..5) {
            val r = painter.accept(at(0.0, 0.0, i * 5_000L))
            assertEquals(first, r.cells.single())
        }
    }

    // ---- 幾何計算そのもの ----------------------------------------------------

    @Test
    fun `線分がマスを貫くとき距離0になる`() {
        // 水平線が正方形の真ん中を突き抜ける（端点はどちらも外）
        assertEquals(0.0, segmentAabbDistance(-5.0, 0.5, 5.0, 0.5, 0.0, 0.0, 1.0, 1.0), 1e-12)
    }

    @Test
    fun `線分がマスから離れているとき正しい距離になる`() {
        // 正方形(0,0)-(1,1) の右に3だけ離れた縦線
        assertEquals(3.0, segmentAabbDistance(4.0, -5.0, 4.0, 5.0, 0.0, 0.0, 1.0, 1.0), 1e-12)
    }

    @Test
    fun `点がマスの角の外にあるとき斜めの距離になる`() {
        // (2,2) から正方形(0,0)-(1,1) の角(1,1)までは √2
        assertEquals(Math.sqrt(2.0), pointAabbDistance(2.0, 2.0, 0.0, 0.0, 1.0, 1.0), 1e-12)
    }
}
