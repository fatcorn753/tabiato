package com.fatcorn753.tabiato.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 訪問済みのマス1個。
 *
 * マス番号は x と y の整数2つだが、`cell_key` として Long 1個に詰めて主キーにしている。
 * こうすると「この一覧のマスをまとめて更新」が `IN (...)` 一発で書ける。
 * 描画に必要な範囲検索はメモリ上の索引([com.fatcorn753.tabiato.mesh.VisitedCellIndex])が担うので、
 * DB 側で x と y を分ける必要はない。
 *
 * `zoom` も主キーに含めてある。後でメッシュ幅を変えたくなったとき、
 * 生の軌跡から別のズームで作り直したマスを同居させられる。
 */
@Entity(
    tableName = "visited_cell",
    primaryKeys = ["zoom", "cell_key"],
    indices = [Index("first_visited_at")],
)
data class VisitedCellEntity(
    val zoom: Int,
    @ColumnInfo(name = "cell_key") val cellKey: Long,
    /** 初めて塗った日時。「今日の新規開拓」の集計に使う。 */
    @ColumnInfo(name = "first_visited_at") val firstVisitedAt: Long,
    @ColumnInfo(name = "last_visited_at") val lastVisitedAt: Long,
    /** 訪問回数。同じ場所に留まっている間は増えない（[VisitDao.touchCells] を参照）。 */
    @ColumnInfo(name = "visit_count") val visitCount: Int,
)

/**
 * 生の測位。
 *
 * マスだけ保存すれば表示はできるが、生の軌跡を残しておくと
 * **後からメッシュ幅や補間の設定を変えて塗り直せる**。捨てると二度と戻せないので必ず残す。
 * 5秒間隔でも1日あたり1万数千行、数MBに収まる。
 */
@Entity(
    tableName = "track_point",
    indices = [Index("time_millis")],
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val latitude: Double,
    val longitude: Double,
    @ColumnInfo(name = "time_millis") val timeMillis: Long,
    @ColumnInfo(name = "accuracy_meters") val accuracyMeters: Double,
    @ColumnInfo(name = "speed_mps") val speedMps: Float?,
    @ColumnInfo(name = "altitude_meters") val altitudeMeters: Double?,
    /** 誤差が大きくて塗りには使わなかった点も、後で見直せるよう記録だけはしておく。 */
    @ColumnInfo(name = "used_for_paint") val usedForPaint: Boolean,
)

/**
 * 端末内の位置情報付き写真から抽出したピン。
 * 過去の写真からメッシュを埋める機能と、地図上での写真ピン表示の両方に使う。
 */
@Entity(
    tableName = "photo_pin",
    indices = [Index("cell_key"), Index("taken_at")],
)
data class PhotoPinEntity(
    @PrimaryKey
    @ColumnInfo(name = "content_uri") val contentUri: String,
    val latitude: Double,
    val longitude: Double,
    @ColumnInfo(name = "cell_key") val cellKey: Long,
    @ColumnInfo(name = "taken_at") val takenAt: Long,
    @ColumnInfo(name = "display_name") val displayName: String,
)
