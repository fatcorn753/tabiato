package com.fatcorn753.tabiato.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** 起動時にメモリ索引へ読み込むための軽量プロジェクション。 */
data class CellVisitSummary(
    @ColumnInfo(name = "cell_key") val cellKey: Long,
    @ColumnInfo(name = "visit_count") val visitCount: Int,
    @ColumnInfo(name = "last_visited_at") val lastVisitedAt: Long,
)

@Dao
interface VisitDao {

    // ---- 訪問済みマス --------------------------------------------------------

    /** 起動時に全マスを読み込み、メモリ上の索引を作る。20万マスでも 1.6MB 程度。 */
    @Query("SELECT cell_key FROM visited_cell WHERE zoom = :zoom")
    suspend fun loadCellKeys(zoom: Int): List<Long>

    /** 起動時に全マスと訪問回数・最終訪問時刻を読み込む。ヒートマップ描画に使う。 */
    @Query("SELECT cell_key, visit_count, last_visited_at FROM visited_cell WHERE zoom = :zoom")
    suspend fun loadCellSummaries(zoom: Int): List<CellVisitSummary>

    /**
     * 新しく塗ったマスを追加する。
     *
     * 既にあるマスは IGNORE で握りつぶす。`ON CONFLICT DO UPDATE`(UPSERT) を使えば
     * 1文で済むが、**あれは SQLite 3.24 以降の機能で Android 8.0〜10 に載っている
     * SQLite では構文エラーになる**。minSdk 26 を維持するため、追加と更新を分けている。
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCells(cells: List<VisitedCellEntity>)

    /**
     * 既にあるマスの最終訪問日時を更新する。
     *
     * 立ち止まっている間に訪問回数が際限なく増えないよう、
     * 前回からある程度時間が空いたときだけ回数を1つ増やす。
     */
    @Query(
        """
        UPDATE visited_cell
        SET last_visited_at = :now,
            visit_count = visit_count + 1
        WHERE zoom = :zoom
          AND cell_key IN (:cellKeys)
          AND :now - last_visited_at > :revisitGapMillis
        """,
    )
    suspend fun touchCells(zoom: Int, cellKeys: List<Long>, now: Long, revisitGapMillis: Long)

    // ---- 統計 ---------------------------------------------------------------

    @Query("SELECT COUNT(*) FROM visited_cell WHERE zoom = :zoom")
    fun observeCellCount(zoom: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM visited_cell WHERE zoom = :zoom AND first_visited_at >= :since")
    fun observeNewCellCount(zoom: Int, since: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(visit_count), 0) FROM visited_cell WHERE zoom = :zoom")
    fun observeTotalVisits(zoom: Int): Flow<Int>

    @Query("SELECT COALESCE(MAX(visit_count), 0) FROM visited_cell WHERE zoom = :zoom")
    fun observeMaxVisitCount(zoom: Int): Flow<Int>

    @Query("SELECT MIN(first_visited_at) FROM visited_cell WHERE zoom = :zoom")
    fun observeFirstRecordedAt(zoom: Int): Flow<Long?>

    // ---- 生の軌跡 -----------------------------------------------------------

    @Insert
    suspend fun insertTrackPoint(point: TrackPointEntity)

    @Insert
    suspend fun insertTrackPoints(points: List<TrackPointEntity>)

    @Query("SELECT COUNT(*) FROM track_point")
    suspend fun trackPointCount(): Int

    @Query("SELECT COUNT(*) FROM track_point")
    fun observeTrackPointCount(): Flow<Int>

    /** 最後に記録した測位地点。起動時に現在地が取れない場合の初期カメラ位置に使う。 */
    @Query("SELECT * FROM track_point ORDER BY time_millis DESC LIMIT 1")
    suspend fun latestTrackPoint(): TrackPointEntity?

    /** メッシュ幅を変えて塗り直すときや GPX エクスポートに使う。時系列順に取り出す。 */
    @Query("SELECT * FROM track_point WHERE time_millis BETWEEN :from AND :to ORDER BY time_millis ASC")
    suspend fun trackPointsBetween(from: Long, to: Long): List<TrackPointEntity>

    @Query("SELECT * FROM track_point ORDER BY time_millis ASC")
    suspend fun allTrackPoints(): List<TrackPointEntity>

    /** メッシュ幅を変えたときなど、作り直しのために消す。生の軌跡は消さない。 */
    @Query("DELETE FROM visited_cell WHERE zoom = :zoom")
    suspend fun deleteCells(zoom: Int)

    // ---- 写真ピン -----------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhotoPins(pins: List<PhotoPinEntity>)

    @Query("SELECT * FROM photo_pin ORDER BY taken_at DESC")
    fun observePhotoPins(): Flow<List<PhotoPinEntity>>

    @Query("SELECT * FROM photo_pin ORDER BY taken_at ASC")
    suspend fun loadPhotoPins(): List<PhotoPinEntity>

    @Query("SELECT COUNT(*) FROM photo_pin")
    fun observePhotoPinCount(): Flow<Int>
}
