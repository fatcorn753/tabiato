package com.fatcorn753.tabiato.track

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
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
import com.fatcorn753.tabiato.data.TrackingMode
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
 * Android では、画面が消えている間も位置情報を取り続けるにはフォアグラウンドサービスが要る。
 * 常駐通知が1つ出るのはその代償で、消す方法は無い（OS の仕様）。
 */
class TrackingService : LifecycleService() {

    private lateinit var fused: FusedLocationProviderClient
    private lateinit var painter: TrackPainter
    private var requesting = false
    private var currentMode: TrackingMode = TrackingMode.BALANCED
    private var sessionNewCells = 0

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(::handleLocation)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        painter = TrackPainter(app().repository.grid)
        createChannel()
        _isRunning.value = true

        // 設定画面で記録モード（省電力 / 高精度）が変更されたら即座に反映する。
        lifecycleScope.launch {
            app().preferences.settings
                .map { it.trackingMode }
                .distinctUntilChanged()
                .collect { mode ->
                    if (mode != currentMode || !requesting) {
                        currentMode = mode
                        if (requesting) {
                            restartUpdates(mode)
                        }
                        updateNotification()
                    }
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
            val mode = app().preferences.currentSettings().trackingMode
            currentMode = mode
            startUpdates(mode)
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
        _isRunning.value = false
        super.onDestroy()
    }

    private fun restartUpdates(mode: TrackingMode) {
        if (requesting) {
            fused.removeLocationUpdates(callback)
            requesting = false
        }
        startUpdates(mode)
    }

    private fun startUpdates(mode: TrackingMode) {
        if (requesting) return
        if (!hasLocationPermission(this)) {
            Log.w(TAG, "位置情報の権限が無いので記録を開始できない")
            stopSelf()
            return
        }

        val request = buildLocationRequest(mode)

        try {
            fused.requestLocationUpdates(request, callback, mainLooper)
            requesting = true
        } catch (e: SecurityException) {
            // 実行中に権限を取り消されるとここに来る。
            Log.w(TAG, "位置情報の権限が取り消された", e)
            stopSelf()
        }
    }

    private fun buildLocationRequest(mode: TrackingMode): LocationRequest = when (mode) {
        TrackingMode.BALANCED -> LocationRequest.Builder(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            BALANCED_INTERVAL_MILLIS,
        )
            .setMinUpdateIntervalMillis(BALANCED_MIN_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(BALANCED_MIN_DISTANCE_METERS)
            .setWaitForAccurateLocation(false)
            .build()

        TrackingMode.HIGH_ACCURACY -> LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            HIGH_INTERVAL_MILLIS,
        )
            .setMinUpdateIntervalMillis(HIGH_MIN_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(HIGH_MIN_DISTANCE_METERS)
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
            "${currentMode.label}モード・今回 +%,d マス開拓".format(sessionNewCells)
        } else {
            "${currentMode.label}モード・${getString(R.string.tracking_notification_text)}"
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

        // 省電力モード: Wi-Fi/基地局併用で電池消費を抑える。1マス約63mなので普段使いに十分。
        private const val BALANCED_INTERVAL_MILLIS = 30_000L
        private const val BALANCED_MIN_INTERVAL_MILLIS = 10_000L
        private const val BALANCED_MIN_DISTANCE_METERS = 30f

        // 高精度モード: 散歩や旅行など細かい道を綺麗に塗りたいとき用。
        private const val HIGH_INTERVAL_MILLIS = 5_000L
        private const val HIGH_MIN_INTERVAL_MILLIS = 2_000L
        private const val HIGH_MIN_DISTANCE_METERS = 10f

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
