package com.fatcorn753.tabiato.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VisitDao {

    // ---- 訪問済みマス --------------------------------------------------------

    /** 起動時に全マスを読み込み、メモリ上の索引を作る。20万マスでも 1.6MB 程度。 */
    @Query("SELECT cell_key FROM visited_cell WHERE zoom = :zoom")
    suspend fun loadCellKeys(zoom: Int): List<Long>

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

    // ---- 生の軌跡 -----------------------------------------------------------

    @Insert
    suspend fun insertTrackPoint(point: TrackPointEntity)

    @Query("SELECT COUNT(*) FROM track_point")
    suspend fun trackPointCount(): Int

    /** メッシュ幅を変えて塗り直すときに使う。時系列順に取り出す。 */
    @Query("SELECT * FROM track_point WHERE time_millis BETWEEN :from AND :to ORDER BY time_millis ASC")
    suspend fun trackPointsBetween(from: Long, to: Long): List<TrackPointEntity>

    /** メッシュ幅を変えたときなど、作り直しのために消す。生の軌跡は消さない。 */
    @Query("DELETE FROM visited_cell WHERE zoom = :zoom")
    suspend fun deleteCells(zoom: Int)
}
