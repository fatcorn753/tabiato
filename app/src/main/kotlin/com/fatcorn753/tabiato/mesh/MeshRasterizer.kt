package com.fatcorn753.tabiato.mesh

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** 塗り方。色は ARGB。 */
data class MeshStyle(
    /** 訪問済みのマスの色。既定は半透明の青緑。 */
    val visitedColor: Int = 0x804FC3A1.toInt(),
    /** 霧モードで未訪問を覆う色。 */
    val fogColor: Int = 0xB0202830.toInt(),
    /** 霧を晴らす表示にするか。false なら訪問済みを塗る表示。 */
    val fog: Boolean = false,
)

/**
 * 地図が要求してくる1枚のタイルに、その範囲の訪問済みマスだけを描く。
 *
 * マス1個を地図の図形オブジェクトとして置く実装にすると、数千マスで地図がカクつき
 * 1万マスで実用外になる。半年使えば必ず超える。そこで「タイル画像を自分で描いて渡す」
 * 方式にしている。地図側が描いた画像をキャッシュしてくれるので、
 * **マスが100万個あっても1枚あたりの描画コストは変わらない**。
 *
 * ここは Android の Bitmap ではなく素の IntArray に描く。おかげで
 * PC 上のテストで PNG に書き出して塗り跡を目視確認できる。
 */
class MeshRasterizer(
    private val grid: MeshGrid = MeshGrid(),
    private val style: MeshStyle = MeshStyle(),
) {

    /**
     * @param tileZoom 地図が要求しているズーム。メッシュのズームと違ってよい。
     * @return ARGB のピクセル列。描くものが何も無ければ null（地図側でタイルを省略できる）。
     */
    fun rasterize(
        index: VisitedCellIndex,
        tileX: Int,
        tileY: Int,
        tileZoom: Int,
        tileSizePx: Int = DEFAULT_TILE_SIZE,
    ): IntArray? {
        // タイル1枚がメッシュ何マスぶんか。地図を引くと大きく、寄ると1未満になる。
        val cellsPerTile = Math.pow(2.0, (grid.zoom - tileZoom).toDouble())
        val originX = tileX * cellsPerTile
        val originY = tileY * cellsPerTile
        val pxPerCell = tileSizePx / cellsPerTile

        val minX = floor(originX).toInt()
        val maxX = ceil(originX + cellsPerTile).toInt() - 1
        val minY = floor(originY).toInt()
        val maxY = ceil(originY + cellsPerTile).toInt() - 1

        val pixels = IntArray(tileSizePx * tileSizePx)
        if (style.fog) pixels.fill(style.fogColor)

        var painted = 0
        val color = if (style.fog) 0 else style.visitedColor

        index.forEachInRect(minX, minY, maxX, maxY) { cx, cy ->
            // 左右の端をどちらも四捨五入で決める。隣り合うマスが必ず同じ境界値になるので
            // 継ぎ目に1pxの隙間が出ない。
            var left = ((cx - originX) * pxPerCell).roundToInt()
            var right = ((cx + 1 - originX) * pxPerCell).roundToInt()
            var top = ((cy - originY) * pxPerCell).roundToInt()
            var bottom = ((cy + 1 - originY) * pxPerCell).roundToInt()

            // 地図を引いてマスが1px未満になっても消えないようにする。
            // 日本全体を見たときに移動の筋が見えるのはこの1行のおかげ。
            if (right <= left) right = left + 1
            if (bottom <= top) bottom = top + 1

            left = left.coerceIn(0, tileSizePx)
            right = right.coerceIn(0, tileSizePx)
            top = top.coerceIn(0, tileSizePx)
            bottom = bottom.coerceIn(0, tileSizePx)
            if (left >= right || top >= bottom) return@forEachInRect

            // 上書き（合成ではなく代入）する。重なっても色が濃くならないので、
            // 半透明の塗りが均一に見える。
            for (py in top until bottom) {
                val row = py * tileSizePx
                java.util.Arrays.fill(pixels, row + left, row + right, color)
            }
            painted++
        }

        if (painted == 0 && !style.fog) return null
        return pixels
    }

    companion object {
        const val DEFAULT_TILE_SIZE = 256
    }
}
