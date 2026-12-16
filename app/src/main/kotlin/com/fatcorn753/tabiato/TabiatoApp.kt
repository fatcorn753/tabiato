package com.fatcorn753.tabiato

import android.app.Application
import com.fatcorn753.tabiato.data.AppPreferences
import com.fatcorn753.tabiato.data.FootprintRepository
import com.fatcorn753.tabiato.data.TabiatoDatabase
import com.fatcorn753.tabiato.track.TrackingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TabiatoApp : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 記録サービスと画面の両方から同じものを使う。索引をメモリに1つだけ持つため。 */
    val repository: FootprintRepository by lazy {
        FootprintRepository(TabiatoDatabase.get(this).visitDao())
    }

    /** 表示設定・記録モード・常時記録 ON/OFF の永続化。 */
    val preferences: AppPreferences by lazy {
        AppPreferences(this)
    }

    override fun onCreate() {
        super.onCreate()
        // 起動直後に全マスをメモリへ。地図を開いた時点で待たされないようにする。
        scope.launch {
            repository.load()
            // OS のメモリ不足などで記録サービスが止まっていた場合、記録 ON 設定なら自動復帰する。
            if (preferences.currentSettings().trackingEnabled &&
                !TrackingService.isRunning.value &&
                TrackingService.hasLocationPermission(this@TabiatoApp)
            ) {
                runCatching { TrackingService.start(this@TabiatoApp) }
            }
        }
    }
}
