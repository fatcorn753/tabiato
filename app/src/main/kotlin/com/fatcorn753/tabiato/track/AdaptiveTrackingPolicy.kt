package com.fatcorn753.tabiato.track

import com.fatcorn753.tabiato.data.TrackingMode
import com.fatcorn753.tabiato.mesh.MeshGrid

/** 現在の測位プロファイル。状況（移動中 / 滞在中 / 低バッテリー）に応じて自動で切り替える。 */
enum class TrackingProfile(val statusLabel: String) {
    /** 散歩・旅行などの高精度移動モード（5秒 / 10m）。 */
    ACTIVE_HIGH("高精度"),

    /** 普段使いの省電力移動モード（30秒 / 30m・バッチ配信）。 */
    ACTIVE_BALANCED("省電力"),

    /** 同じ場所に留まっている間の超省電力モード（3分 / 60m・バッチ配信）。 */
    STATIONARY("滞在中・省電力"),

    /** バッテリー残量が少ないときの保護モード（1分 / 50m・バッチ配信）。 */
    LOW_BATTERY("低電池・省電力"),
}

/**
 * 移動状態とバッテリー残量から最適な [TrackingProfile] を決める純粋な状態機械。
 *
 * 自宅や職場に留まっている間に30秒おきに測位し続けるのが一番の電池の無駄なので、
 * 一定時間（既定5分）半径50m以内に留まっていたら [TrackingProfile.STATIONARY] へ落とし、
 * 動き出したら即座に元の移動モードへ復帰する。
 */
class AdaptiveTrackingPolicy(
    private val stationaryRadiusMeters: Double = 50.0,
    private val stationaryDelayMillis: Long = 5 * 60_000L,
    private val lowBatteryThresholdPercent: Int = 15,
) {
    private var preferredMode: TrackingMode = TrackingMode.BALANCED
    private var batteryPercent: Int = 100
    private var isCharging: Boolean = false
    private var stationary: Boolean = false

    private var anchorLat: Double = Double.NaN
    private var anchorLon: Double = Double.NaN
    private var anchorSinceMillis: Long = 0L

    val currentProfile: TrackingProfile
        get() = computeProfile()

    fun setPreferredMode(mode: TrackingMode): TrackingProfile {
        preferredMode = mode
        return computeProfile()
    }

    fun onBatteryChanged(percent: Int, charging: Boolean): TrackingProfile {
        batteryPercent = percent.coerceIn(0, 100)
        isCharging = charging
        return computeProfile()
    }

    /**
     * 新しい測位を受け取り、静止/移動の状態を更新して次のプロファイルを返す。
     */
    fun onLocation(lat: Double, lon: Double, timeMillis: Long): TrackingProfile {
        if (anchorLat.isNaN()) {
            anchorLat = lat
            anchorLon = lon
            anchorSinceMillis = timeMillis
            stationary = false
            return computeProfile()
        }

        val moved = MeshGrid.distanceMeters(anchorLat, anchorLon, lat, lon)
        if (moved > stationaryRadiusMeters) {
            // 動いた！アンカーを更新し、即座に通常モードへ復帰する。
            anchorLat = lat
            anchorLon = lon
            anchorSinceMillis = timeMillis
            stationary = false
        } else if (timeMillis - anchorSinceMillis >= stationaryDelayMillis) {
            // 一定時間ほとんど動いていないので滞在モードへ移行。
            stationary = true
        }
        return computeProfile()
    }

    fun reset() {
        anchorLat = Double.NaN
        anchorLon = Double.NaN
        anchorSinceMillis = 0L
        stationary = false
    }

    private fun computeProfile(): TrackingProfile {
        if (stationary) return TrackingProfile.STATIONARY
        if (!isCharging && batteryPercent <= lowBatteryThresholdPercent) {
            return TrackingProfile.LOW_BATTERY
        }
        return when (preferredMode) {
            TrackingMode.HIGH_ACCURACY -> TrackingProfile.ACTIVE_HIGH
            TrackingMode.BALANCED -> TrackingProfile.ACTIVE_BALANCED
        }
    }
}
