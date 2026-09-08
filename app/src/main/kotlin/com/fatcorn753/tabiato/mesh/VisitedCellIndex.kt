package com.fatcorn753.tabiato.mesh

/**
 * 訪問済みマスを、描画時に「この範囲のマスだけ」を高速に取り出せる形で持つ。
 *
 * マス番号は上位32bitが x、下位32bitが y なので、Long として並べ替えると
 * 自動的に「x順、その中でy順」に並ぶ。おかげで x の範囲は二分探索で
 * 連続した区間として切り出せる。20万マスでも 1.6MB しか使わない。
 */
class VisitedCellIndex private constructor(private val sorted: LongArray) {

    val size: Int get() = sorted.size

    operator fun contains(cell: Long): Boolean = sorted.binarySearch(cell) >= 0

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
        val EMPTY = VisitedCellIndex(LongArray(0))

        /** 重複を含んでいてよい。並べ替えと重複除去はここで行う。 */
        fun of(cells: LongArray): VisitedCellIndex {
            if (cells.isEmpty()) return EMPTY
            val work = cells.copyOf()
            work.sort()
            var n = 1
            for (i in 1 until work.size) {
                if (work[i] != work[n - 1]) work[n++] = work[i]
            }
            return VisitedCellIndex(work.copyOf(n))
        }

        fun of(cells: Collection<Long>): VisitedCellIndex =
            of(LongArray(cells.size).also { arr ->
                var i = 0
                for (c in cells) arr[i++] = c
            })
    }
}
