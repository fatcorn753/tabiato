package com.fatcorn753.tabiato.mesh

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** 地図上のメッシュ表示モード。 */
enum class RenderMode(val label: String) {
    /** 訪問済みマスを半透明色で塗りつぶす。 */
    FILL("塗りつぶし"),

    /** 未訪問エリアを霧で覆い、訪問済みだけ晴らす。 */
    FOG("霧"),

    /** 訪問回数に応じてグラデーション色で塗り分ける。 */
    HEATMAP("ヒートマップ"),
}

/** 塗り方。色は ARGB。 */
data class MeshStyle(
    /** 訪問済みのマスの色。既定は半透明の青緑。 */
    val visitedColor: Int = 0x804FC3A1.toInt(),
    /** 霧モードで未訪問を覆う色。 */
    val fogColor: Int = 0xB0202830.toInt(),
    /** 霧を晴らす表示にするか。後方互換のために残しており、[mode] より優先されるのは true のときのみ。 */
    val fog: Boolean = false,
    /** 表示モード。 */
    val mode: RenderMode = if (fog) RenderMode.FOG else RenderMode.FILL,
    /** ヒートマップの4段階カラー（1回 / 2〜3回 / 4〜9回 / 10回以上）。 */
    val heatmapColors: IntArray = DEFAULT_HEATMAP_COLORS,
) {
    val effectiveMode: RenderMode
        get() = if (fog) RenderMode.FOG else mode

    fun heatmapColorFor(visitCount: Int): Int {
        val bucket = when {
            visitCount <= 1 -> 0
            visitCount <= 3 -> 1
            visitCount <= 9 -> 2
            else -> 3
        }
        return heatmapColors[bucket.coerceAtMost(heatmapColors.lastIndex)]
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeshStyle) return false
        return visitedColor == other.visitedColor &&
            fogColor == other.fogColor &&
            fog == other.fog &&
            mode == other.mode &&
            heatmapColors.contentEquals(other.heatmapColors)
    }

    override fun hashCode(): Int {
        var result = visitedColor
        result = 31 * result + fogColor
        result = 31 * result + fog.hashCode()
        result = 31 * result + mode.hashCode()
        result = 31 * result + heatmapColors.contentHashCode()
        return result
    }

    companion object {
        val DEFAULT_HEATMAP_COLORS = intArrayOf(
            0x7838BDF8,          // 1回: 淡いスカイブルー
            0x8834D399.toInt(),  // 2〜3回: エメラルド
            0x98F59E0B.toInt(),  // 4〜9回: アンバー
            0xB0EF4444.toInt(),  // 10回以上: コーラルレッド
        )

        /** 霧の色を不透明度 (0.0〜1.0) から生成する。 */
        fun fogColorWithOpacity(opacity: Float): Int {
            val alpha = (opacity.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
            return (alpha shl 24) or 0x001B2430
        }
    }
}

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

        val mode = style.effectiveMode
        val pixels = IntArray(tileSizePx * tileSizePx)
        if (mode == RenderMode.FOG) pixels.fill(style.fogColor)

        var painted = 0

        if (mode == RenderMode.HEATMAP) {
            // 引いたズームで複数マスが同じピクセルに重なるとき、訪問回数が高い色を優先して残す。
            val maxBucket = ByteArray(tileSizePx * tileSizePx)
            index.forEachInRectWithCount(minX, minY, maxX, maxY) { cx, cy, visitCount ->
                var left = ((cx - originX) * pxPerCell).roundToInt()
                var right = ((cx + 1 - originX) * pxPerCell).roundToInt()
                var top = ((cy - originY) * pxPerCell).roundToInt()
                var bottom = ((cy + 1 - originY) * pxPerCell).roundToInt()

                if (right <= left) right = left + 1
                if (bottom <= top) bottom = top + 1

                left = left.coerceIn(0, tileSizePx)
                right = right.coerceIn(0, tileSizePx)
                top = top.coerceIn(0, tileSizePx)
                bottom = bottom.coerceIn(0, tileSizePx)
                if (left >= right || top >= bottom) return@forEachInRectWithCount

                val level = when {
                    visitCount <= 1 -> 1
                    visitCount <= 3 -> 2
                    visitCount <= 9 -> 3
                    else -> 4
                }.toByte()
                val color = style.heatmapColorFor(visitCount)

                for (py in top until bottom) {
                    val row = py * tileSizePx
                    for (px in left until right) {
                        val idx = row + px
                        if (level >= maxBucket[idx]) {
                            maxBucket[idx] = level
                            pixels[idx] = color
                        }
                    }
                }
                painted++
            }
        } else {
            val color = if (mode == RenderMode.FOG) 0 else style.visitedColor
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
        }

        if (painted == 0 && mode != RenderMode.FOG) return null
        return pixels
    }

    companion object {
        const val DEFAULT_TILE_SIZE = 256
    }
}
