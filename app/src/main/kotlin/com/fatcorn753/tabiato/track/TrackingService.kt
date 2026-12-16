package com.fatcorn753.tabiato.track

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.fatcorn753.tabiato.MainActivity
import com.fatcorn753.tabiato.R
import com.fatcorn753.tabiato.TabiatoApp
import com.fatcorn753.tabiato.mesh.Fix
import com.fatcorn753.tabiato.mesh.TrackPainter
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 足跡を常時記録するフォアグラウンドサービス。
 *
 * 省電力と確実な記録を両立するため、以下を組み合わせている:
 * - [AdaptiveTrackingPolicy] による滞在（静止）時の自動省電力化と移動再開時の即復帰
 * - `setMaxUpdateDelayMillis` によるチップ側バッチ配信（CPU 起床回数の削減）
 * - 低バッテリー時（15%以下・非充電時）の自動省電力フォールバック
 * - サービス再起動時の直近測位の引き継ぎ（線の途切れ防止）
 */
class TrackingService : LifecycleService() {

    private lateinit var fused: FusedLocationProviderClient
    private lateinit var painter: TrackPainter
    private val policy = AdaptiveTrackingPolicy()

    private var requesting = false
    private var activeProfile: TrackingProfile = TrackingProfile.ACTIVE_BALANCED
    private var sessionNewCells = 0
    private var batteryReceiverRegistered = false

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            // バッチ配信で複数点がまとめて届いた場合も時系列順に処理する。
            result.locations
                .sortedBy { it.time }
                .forEach(::handleLocation)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            val percent = (level * 100) / scale
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

            val next = policy.onBatteryChanged(percent, charging)
            applyProfileIfNeeded(next)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        painter = TrackPainter(app().repository.grid)
        createChannel()
        registerBatteryReceiver()
        _isRunning.value = true

        // 設定画面で記録モード（省電力 / 高精度）が変更されたら即座に反映する。
        lifecycleScope.launch {
            app().preferences.settings
                .map { it.trackingMode }
                .distinctUntilChanged()
                .collect { mode ->
                    val next = policy.setPreferredMode(mode)
                    applyProfileIfNeeded(next)
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        // Android 14 以降は、通知を出すときに「なぜ常駐するのか」の種別申告が必須。
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            },
        )

        if (intent?.action == ACTION_STOP) {
            lifecycleScope.launch {
                app().preferences.setTrackingEnabled(false)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        lifecycleScope.launch {
            app().preferences.setTrackingEnabled(true)

            // OS に一時終了されて再起動した直後でも線が途切れないよう、直近の測位を引き継ぐ。
            val latest = app().repository.latestTrackPoint()
            if (latest != null && System.currentTimeMillis() - latest.timeMillis <= 5 * 60_000L) {
                painter.restoreLast(
                    Fix(
                        latitude = latest.latitude,
                        longitude = latest.longitude,
                        timeMillis = latest.timeMillis,
                        accuracyMeters = latest.accuracyMeters,
                    ),
                )
            }

            val mode = app().preferences.currentSettings().trackingMode
            val next = policy.setPreferredMode(mode)
            activeProfile = next
            _profile.value = next
            startUpdates(next)
            updateNotification()
        }
        // 端末がメモリ不足でサービスを殺しても、余裕ができたら復帰させる。
        return START_STICKY
    }

    override fun onDestroy() {
        if (requesting) {
            fused.removeLocationUpdates(callback)
            requesting = false
        }
        if (batteryReceiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            batteryReceiverRegistered = false
        }
        _isRunning.value = false
        super.onDestroy()
    }

    private fun registerBatteryReceiver() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = ContextCompat.registerReceiver(
            this,
            batteryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        batteryReceiverRegistered = true
        if (sticky != null) {
            batteryReceiver.onReceive(this, sticky)
        }
    }

    private fun applyProfileIfNeeded(next: TrackingProfile) {
        if (next == activeProfile && requesting) return
        activeProfile = next
        _profile.value = next
        if (requesting) {
            restartUpdates(next)
        }
        updateNotification()
    }

    private fun restartUpdates(profile: TrackingProfile) {
        if (requesting) {
            fused.removeLocationUpdates(callback)
            requesting = false
        }
        startUpdates(profile)
    }

    private fun startUpdates(profile: TrackingProfile) {
        if (requesting) return
        if (!hasLocationPermission(this)) {
            Log.w(TAG, "位置情報の権限が無いので記録を開始できない")
            stopSelf()
            return
        }

        val request = buildLocationRequest(profile)

        try {
            fused.requestLocationUpdates(request, callback, mainLooper)
            requesting = true
        } catch (e: SecurityException) {
            // 実行中に権限を取り消されるとここに来る。
            Log.w(TAG, "位置情報の権限が取り消された", e)
            stopSelf()
        }
    }

    private fun buildLocationRequest(profile: TrackingProfile): LocationRequest = when (profile) {
        TrackingProfile.ACTIVE_HIGH -> LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            HIGH_INTERVAL_MILLIS,
        )
            .setMinUpdateIntervalMillis(HIGH_MIN_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(HIGH_MIN_DISTANCE_METERS)
            .setWaitForAccurateLocation(false)
            .build()

        TrackingProfile.ACTIVE_BALANCED -> LocationRequest.Builder(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            BALANCED_INTERVAL_MILLIS,
        )
            .setMinUpdateIntervalMillis(BALANCED_MIN_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(BALANCED_MIN_DISTANCE_METERS)
            // 最大2分ぶんをハードウェア側でまとめて配信し、CPU 起動回数を抑える。
            .setMaxUpdateDelayMillis(BALANCED_MAX_DELAY_MILLIS)
            .setWaitForAccurateLocation(false)
            .build()

        TrackingProfile.STATIONARY -> LocationRequest.Builder(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            STATIONARY_INTERVAL_MILLIS,
        )
            .setMinUpdateIntervalMillis(STATIONARY_MIN_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(STATIONARY_MIN_DISTANCE_METERS)
            .setMaxUpdateDelayMillis(STATIONARY_MAX_DELAY_MILLIS)
            .setWaitForAccurateLocation(false)
            .build()

        TrackingProfile.LOW_BATTERY -> LocationRequest.Builder(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            LOW_BAT_INTERVAL_MILLIS,
        )
            .setMinUpdateIntervalMillis(LOW_BAT_MIN_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(LOW_BAT_MIN_DISTANCE_METERS)
            .setMaxUpdateDelayMillis(LOW_BAT_MAX_DELAY_MILLIS)
            .setWaitForAccurateLocation(false)
            .build()
    }

    private fun handleLocation(location: Location) {
        val fix = Fix(
            latitude = location.latitude,
            longitude = location.longitude,
            timeMillis = location.time,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else Double.MAX_VALUE,
        )
        val result = painter.accept(fix)

        // 誤差の小さい有効な測位で静止/移動を判定し、必要なら測位プロファイルを切り替える。
        if (result.accepted) {
            val next = policy.onLocation(fix.latitude, fix.longitude, fix.timeMillis)
            applyProfileIfNeeded(next)
        }

        lifecycleScope.launch {
            val before = app().repository.index.value.size
            app().repository.record(
                fix = fix,
                result = result,
                speedMps = if (location.hasSpeed()) location.speed else null,
                altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            )
            val added = (app().repository.index.value.size - before).coerceAtLeast(0)
            if (added > 0) {
                sessionNewCells += added
                updateNotification()
            }
        }
    }

    private fun app() = application as TabiatoApp

    // ---- 通知 ---------------------------------------------------------------

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.tracking_channel_name),
            // 音も出さず、通知欄でも下の方に置く。常駐する通知なので目立たせない。
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (sessionNewCells > 0) {
            "${activeProfile.statusLabel}・今回 +%,d マス開拓".format(sessionNewCells)
        } else {
            "${activeProfile.statusLabel}・${getString(R.string.tracking_notification_text)}"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.tracking_notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .addAction(0, getString(R.string.tracking_stop), stop)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val TAG = "TrackingService"
        private const val CHANNEL_ID = "tracking"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "com.fatcorn753.tabiato.STOP_TRACKING"

        private val _isRunning = MutableStateFlow(false)

        /** 画面のボタン表示に使う。 */
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _profile = MutableStateFlow(TrackingProfile.ACTIVE_BALANCED)

        /** 現在のアダプティブ測位状態（移動中 / 滞在中 / 低電池）。 */
        val profile: StateFlow<TrackingProfile> = _profile.asStateFlow()

        // 省電力移動モード
        private const val BALANCED_INTERVAL_MILLIS = 30_000L
        private const val BALANCED_MIN_INTERVAL_MILLIS = 10_000L
        private const val BALANCED_MIN_DISTANCE_METERS = 30f
        private const val BALANCED_MAX_DELAY_MILLIS = 120_000L

        // 高精度移動モード
        private const val HIGH_INTERVAL_MILLIS = 5_000L
        private const val HIGH_MIN_INTERVAL_MILLIS = 2_000L
        private const val HIGH_MIN_DISTANCE_METERS = 10f

        // 滞在（静止）モード: 家・職場などに留まっている間の電池消費を極小化
        private const val STATIONARY_INTERVAL_MILLIS = 180_000L
        private const val STATIONARY_MIN_INTERVAL_MILLIS = 60_000L
        private const val STATIONARY_MIN_DISTANCE_METERS = 60f
        private const val STATIONARY_MAX_DELAY_MILLIS = 300_000L

        // 低バッテリー保護モード
        private const val LOW_BAT_INTERVAL_MILLIS = 60_000L
        private const val LOW_BAT_MIN_INTERVAL_MILLIS = 30_000L
        private const val LOW_BAT_MIN_DISTANCE_METERS = 50f
        private const val LOW_BAT_MAX_DELAY_MILLIS = 240_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java))
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, TrackingService::class.java).setAction(ACTION_STOP),
            )
        }

        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

        /** 画面を閉じていても記録し続けるには、これも要る。 */
        fun hasBackgroundPermission(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
    }
}
