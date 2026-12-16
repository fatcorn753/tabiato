package com.fatcorn753.tabiato.mesh

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** 1回の測位。 */
data class Fix(
    val latitude: Double,
    val longitude: Double,
    val timeMillis: Long,
    val accuracyMeters: Double,
)

/** 塗り方の設定。 */
data class PaintConfig(
    /** これより誤差の大きい測位は捨てる。屋内やビル街では平気で100m超が来る。 */
    val maxAccuracyMeters: Double = 50.0,
    /** 筆の太さ。点の周囲このメートル以内のマスを塗る。GPS のブレを吸収する。 */
    val brushMeters: Double = 25.0,
    /** 前回測位からこれ以上時間が空いていたら、線で結ばない（間に何をしたか不明なため）。 */
    val maxGapMillis: Long = 5 * 60_000L,
    /** 前回地点からこれ以上離れていたら線で結ばない。 */
    val maxSegmentMeters: Double = 2_000.0,
    /** 実効速度がこれを超えたら測位の飛びか飛行機とみなし、線で結ばない。約200km/h。 */
    val maxSpeedMetersPerSecond: Double = 55.0,
    /** 1区間で塗るマス数の安全弁。異常な座標で処理が爆発するのを防ぐ。 */
    val maxCellsPerSegment: Int = 4096,
)

/** [TrackPainter.accept] の結果。 */
class PaintResult(
    /** 塗るべきマスの番号。重複なし。 */
    val cells: LongArray,
    /** この測位を採用したか。false なら誤差が大きすぎて捨てた。 */
    val accepted: Boolean,
    /** 前回地点との間を線で補間したか。false なら点だけ塗った。 */
    val interpolated: Boolean,
    /** 補間しなかった/捨てた理由。実機デバッグ用。 */
    val note: String? = null,
) {
    companion object {
        fun rejected(note: String) = PaintResult(EMPTY, accepted = false, interpolated = false, note = note)
        private val EMPTY = LongArray(0)
    }
}

/**
 * 測位の列を「塗るべきマス」に変換する。
 *
 * 素直に「測位地点のマスだけ塗る」と、位置情報が5〜10秒に1回しか来ないせいで
 * 自転車や車では点と点の間が100m以上空き、**塗り跡が点線になる**。
 * そこで前回地点と今回地点を線で結び、その線が通過したマスを全部塗る。
 *
 * ただし何でも結ぶと、電車のトンネルや飛行機、測位の飛びで
 * 通っていない土地まで一直線に塗られてしまう。そのため
 * 時間・距離・実効速度の3つで足切りしてから結ぶ。
 */
class TrackPainter(
    val grid: MeshGrid = MeshGrid(),
    val config: PaintConfig = PaintConfig(),
) {
    private var last: Fix? = null

    /** 記録セッションの切れ目で呼ぶ。次の測位は前回地点と結ばれなくなる。 */
    fun reset() {
        last = null
    }

    /** サービス再起動時などに直近の測位を引き継ぎ、補間が途切れないようにする。 */
    fun restoreLast(fix: Fix) {
        if (fix.accuracyMeters <= config.maxAccuracyMeters) {
            last = fix
        }
    }

    fun accept(fix: Fix): PaintResult {
        if (fix.accuracyMeters > config.maxAccuracyMeters) {
            // last は更新しない。誤差の大きい点を基点にすると次の線が曲がるため。
            return PaintResult.rejected("誤差 ${fix.accuracyMeters.toInt()}m > ${config.maxAccuracyMeters.toInt()}m")
        }

        val prev = last
        last = fix

        if (prev == null) {
            return paint(fix, fix, interpolated = false, note = "記録開始")
        }

        val elapsed = fix.timeMillis - prev.timeMillis
        val distance = MeshGrid.distanceMeters(
            prev.latitude, prev.longitude, fix.latitude, fix.longitude,
        )

        val skipReason = when {
            elapsed < 0 -> "時刻が巻き戻った"
            elapsed > config.maxGapMillis -> "前回から ${elapsed / 60_000}分空いた"
            distance > config.maxSegmentMeters -> "前回から ${distance.toInt()}m 離れている"
            elapsed > 0 && distance / (elapsed / 1000.0) > config.maxSpeedMetersPerSecond ->
                "実効速度 ${(distance / (elapsed / 1000.0) * 3.6).toInt()}km/h が速すぎる"
            else -> null
        }

        return if (skipReason != null) {
            paint(fix, fix, interpolated = false, note = skipReason)
        } else {
            paint(prev, fix, interpolated = true, note = null)
        }
    }

    /** 2地点を結ぶ線（同じ点なら円）が触れるマスを、筆の太さぶん広げて集める。 */
    private fun paint(from: Fix, to: Fix, interpolated: Boolean, note: String?): PaintResult {
        val x0 = grid.gridX(from.longitude)
        val y0 = grid.gridY(from.latitude)
        val x1 = grid.gridX(to.longitude)
        val y1 = grid.gridY(to.latitude)

        // 日付変更線をまたぐと格子座標が地球一周ぶん飛び、走査範囲が爆発する。
        // 太平洋を渡るような移動は補間する意味もないので、今の点だけ塗る。
        if (abs(x1 - x0) > grid.gridSize / 2.0) {
            return paint(to, to, interpolated = false, note = "日付変更線をまたいだ")
        }

        val midLat = (from.latitude + to.latitude) / 2.0
        val brush = grid.metersToGridUnits(config.brushMeters, midLat)

        val minX = floor(min(x0, x1) - brush).toInt().coerceAtLeast(0)
        val maxX = ceil(max(x0, x1) + brush).toInt().coerceAtMost(grid.gridSize - 1)
        val minY = floor(min(y0, y1) - brush).toInt().coerceAtLeast(0)
        val maxY = ceil(max(y0, y1) + brush).toInt().coerceAtMost(grid.gridSize - 1)

        val area = (maxX - minX + 1).toLong() * (maxY - minY + 1).toLong()
        if (area > config.maxCellsPerSegment) {
            return paint(to, to, interpolated = false, note = "走査範囲が広すぎる(${area}マス)")
        }

        val cells = ArrayList<Long>(16)
        for (cx in minX..maxX) {
            for (cy in minY..maxY) {
                val d = segmentAabbDistance(
                    x0, y0, x1, y1,
                    cx.toDouble(), cy.toDouble(), cx + 1.0, cy + 1.0,
                )
                if (d <= brush) cells.add(MeshGrid.packCell(cx, cy))
            }
        }
        return PaintResult(cells.toLongArray(), accepted = true, interpolated = interpolated, note = note)
    }
}

// ---- 幾何計算 -------------------------------------------------------------
// 線分とマス(軸並行の正方形)の最短距離。筆の太さ0でも「線が触れたマスだけ」が
// 正確に取れるので、点・線・太い線を同じ式で扱える。

internal fun segmentAabbDistance(
    x0: Double, y0: Double, x1: Double, y1: Double,
    rx0: Double, ry0: Double, rx1: Double, ry1: Double,
): Double {
    if (segmentIntersectsAabb(x0, y0, x1, y1, rx0, ry0, rx1, ry1)) return 0.0

    // 交差していないなら、最短距離は「線分の端点から矩形まで」か
    // 「矩形の角から線分まで」のどちらかで達成される。
    var d = min(
        pointAabbDistance(x0, y0, rx0, ry0, rx1, ry1),
        pointAabbDistance(x1, y1, rx0, ry0, rx1, ry1),
    )
    d = min(d, pointSegmentDistance(rx0, ry0, x0, y0, x1, y1))
    d = min(d, pointSegmentDistance(rx1, ry0, x0, y0, x1, y1))
    d = min(d, pointSegmentDistance(rx0, ry1, x0, y0, x1, y1))
    d = min(d, pointSegmentDistance(rx1, ry1, x0, y0, x1, y1))
    return d
}

/** Liang-Barsky。線分が矩形に少しでもかかっていれば true。 */
internal fun segmentIntersectsAabb(
    x0: Double, y0: Double, x1: Double, y1: Double,
    rx0: Double, ry0: Double, rx1: Double, ry1: Double,
): Boolean {
    val dx = x1 - x0
    val dy = y1 - y0
    var t0 = 0.0
    var t1 = 1.0

    // 4辺それぞれについて、線分の媒介変数 t の許容区間を狭めていく。
    fun clip(p: Double, q: Double): Boolean {
        if (p == 0.0) return q >= 0.0 // 辺と平行。外側にあれば交差しない。
        val r = q / p
        if (p < 0.0) {
            if (r > t1) return false
            if (r > t0) t0 = r
        } else {
            if (r < t0) return false
            if (r < t1) t1 = r
        }
        return true
    }

    return clip(-dx, x0 - rx0) && clip(dx, rx1 - x0) &&
        clip(-dy, y0 - ry0) && clip(dy, ry1 - y0)
}

internal fun pointAabbDistance(
    px: Double, py: Double,
    rx0: Double, ry0: Double, rx1: Double, ry1: Double,
): Double {
    val dx = max(max(rx0 - px, 0.0), px - rx1)
    val dy = max(max(ry0 - py, 0.0), py - ry1)
    return hypot(dx, dy)
}

internal fun pointSegmentDistance(
    px: Double, py: Double,
    x0: Double, y0: Double, x1: Double, y1: Double,
): Double {
    val dx = x1 - x0
    val dy = y1 - y0
    val lenSq = dx * dx + dy * dy
    val t = if (lenSq == 0.0) 0.0 else (((px - x0) * dx + (py - y0) * dy) / lenSq).coerceIn(0.0, 1.0)
    return hypot(px - (x0 + t * dx), py - (y0 + t * dy))
}
