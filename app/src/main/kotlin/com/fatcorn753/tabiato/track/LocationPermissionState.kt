package com.fatcorn753.tabiato.track

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/** 記録を始めるのに何が足りていないか。 */
enum class PermissionStep {
    /** 位置情報そのものが未許可。 */
    NeedForeground,

    /** 前景は許可済みだが「常に許可」ではない。画面を閉じると記録が止まる。 */
    NeedBackground,

    /** 通知が未許可。記録は動くが常駐通知が出ない。 */
    NeedNotification,

    /** すべて揃っている。 */
    Ready,
}

class LocationPermissionState internal constructor(
    private val context: Context,
    internal val refresh: () -> Unit,
    val step: PermissionStep,
    private val requestForeground: () -> Unit,
    private val requestBackground: () -> Unit,
    private val requestNotification: () -> Unit,
) {
    /**
     * 今の段階に応じた要求を出す。
     *
     * 前景と背景を一度にまとめて要求すると **OS が問答無用で拒否する**ので、
     * 必ず前景が許可されてから背景を要求する。
     */
    fun request() {
        when (step) {
            PermissionStep.NeedForeground -> requestForeground()
            PermissionStep.NeedBackground -> requestBackground()
            PermissionStep.NeedNotification -> requestNotification()
            PermissionStep.Ready -> Unit
        }
    }

    fun openAppSettings() {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Android 11 以降では「常に許可」をダイアログで選ばせることができず、
     * 設定画面へ送るしかない。この場合だけ案内の文言を変える必要がある。
     */
    val backgroundNeedsSettings: Boolean
        get() = step == PermissionStep.NeedBackground &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
}

@Composable
fun rememberLocationPermissionState(): LocationPermissionState {
    val context = LocalContext.current
    var generation by remember { mutableStateOf(0) }
    val refresh: () -> Unit = { generation++ }

    val foregroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { refresh() }

    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh() }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh() }

    // 設定画面で許可して戻ってきたときに、画面の表示を更新する。
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }

    val step = remember(generation) { currentStep(context) }

    return LocationPermissionState(
        context = context,
        refresh = refresh,
        step = step,
        requestForeground = {
            foregroundLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        },
        requestBackground = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        },
        requestNotification = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
    )
}

private fun currentStep(context: Context): PermissionStep = when {
    !TrackingService.hasLocationPermission(context) -> PermissionStep.NeedForeground
    !TrackingService.hasBackgroundPermission(context) -> PermissionStep.NeedBackground
    !hasNotificationPermission(context) -> PermissionStep.NeedNotification
    else -> PermissionStep.Ready
}

private fun hasNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

/** 一度拒否されると、以後ダイアログが出なくなる。その判定。 */
fun shouldSendToSettings(activity: Activity, permission: String): Boolean =
    !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
