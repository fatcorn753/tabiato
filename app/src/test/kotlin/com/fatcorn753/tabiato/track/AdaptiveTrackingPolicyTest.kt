package com.fatcorn753.tabiato.track

import com.fatcorn753.tabiato.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveTrackingPolicyTest {

    @Test
    fun `5分以上ほぼ同じ場所に留まると滞在省電力へ移行し移動で即復帰する`() {
        val policy = AdaptiveTrackingPolicy()
        policy.setPreferredMode(TrackingMode.HIGH_ACCURACY)

        var t = 1_000_000L
        assertEquals(TrackingProfile.ACTIVE_HIGH, policy.onLocation(35.6812, 139.7671, t))

        // 4分後・10m程度のブレ → まだ移動中扱い
        t += 4 * 60_000L
        assertEquals(TrackingProfile.ACTIVE_HIGH, policy.onLocation(35.68125, 139.76715, t))

        // さらに2分後（計6分経過・半径50m以内） → 滞在モードへ
        t += 2 * 60_000L
        assertEquals(TrackingProfile.STATIONARY, policy.onLocation(35.68122, 139.76712, t))

        // 約110m北へ移動（緯度+0.001度） → 即座に高精度モードへ復帰
        t += 30_000L
        assertEquals(TrackingProfile.ACTIVE_HIGH, policy.onLocation(35.6822, 139.7671, t))
    }

    @Test
    fun `非充電かつ残量15パーセント以下で低電池省電力へ切り替わり充電で復帰する`() {
        val policy = AdaptiveTrackingPolicy()
        policy.setPreferredMode(TrackingMode.HIGH_ACCURACY)

        assertEquals(TrackingProfile.ACTIVE_HIGH, policy.onBatteryChanged(percent = 50, charging = false))
        assertEquals(TrackingProfile.LOW_BATTERY, policy.onBatteryChanged(percent = 15, charging = false))
        assertEquals(TrackingProfile.ACTIVE_HIGH, policy.onBatteryChanged(percent = 12, charging = true))
        assertEquals(TrackingProfile.ACTIVE_HIGH, policy.onBatteryChanged(percent = 25, charging = false))
    }
}
