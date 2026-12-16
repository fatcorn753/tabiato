package com.fatcorn753.tabiato.data

import com.fatcorn753.tabiato.mesh.Fix
import com.fatcorn753.tabiato.mesh.MeshGrid
import com.fatcorn753.tabiato.mesh.PaintResult
import com.fatcorn753.tabiato.mesh.VisitedCellIndex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 足跡の保存と読み出し。
 *
 * 描画は「全マスをメモリに載せた索引」から行う。マス1個は Long + Short なので、
 * 20万マスでも 約2MB しか使わず、タイルを描くたびに DB を叩かずに済む。
 * DB は起動時の読み込みと、増えたぶんの書き込みにだけ使う。
 */
class FootprintRepository(
    private val dao: VisitDao,
    val grid: MeshGrid = MeshGrid(),
    /** 同じマスに留まっている間、訪問回数を増やさない猶予。既定1時間。 */
    private val revisitGapMillis: Long = 60 * 60_000L,
) {

    private val mutex = Mutex()
    private val knownCounts = HashMap<Long, Int>()
    private val lastVisitedAt = HashMap<Long, Long>()

    private val _index = MutableStateFlow(VisitedCellIndex.EMPTY)

    /** 描画側はこれを見る。マスが増えるか訪問回数が増えると差し替わる。 */
    val index: StateFlow<VisitedCellIndex> = _index.asStateFlow()

    val cellCount: Flow<Int> get() = dao.observeCellCount(grid.zoom)
    val totalVisits: Flow<Int> get() = dao.observeTotalVisits(grid.zoom)
    val maxVisitCount: Flow<Int> get() = dao.observeMaxVisitCount(grid.zoom)
    val firstRecordedAt: Flow<Long?> get() = dao.observeFirstRecordedAt(grid.zoom)
    val trackPointCount: Flow<Int> get() = dao.observeTrackPointCount()

    fun newCellCountSince(since: Long): Flow<Int> = dao.observeNewCellCount(grid.zoom, since)

    suspend fun latestTrackPoint(): TrackPointEntity? = dao.latestTrackPoint()

    /** 起動時に一度呼ぶ。 */
    suspend fun load() = mutex.withLock {
        val summaries = dao.loadCellSummaries(grid.zoom)
        knownCounts.clear()
        lastVisitedAt.clear()
        for (s in summaries) {
            knownCounts[s.cellKey] = s.visitCount
            lastVisitedAt[s.cellKey] = s.lastVisitedAt
        }
        _index.value = VisitedCellIndex.ofCounts(knownCounts)
    }

    /**
     * 測位1回ぶんを記録する。
     *
     * 誤差が大きくて塗らなかった測位も、生の軌跡としては残す。
     * 後から設定を変えて塗り直すときに、捨ててしまうと復元できないため。
     */
    suspend fun record(fix: Fix, result: PaintResult, speedMps: Float?, altitudeMeters: Double?) {
        dao.insertTrackPoint(
            TrackPointEntity(
                latitude = fix.latitude,
                longitude = fix.longitude,
                timeMillis = fix.timeMillis,
                accuracyMeters = fix.accuracyMeters,
                speedMps = speedMps,
                altitudeMeters = altitudeMeters,
                usedForPaint = result.accepted,
            ),
        )
        if (!result.accepted || result.cells.isEmpty()) return

        mutex.withLock {
            val fresh = ArrayList<VisitedCellEntity>()
            val seen = ArrayList<Long>(result.cells.size)
            var indexChanged = false

            for (key in result.cells) {
                val prevCount = knownCounts[key]
                if (prevCount == null) {
                    knownCounts[key] = 1
                    lastVisitedAt[key] = fix.timeMillis
                    fresh += VisitedCellEntity(
                        zoom = grid.zoom,
                        cellKey = key,
                        firstVisitedAt = fix.timeMillis,
                        lastVisitedAt = fix.timeMillis,
                        visitCount = 1,
                    )
                    indexChanged = true
                } else {
                    seen += key
                    val prevTime = lastVisitedAt[key] ?: 0L
                    if (fix.timeMillis - prevTime > revisitGapMillis) {
                        knownCounts[key] = prevCount + 1
                        lastVisitedAt[key] = fix.timeMillis
                        indexChanged = true
                    }
                }
            }

            if (fresh.isNotEmpty()) dao.insertCells(fresh)
            if (seen.isNotEmpty()) dao.touchCells(grid.zoom, seen, fix.timeMillis, revisitGapMillis)

            // 索引を作り直すのは新しいマスが出たとき、または再訪回数が増えたときだけ。
            if (indexChanged) {
                _index.value = VisitedCellIndex.ofCounts(knownCounts)
            }
        }
    }
}
