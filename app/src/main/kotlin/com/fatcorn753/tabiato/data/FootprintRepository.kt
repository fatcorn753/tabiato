package com.fatcorn753.tabiato.data

import com.fatcorn753.tabiato.mesh.Fix
import com.fatcorn753.tabiato.mesh.MeshGrid
import com.fatcorn753.tabiato.mesh.PaintResult
import com.fatcorn753.tabiato.mesh.TrackPainter
import com.fatcorn753.tabiato.mesh.VisitedCellIndex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ImportTrackResult(
    val importedPoints: Int,
    val newCellsAdded: Int,
)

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
    val photoPins: Flow<List<PhotoPinEntity>> get() = dao.observePhotoPins()
    val photoPinCount: Flow<Int> get() = dao.observePhotoPinCount()

    fun newCellCountSince(since: Long): Flow<Int> = dao.observeNewCellCount(grid.zoom, since)

    suspend fun latestTrackPoint(): TrackPointEntity? = dao.latestTrackPoint()

    suspend fun allTrackPoints(): List<TrackPointEntity> = dao.allTrackPoints()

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

    /**
     * 写真スキャンで抽出したピンを保存し、未訪問のマスを一括で開拓済みにする。
     * @return 新規に開拓されたマス数
     */
    suspend fun importPhotoPins(pins: List<PhotoPinEntity>): Int = mutex.withLock {
        if (pins.isEmpty()) return@withLock 0
        pins.chunked(500).forEach { dao.insertPhotoPins(it) }

        val fresh = ArrayList<VisitedCellEntity>()
        for (pin in pins.sortedBy { it.takenAt }) {
            val key = pin.cellKey
            if (!knownCounts.containsKey(key)) {
                val ts = if (pin.takenAt > 0L) pin.takenAt else System.currentTimeMillis()
                knownCounts[key] = 1
                lastVisitedAt[key] = ts
                fresh += VisitedCellEntity(
                    zoom = grid.zoom,
                    cellKey = key,
                    firstVisitedAt = ts,
                    lastVisitedAt = ts,
                    visitCount = 1,
                )
            }
        }

        if (fresh.isNotEmpty()) {
            fresh.chunked(500).forEach { dao.insertCells(it) }
            _index.value = VisitedCellIndex.ofCounts(knownCounts)
        }
        fresh.size
    }

    /**
     * 外部 GPX などから読み込んだ測位列を一括取り込みする。
     * 生の軌跡として保存しつつ、[TrackPainter] を通して訪問済みマスも更新する。
     */
    suspend fun importFixes(fixes: List<Fix>): ImportTrackResult = mutex.withLock {
        if (fixes.isEmpty()) return@withLock ImportTrackResult(0, 0)
        val sorted = fixes.sortedBy { it.timeMillis }
        val painter = TrackPainter(grid)
        val trackEntities = ArrayList<TrackPointEntity>(sorted.size)
        val freshCells = LinkedHashMap<Long, VisitedCellEntity>()
        val touchedKeys = HashSet<Long>()
        var indexChanged = false

        for (fix in sorted) {
            val result = painter.accept(fix)
            trackEntities += TrackPointEntity(
                latitude = fix.latitude,
                longitude = fix.longitude,
                timeMillis = fix.timeMillis,
                accuracyMeters = fix.accuracyMeters,
                speedMps = null,
                altitudeMeters = null,
                usedForPaint = result.accepted,
            )
            if (!result.accepted) continue
            for (key in result.cells) {
                val prevCount = knownCounts[key]
                if (prevCount == null) {
                    knownCounts[key] = 1
                    lastVisitedAt[key] = fix.timeMillis
                    freshCells[key] = VisitedCellEntity(
                        zoom = grid.zoom,
                        cellKey = key,
                        firstVisitedAt = fix.timeMillis,
                        lastVisitedAt = fix.timeMillis,
                        visitCount = 1,
                    )
                    indexChanged = true
                } else {
                    val prevTime = lastVisitedAt[key] ?: 0L
                    if (fix.timeMillis - prevTime > revisitGapMillis) {
                        knownCounts[key] = prevCount + 1
                        lastVisitedAt[key] = fix.timeMillis
                        touchedKeys += key
                        indexChanged = true
                    }
                }
            }
        }

        trackEntities.chunked(500).forEach { dao.insertTrackPoints(it) }
        if (freshCells.isNotEmpty()) {
            freshCells.values.toList().chunked(500).forEach { dao.insertCells(it) }
        }
        if (touchedKeys.isNotEmpty()) {
            val now = sorted.last().timeMillis
            touchedKeys.toList().chunked(400).forEach { chunk ->
                dao.touchCells(grid.zoom, chunk, now, revisitGapMillis)
            }
        }
        if (indexChanged) {
            _index.value = VisitedCellIndex.ofCounts(knownCounts)
        }
        ImportTrackResult(importedPoints = sorted.size, newCellsAdded = freshCells.size)
    }

    /**
     * 保存済みの生ログ（track_point）と写真ピン（photo_pin）から
     * 訪問済みマス（visited_cell）を最初から綺麗に再構築する。
     */
    suspend fun rebuildCellsFromLogs(): Int = mutex.withLock {
        val tracks = dao.allTrackPoints()
        val pins = dao.loadPhotoPins()

        val painter = TrackPainter(grid)
        val rebuilt = HashMap<Long, MutableCellAccum>()

        for (pt in tracks) {
            val fix = Fix(
                latitude = pt.latitude,
                longitude = pt.longitude,
                timeMillis = pt.timeMillis,
                accuracyMeters = pt.accuracyMeters,
            )
            val result = painter.accept(fix)
            if (!result.accepted) continue
            for (key in result.cells) {
                val acc = rebuilt[key]
                if (acc == null) {
                    rebuilt[key] = MutableCellAccum(pt.timeMillis, pt.timeMillis, 1)
                } else if (pt.timeMillis - acc.lastVisitedAt > revisitGapMillis) {
                    acc.lastVisitedAt = pt.timeMillis
                    acc.visitCount++
                }
            }
        }

        for (pin in pins) {
            val ts = if (pin.takenAt > 0L) pin.takenAt else System.currentTimeMillis()
            val acc = rebuilt[pin.cellKey]
            if (acc == null) {
                rebuilt[pin.cellKey] = MutableCellAccum(ts, ts, 1)
            } else if (ts < acc.firstVisitedAt) {
                acc.firstVisitedAt = ts
            }
        }

        dao.deleteCells(grid.zoom)
        val entities = rebuilt.entries.map { (key, acc) ->
            VisitedCellEntity(
                zoom = grid.zoom,
                cellKey = key,
                firstVisitedAt = acc.firstVisitedAt,
                lastVisitedAt = acc.lastVisitedAt,
                visitCount = acc.visitCount,
            )
        }
        entities.chunked(500).forEach { dao.insertCells(it) }

        knownCounts.clear()
        lastVisitedAt.clear()
        for (e in entities) {
            knownCounts[e.cellKey] = e.visitCount
            lastVisitedAt[e.cellKey] = e.lastVisitedAt
        }
        _index.value = VisitedCellIndex.ofCounts(knownCounts)
        entities.size
    }

    private class MutableCellAccum(
        var firstVisitedAt: Long,
        var lastVisitedAt: Long,
        var visitCount: Int,
    )
}
