package com.fatcorn753.tabiato.map

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fatcorn753.tabiato.R
import com.fatcorn753.tabiato.data.AppPreferences
import com.fatcorn753.tabiato.data.FootprintRepository
import com.fatcorn753.tabiato.data.MapStyleType
import com.fatcorn753.tabiato.data.UserSettings
import com.fatcorn753.tabiato.mesh.MeshRasterizer
import com.fatcorn753.tabiato.mesh.MeshStyle
import com.fatcorn753.tabiato.mesh.RenderMode
import com.fatcorn753.tabiato.track.LocationPermissionState
import com.fatcorn753.tabiato.track.PermissionStep
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.launch
import java.util.Calendar

@SuppressLint("MissingPermission")
@Composable
fun MapScreen(
    repository: FootprintRepository,
    preferences: AppPreferences,
    permissions: LocationPermissionState,
    hasLocationPermission: Boolean,
    isTracking: Boolean,
    onToggleTracking: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by preferences.settings.collectAsStateWithLifecycle(initialValue = UserSettings())
    val index by repository.index.collectAsStateWithLifecycle()
    val cellCount by repository.cellCount.collectAsStateWithLifecycle(initialValue = 0)
    val totalVisits by repository.totalVisits.collectAsStateWithLifecycle(initialValue = 0)
    val maxVisitCount by repository.maxVisitCount.collectAsStateWithLifecycle(initialValue = 0)
    val trackPointCount by repository.trackPointCount.collectAsStateWithLifecycle(initialValue = 0)
    val firstRecordedAt by repository.firstRecordedAt.collectAsStateWithLifecycle(initialValue = null)

    // 日付を跨いでアプリに戻ってきたときも「今日の新規」などが更新されるようにする。
    var todayStart by remember { mutableLongStateOf(startOfToday()) }
    var weekStart by remember { mutableLongStateOf(startOfWeek()) }
    var monthStart by remember { mutableLongStateOf(startOfMonth()) }
    LifecycleResumeEffect(Unit) {
        todayStart = startOfToday()
        weekStart = startOfWeek()
        monthStart = startOfMonth()
        onPauseOrDispose { }
    }

    val newToday by repository.newCellCountSince(todayStart).collectAsStateWithLifecycle(initialValue = 0)
    val newThisWeek by repository.newCellCountSince(weekStart).collectAsStateWithLifecycle(initialValue = 0)
    val newThisMonth by repository.newCellCountSince(monthStart).collectAsStateWithLifecycle(initialValue = 0)

    var showStatsSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var permissionBannerDismissed by remember { mutableStateOf(false) }

    val meshStyle = remember(settings.renderMode, settings.meshColor, settings.fogOpacity) {
        MeshStyle(
            visitedColor = settings.meshColor.argb,
            fogColor = MeshStyle.fogColorWithOpacity(settings.fogOpacity),
            mode = settings.renderMode,
        )
    }

    // マスが増えるかスタイルが変わったら新しい提供元に差し替える。地図側がタイルを描き直す。
    val tileProvider = remember(index, meshStyle) {
        MeshTileProvider(
            rasterizer = MeshRasterizer(repository.grid, meshStyle),
            currentIndex = { index },
        )
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(TOKYO, DEFAULT_ZOOM)
    }

    val fusedClient = remember(context) { LocationServices.getFusedLocationProviderClient(context) }

    // 起動時に現在地（取れなければ最新の記録地点）へ一度だけ自動で移動する。
    LaunchedEffect(hasLocationPermission) {
        if (!hasLocationPermission) return@LaunchedEffect
        val fallback = repository.latestTrackPoint()?.let { LatLng(it.latitude, it.longitude) }
        fusedClient.lastLocation
            .addOnSuccessListener { loc ->
                val target = loc?.let { LatLng(it.latitude, it.longitude) } ?: fallback
                if (target != null) {
                    cameraPositionState.position = CameraPosition.fromLatLngZoom(target, DEFAULT_ZOOM)
                }
            }
            .addOnFailureListener {
                if (fallback != null) {
                    cameraPositionState.position = CameraPosition.fromLatLngZoom(fallback, DEFAULT_ZOOM)
                }
            }
    }

    val mapType = when (settings.mapStyle) {
        MapStyleType.NORMAL -> MapType.NORMAL
        MapStyleType.SATELLITE -> MapType.SATELLITE
        MapStyleType.TERRAIN -> MapType.TERRAIN
    }

    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()

    Box(modifier = modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            // 地図は画面いっぱいに描くが、Google ロゴは下のカードに隠れないよう余白の内側に収める。
            contentPadding = PaddingValues(
                top = safeInsets.calculateTopPadding() + 8.dp,
                bottom = CARD_RESERVED_HEIGHT,
                start = 8.dp,
                end = 8.dp,
            ),
            properties = MapProperties(
                isMyLocationEnabled = hasLocationPermission,
                mapType = mapType,
            ),
            uiSettings = MapUiSettings(
                // 自前のフローティングボタンで現在地移動を提供するため、SDK 既定ボタンは隠す。
                myLocationButtonEnabled = false,
                zoomControlsEnabled = false,
                compassEnabled = true,
            ),
        ) {
            TileOverlay(tileProvider = tileProvider)
        }

        // 上部オーバーレイ: 権限案内バナー + 記録状態バッジ / 右上操作ボタン
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    isTracking = isTracking,
                    modeLabel = settings.trackingMode.label,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallFloatingActionButton(
                        onClick = {
                            if (!hasLocationPermission) return@SmallFloatingActionButton
                            fusedClient.lastLocation.addOnSuccessListener { loc ->
                                if (loc != null) {
                                    scope.launch {
                                        cameraPositionState.animate(
                                            CameraUpdateFactory.newLatLngZoom(
                                                LatLng(loc.latitude, loc.longitude),
                                                maxOf(cameraPositionState.position.zoom, DEFAULT_ZOOM),
                                            ),
                                        )
                                    }
                                }
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = "現在地へ移動")
                    }

                    SmallFloatingActionButton(
                        onClick = { showSettingsSheet = true },
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "設定")
                    }
                }
            }

            if (permissions.step != PermissionStep.Ready && !permissionBannerDismissed) {
                PermissionHintBanner(
                    permissions = permissions,
                    onDismiss = { permissionBannerDismissed = true },
                )
            }

            if (settings.renderMode == RenderMode.HEATMAP) {
                HeatmapLegend(modifier = Modifier.align(Alignment.Start))
            }
        }

        // 下部サマリー＆操作カード
        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        ) {
            Column(Modifier.padding(14.dp)) {
                // 統計行（タップで詳細統計シートを開く）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { showStatsSheet = true }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Stat("塗ったマス", "%,d".format(cellCount))
                    Stat("今日の新規", "+%,d".format(newToday))
                    Stat("面積の目安", formatArea(areaKm2(cellCount, repository)))
                    Icon(
                        imageVector = Icons.Rounded.BarChart,
                        contentDescription = "詳しい統計を見る",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Spacer(Modifier.height(10.dp))

                // 表示モード切替 + 記録トグル
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RenderMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.renderMode == mode,
                                onClick = { scope.launch { preferences.setRenderMode(mode) } },
                                label = {
                                    Text(
                                        text = when (mode) {
                                            RenderMode.FILL -> "塗り"
                                            RenderMode.FOG -> "霧"
                                            RenderMode.HEATMAP -> "熱"
                                        },
                                    )
                                },
                            )
                        }
                    }

                    Button(
                        onClick = onToggleTracking,
                        colors = if (isTracking) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) {
                        Icon(
                            imageVector = if (isTracking) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isTracking) {
                                stringResource(R.string.tracking_stop)
                            } else {
                                stringResource(R.string.tracking_start)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showStatsSheet) {
        StatsBottomSheet(
            stats = FootprintStats(
                totalCells = cellCount,
                newToday = newToday,
                newThisWeek = newThisWeek,
                newThisMonth = newThisMonth,
                areaKm2 = areaKm2(cellCount, repository),
                totalVisits = totalVisits,
                maxVisitCount = maxVisitCount,
                trackPointCount = trackPointCount,
                firstRecordedAt = firstRecordedAt,
            ),
            onDismiss = { showStatsSheet = false },
        )
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            settings = settings,
            permissions = permissions,
            onTrackingModeChange = { scope.launch { preferences.setTrackingMode(it) } },
            onRenderModeChange = { scope.launch { preferences.setRenderMode(it) } },
            onMapStyleChange = { scope.launch { preferences.setMapStyle(it) } },
            onMeshColorChange = { scope.launch { preferences.setMeshColor(it) } },
            onFogOpacityChange = { scope.launch { preferences.setFogOpacity(it) } },
            onDismiss = { showSettingsSheet = false },
        )
    }
}

@Composable
private fun StatusPill(
    isTracking: Boolean,
    modeLabel: String,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        if (isTracking) {
                            Color(0xFF22C55E)
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    ),
            )
            Text(
                text = if (isTracking) "記録中・$modeLabel" else "停止中",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun PermissionHintBanner(
    permissions: LocationPermissionState,
    onDismiss: () -> Unit,
) {
    val message = when (permissions.step) {
        PermissionStep.NeedBackground -> stringResource(R.string.permission_background_rationale)
        PermissionStep.NeedNotification -> stringResource(R.string.permission_notification_rationale)
        else -> return
    }
    val actionLabel = if (permissions.backgroundNeedsSettings) {
        stringResource(R.string.permission_open_settings)
    } else {
        stringResource(R.string.permission_grant)
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    if (permissions.backgroundNeedsSettings) {
                        permissions.openAppSettings()
                    } else {
                        permissions.request()
                    }
                },
            ) {
                Text(actionLabel)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "閉じる",
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun HeatmapLegend(modifier: Modifier = Modifier) {
    val labels = listOf("1回", "2-3", "4-9", "10+")
    val colors = MeshStyle.DEFAULT_HEATMAP_COLORS
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { idx, label ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(colors[idx] or 0xFF000000.toInt())),
                    )
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 面積は緯度で変わるので、東京付近の1マスを基準にしたおおよその値。 */
private fun areaKm2(cellCount: Int, repository: FootprintRepository): Double {
    val side = repository.grid.cellSizeMeters(35.0)
    return cellCount * side * side / 1_000_000.0
}

private fun startOfToday(): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private fun startOfWeek(): Long {
    val cal = Calendar.getInstance()
    cal.firstDayOfWeek = Calendar.MONDAY
    cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    // 日曜日に月曜へ戻すと未来になる端末環境への安全策
    if (cal.timeInMillis > System.currentTimeMillis()) {
        cal.add(Calendar.DAY_OF_YEAR, -7)
    }
    return cal.timeInMillis
}

private fun startOfMonth(): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.DAY_OF_MONTH, 1)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private val TOKYO = LatLng(35.681236, 139.767125)
private const val DEFAULT_ZOOM = 15f

/** 下部のカードが覆う高さ。地図SDK のロゴをこの上に逃がす。 */
private val CARD_RESERVED_HEIGHT = 160.dp
