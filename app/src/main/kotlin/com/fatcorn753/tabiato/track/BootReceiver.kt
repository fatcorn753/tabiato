package com.fatcorn753.tabiato.track

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.fatcorn753.tabiato.TabiatoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 端末の再起動やアプリ更新後に、直前まで記録 ON だった場合だけ常時記録を自動再開する。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? TabiatoApp ?: return@launch
                val enabled = app.preferences.currentSettings().trackingEnabled
                if (!enabled) return@launch

                if (!TrackingService.hasLocationPermission(context) ||
                    !TrackingService.hasBackgroundPermission(context)
                ) {
                    Log.w(TAG, "権限が不足しているため再起動後の自動再開を見送った")
                    return@launch
                }

                TrackingService.start(context)
            } catch (e: Exception) {
                // Android 14+ のバックグラウンド起動制限に引っかかった場合でもクラッシュさせない。
                Log.w(TAG, "再起動後の記録再開に失敗した", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
