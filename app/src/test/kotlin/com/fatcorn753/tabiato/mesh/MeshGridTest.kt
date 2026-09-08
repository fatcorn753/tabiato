package com.fatcorn753.tabiato.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshGridTest {

    /** ズーム0では世界全体が1マス。中心が (0.5, 0.5) になるのは図法の定義そのもの。 */
    @Test
    fun `ズーム0で世界の中心が格子の中心になる`() {
        val g = MeshGrid(zoom = 0)
        assertEquals(0.5, g.gridX(0.0), 1e-12)
        assertEquals(0.5, g.gridY(0.0), 1e-12)
        assertEquals(0.0, g.gridX(-180.0), 1e-12)
        assertEquals(1.0, g.gridX(180.0), 1e-12)
    }

    @Test
    fun `日本の緯度で1マスが約63mになる`() {
        val g = MeshGrid() // zoom 19
        val meters = g.cellSizeMeters(35.0)
        // 40075016.686 * cos(35°) / 2^19 = 62.6m
        assertEquals(62.6, meters, 0.2)
    }

    @Test
    fun `赤道から離れるほど1マスの実寸は小さくなる`() {
        val g = MeshGrid()
        assertTrue(g.cellSizeMeters(0.0) > g.cellSizeMeters(35.0))
        assertTrue(g.cellSizeMeters(35.0) > g.cellSizeMeters(60.0))
    }

    @Test
    fun `マス番号の詰め込みと取り出しが一致する`() {
        for (x in listOf(0, 1, 12345, 524287)) {
            for (y in listOf(0, 1, 99999, 524287)) {
                val key = MeshGrid.packCell(x, y)
                assertEquals(x, MeshGrid.cellX(key))
                assertEquals(y, MeshGrid.cellY(key))
            }
        }
    }

    @Test
    fun `マスの中心を取り出して戻すと同じマスになる`() {
        val g = MeshGrid()
        val points = listOf(
            35.681236 to 139.767125, // 東京駅
            43.068564 to 141.350857, // 札幌駅
            26.212401 to 127.679010, // 那覇
            -33.868820 to 151.209290, // シドニー（南半球）
            51.507351 to -0.127758, // ロンドン（西経）
        )
        for ((lat, lon) in points) {
            val cell = g.cellOf(lat, lon)
            val center = g.centerOf(cell)
            assertEquals("$lat,$lon の往復", cell, g.cellOf(center[0], center[1]))
        }
    }

    @Test
    fun `マスの範囲は北が上で東が右になっている`() {
        val g = MeshGrid()
        val cell = g.cellOf(35.681236, 139.767125)
        val b = g.boundsOf(cell) // [南, 西, 北, 東]
        assertTrue("南 < 北", b[0] < b[2])
        assertTrue("西 < 東", b[1] < b[3])
        assertTrue("元の緯度が範囲内", b[0] <= 35.681236 && 35.681236 <= b[2])
        assertTrue("元の経度が範囲内", b[1] <= 139.767125 && 139.767125 <= b[3])
    }

    @Test
    fun `隣り合うマスの境界が一致する`() {
        val g = MeshGrid()
        val cell = g.cellOf(35.681236, 139.767125)
        val east = MeshGrid.packCell(MeshGrid.cellX(cell) + 1, MeshGrid.cellY(cell))
        // 元のマスの東端と、東隣のマスの西端が同じ経度＝継ぎ目に隙間がない
        assertEquals(g.boundsOf(cell)[3], g.boundsOf(east)[1], 1e-9)
    }

    @Test
    fun `距離計算が実測とおおむね合う`() {
        // 東京駅 → 新宿駅は直線で約 6.3km
        val d = MeshGrid.distanceMeters(35.681236, 139.767125, 35.690921, 139.700258)
        assertEquals(6300.0, d, 200.0)
    }
}
