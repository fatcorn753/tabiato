package com.fatcorn753.tabiato

import android.app.Application
import com.fatcorn753.tabiato.data.FootprintRepository
import com.fatcorn753.tabiato.data.TabiatoDatabase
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

    override fun onCreate() {
        super.onCreate()
        // 起動直後に全マスをメモリへ。地図を開いた時点で待たされないようにする。
        scope.launch { repository.load() }
    }
}
