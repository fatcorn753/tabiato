package com.fatcorn753.tabiato.mesh

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * 訪問済みメッシュの格子。
 *
 * 緯度経度を「0.001度ごと」のように切ると、日本の緯度ではマスが縦長になり、
 * 拡大したとき地図タイルと目地がズレる。そこで **地図タイルと同じ Web メルカトルの
 * 格子** をそのまま1マスとして使う。こうすると
 *
 *  - 座標 → マス番号が単純な計算だけで済む
 *  - 地図のタイル境界とマスの境界が完全に一致するので、描画時に継ぎ目が出ない
 *  - マス番号が整数2つ (x, y) なので、Long 1個に詰めて保存できる
 *
 * ズーム 19 のとき、日本の緯度(北緯35度)で 1マスは約 62.6m 四方になる。
 */
class MeshGrid(val zoom: Int = DEFAULT_ZOOM) {

    /** 一辺のマス数。ズーム19なら 524288。 */
    val gridSize: Int = 1 shl zoom

    private val gridSizeD: Double = gridSize.toDouble()

    // ---- 座標変換 ---------------------------------------------------------

    /** 経度 → 格子上の連続 x 座標（0 以上 gridSize 未満）。 */
    fun gridX(lon: Double): Double = (lon + 180.0) / 360.0 * gridSizeD

    /** 緯度 → 格子上の連続 y 座標。北が小さい値。 */
    fun gridY(lat: Double): Double {
        val clamped = lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        val s = sin(clamped * PI / 180.0)
        return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * gridSizeD
    }

    /** 格子上の x 座標 → 経度。 */
    fun lonOfGridX(x: Double): Double = x / gridSizeD * 360.0 - 180.0

    /** 格子上の y 座標 → 緯度。 */
    fun latOfGridY(y: Double): Double {
        val n = PI - 2.0 * PI * y / gridSizeD
        return 180.0 / PI * atan(sinh(n))
    }

    /** その地点が属するマスの番号。 */
    fun cellOf(lat: Double, lon: Double): Long =
        packCell(floor(gridX(lon)).toInt(), floor(gridY(lat)).toInt())

    /** マスの中心の緯度経度を [緯度, 経度] で返す。 */
    fun centerOf(cell: Long): DoubleArray {
        val x = cellX(cell)
        val y = cellY(cell)
        return doubleArrayOf(latOfGridY(y + 0.5), lonOfGridX(x + 0.5))
    }

    /** マスの四隅。[南端緯度, 西端経度, 北端緯度, 東端経度] の順。 */
    fun boundsOf(cell: Long): DoubleArray {
        val x = cellX(cell)
        val y = cellY(cell)
        return doubleArrayOf(
            latOfGridY((y + 1).toDouble()), // y が大きいほど南
            lonOfGridX(x.toDouble()),
            latOfGridY(y.toDouble()),
            lonOfGridX((x + 1).toDouble()),
        )
    }

    // ---- 実寸 -------------------------------------------------------------

    /**
     * その緯度における 1マスの一辺の長さ(メートル)。
     * メルカトル図法なので、赤道から離れるほど実寸は小さくなる。
     */
    fun cellSizeMeters(lat: Double): Double =
        EARTH_CIRCUMFERENCE_M * cos(lat * PI / 180.0) / gridSizeD

    /** メートル → その緯度における格子単位の長さ。 */
    fun metersToGridUnits(meters: Double, lat: Double): Double =
        meters / cellSizeMeters(lat)

    companion object {
        /** 日本の緯度で約 62.6m 四方。GPS 誤差(5〜15m)に埋もれず、道1本が1〜2マスに乗る。 */
        const val DEFAULT_ZOOM = 19

        /** Web メルカトルで表現できる緯度の限界。これを超える極域は地図自体が存在しない。 */
        const val MAX_LATITUDE = 85.05112878

        /** 赤道の全周(メートル)。WGS84。 */
        const val EARTH_CIRCUMFERENCE_M = 40_075_016.686

        private const val EARTH_RADIUS_M = 6_371_008.8

        fun packCell(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFF_FFFFL)

        fun cellX(cell: Long): Int = (cell shr 32).toInt()

        fun cellY(cell: Long): Int = (cell and 0xFFFF_FFFFL).toInt()

        /** 2地点間の距離(メートル)。ハバサイン。 */
        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = (lat2 - lat1) * PI / 180.0
            val dLon = (lon2 - lon1) * PI / 180.0
            val a = sin(dLat / 2).let { it * it } +
                cos(lat1 * PI / 180.0) * cos(lat2 * PI / 180.0) * sin(dLon / 2).let { it * it }
            return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(a)))
        }
    }
}
