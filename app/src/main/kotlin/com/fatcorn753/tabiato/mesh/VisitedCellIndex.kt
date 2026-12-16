package com.fatcorn753.tabiato.mesh

/**
 * 訪問済みマスを、描画時に「この範囲のマスだけ」を高速に取り出せる形で持つ。
 *
 * マス番号は上位32bitが x、下位32bitが y なので、Long として並べ替えると
 * 自動的に「x順、その中でy順」に並ぶ。おかげで x の範囲は二分探索で
 * 連続した区間として切り出せる。20万マスでも 1.6MB（回数付きでも 2.0MB）しか使わない。
 */
class VisitedCellIndex private constructor(
    private val sorted: LongArray,
    private val counts: ShortArray?,
) {

    val size: Int get() = sorted.size

    operator fun contains(cell: Long): Boolean = sorted.binarySearch(cell) >= 0

    /** マスの訪問回数。未訪問なら 0。回数情報を持たない場合は訪問済み=1。 */
    fun visitCountOf(cell: Long): Int {
        val idx = sorted.binarySearch(cell)
        if (idx < 0) return 0
        return counts?.get(idx)?.toInt()?.and(0xFFFF) ?: 1
    }

    /** 全マスを番号順に。統計や書き出し用。 */
    fun toLongArray(): LongArray = sorted.copyOf()

    /**
     * 指定した矩形（マス番号の範囲、両端を含む）に入るマスだけを渡す。
     * 呼び出し1回ぶんのラムダ生成しか起きないので、タイル1枚ごとに呼んで問題ない。
     */
    fun forEachInRect(minX: Int, minY: Int, maxX: Int, maxY: Int, action: (cx: Int, cy: Int) -> Unit) {
        if (minX > maxX || minY > maxY || sorted.isEmpty()) return
        var i = lowerBound(MeshGrid.packCell(minX, 0))
        val end = lowerBound(MeshGrid.packCell(maxX + 1, 0))
        while (i < end) {
            val cell = sorted[i]
            val cy = MeshGrid.cellY(cell)
            if (cy in minY..maxY) action(MeshGrid.cellX(cell), cy)
            i++
        }
    }

    /** 訪問回数つきで矩形内のマスを走査する。ヒートマップ描画用。 */
    fun forEachInRectWithCount(
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int,
        action: (cx: Int, cy: Int, visitCount: Int) -> Unit,
    ) {
        if (minX > maxX || minY > maxY || sorted.isEmpty()) return
        var i = lowerBound(MeshGrid.packCell(minX, 0))
        val end = lowerBound(MeshGrid.packCell(maxX + 1, 0))
        while (i < end) {
            val cell = sorted[i]
            val cy = MeshGrid.cellY(cell)
            if (cy in minY..maxY) {
                val count = counts?.get(i)?.toInt()?.and(0xFFFF) ?: 1
                action(MeshGrid.cellX(cell), cy, count)
            }
            i++
        }
    }

    /** key 以上が最初に現れる位置。 */
    private fun lowerBound(key: Long): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        val EMPTY = VisitedCellIndex(LongArray(0), null)

        /** 重複を含んでいてよい。並べ替えと重複除去はここで行う。 */
        fun of(cells: LongArray): VisitedCellIndex {
            if (cells.isEmpty()) return EMPTY
            val work = cells.copyOf()
            work.sort()
            var n = 1
            for (i in 1 until work.size) {
                if (work[i] != work[n - 1]) work[n++] = work[i]
            }
            return VisitedCellIndex(work.copyOf(n), null)
        }

        fun of(cells: Collection<Long>): VisitedCellIndex =
            of(LongArray(cells.size).also { arr ->
                var i = 0
                for (c in cells) arr[i++] = c
            })

        /**
         * マス番号と訪問回数のマップから索引を作る。
         * ヒートマップ表示で訪問回数に応じた色分けを行うために使う。
         */
        fun ofCounts(cellCounts: Map<Long, Int>): VisitedCellIndex {
            if (cellCounts.isEmpty()) return EMPTY
            val keys = LongArray(cellCounts.size)
            var idx = 0
            for (key in cellCounts.keys) keys[idx++] = key
            keys.sort()

            val counts = ShortArray(keys.size)
            for (i in keys.indices) {
                val c = (cellCounts[keys[i]] ?: 1).coerceIn(1, 0xFFFF)
                counts[i] = c.toShort()
            }
            return VisitedCellIndex(keys, counts)
        }
    }
}
