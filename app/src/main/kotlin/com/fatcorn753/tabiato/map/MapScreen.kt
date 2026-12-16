package com.fatcorn753.tabiato.map

import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.fatcorn753.tabiato.data.GpxCodec
import com.fatcorn753.tabiato.data.MapStyleType
import com.fatcorn753.tabiato.data.PhotoPinEntity
import com.fatcorn753.tabiato.data.UserSettings
import com.fatcorn753.tabiato.mesh.MeshRasterizer
import com.fatcorn753.tabiato.mesh.MeshStyle
import com.fatcorn753.tabiato.mesh.RenderMode
import com.fatcorn753.tabiato.photo.PhotoScanResult
import com.fatcorn753.tabiato.photo.PhotoScanner
import com.fatcorn753.tabiato.track.BatteryOptimizationHelper
import com.fatcorn753.tabiato.track.LocationPermissionState
import com.fatcorn753.tabiato.track.PermissionStep
import com.fatcorn753.tabiato.track.TrackingService
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
    val trackingProfile by TrackingService.profile.collectAsStateWithLifecycle()
    val index by repository.index.collectAsStateWithLifecycle()
    val cellCount by repository.cellCount.collectAsStateWithLifecycle(initialValue = 0)
    val totalVisits by repository.totalVisits.collectAsStateWithLifecycle(initialValue = 0)
    val maxVisitCount by repository.maxVisitCount.collectAsStateWithLifecycle(initialValue = 0)
    val trackPointCount by repository.trackPointCount.collectAsStateWithLifecycle(initialValue = 0)
    val photoPinCount by repository.photoPinCount.collectAsStateWithLifecycle(initialValue = 0)
    val photoPins by repository.photoPins.collectAsStateWithLifecycle(initialValue = emptyList())
    val firstRecordedAt by repository.firstRecordedAt.collectAsStateWithLifecycle(initialValue = null)

    // 日付を跨いでアプリに戻ってきたときも「今日の新規」やバッテリー最適化状態が更新されるようにする。
    var todayStart by remember { mutableLongStateOf(startOfToday()) }
    var weekStart by remember { mutableLongStateOf(startOfWeek()) }
    var monthStart by remember { mutableLongStateOf(startOfMonth()) }
    var isBatteryOptimizationIgnored by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringOptimizations(context))
    }
    LifecycleResumeEffect(Unit) {
        todayStart = startOfToday()
        weekStart = startOfWeek()
        monthStart = startOfMonth()
        isBatteryOptimizationIgnored = BatteryOptimizationHelper.isIgnoringOptimizations(context)
        onPauseOrDispose { }
    }

    val newToday by repository.newCellCountSince(todayStart).collectAsStateWithLifecycle(initialValue = 0)
    val newThisWeek by repository.newCellCountSince(weekStart).collectAsStateWithLifecycle(initialValue = 0)
    val newThisMonth by repository.newCellCountSince(monthStart).collectAsStateWithLifecycle(initialValue = 0)

    var showStatsSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var selectedPhotos by remember { mutableStateOf<List<PhotoPinEntity>?>(null) }
    var permissionBannerDismissed by remember { mutableStateOf(false) }

    var isScanningPhotos by remember { mutableStateOf(false) }
    var photoScanProgress by remember { mutableStateOf<PhotoScanResult?>(null) }
    var isBusyDataOp by remember { mutableStateOf(false) }
    var settingsStatusMessage by remember { mutableStateOf<String?>(null) }

    fun launchPhotoScan() {
        if (isScanningPhotos) return
        scope.launch {
            isScanningPhotos = true
            photoScanProgress = null
            settingsStatusMessage = null
            try {
                val res = PhotoScanner.scanAndImport(context, repository) { prog ->
                    photoScanProgress = prog
                }
                settingsStatusMessage =
                    "写真スキャン完了: %,d枚確認・GPS付き%,d枚・新規 +%,dマス".format(
                        res.scannedCount,
                        res.matchedWithGps,
                        res.newCellsAdded,
                    )
            } catch (e: Exception) {
                settingsStatusMessage = "写真スキャンに失敗しました: ${e.message ?: "不明なエラー"}"
            } finally {
                isScanningPhotos = false
            }
        }
    }

    val photoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (PhotoScanner.hasPhotoPermissions(context)) {
            launchPhotoScan()
        } else {
            settingsStatusMessage = "写真の位置情報を読み取る権限が許可されませんでした"
        }
    }

    val gpxImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusyDataOp = true
            settingsStatusMessage = "GPX を読み込み中..."
            try {
                val fixes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { GpxCodec.parse(it) }
                        ?: emptyList()
                }
                if (fixes.isEmpty()) {
                    settingsStatusMessage = "GPX から有効な位置情報が見つかりませんでした"
                } else {
                    val res = withContext(Dispatchers.IO) { repository.importFixes(fixes) }
                    settingsStatusMessage =
                        "GPX 取り込み完了: %,d点読込・新規 +%,dマス".format(
                            res.importedPoints,
                            res.newCellsAdded,
                        )
                }
            } catch (e: Exception) {
                settingsStatusMessage = "GPX の読み込みに失敗しました: ${e.message ?: "形式エラー"}"
            } finally {
                isBusyDataOp = false
            }
        }
    }

    val gpxExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusyDataOp = true
            settingsStatusMessage = "GPX を書き出し中..."
            try {
                val count = withContext(Dispatchers.IO) {
                    val points = repository.allTrackPoints()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        GpxCodec.export(points, out)
                    }
                    points.size
                }
                settingsStatusMessage = "GPX 書き出し完了（%,d点の軌跡）".format(count)
            } catch (e: Exception) {
                settingsStatusMessage = "GPX の書き出しに失敗しました: ${e.message ?: "不明なエラー"}"
            } finally {
                isBusyDataOp = false
            }
        }
    }

    // 同じセルの写真は1本のピンにまとめて描画負荷を抑える（最大300箇所）。
    val groupedPhotoPins = remember(photoPins) {
        photoPins.groupBy { it.cellKey }.values.take(MAX_MAP_PHOTO_PINS)
    }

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

            if (settings.showPhotoPins && groupedPhotoPins.isNotEmpty()) {
                val pinIcon = remember {
                    BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)
                }
                groupedPhotoPins.forEach { group ->
                    val rep = group.first()
                    val markerState = remember(rep.cellKey) {
                        MarkerState(position = LatLng(rep.latitude, rep.longitude))
                    }
                    Marker(
                        state = markerState,
                        title = if (group.size == 1) "写真" else "写真 ${group.size}枚",
                        icon = pinIcon,
                        onClick = {
                            selectedPhotos = group
                            true
                        },
                    )
                }
            }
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
                    modeLabel = trackingProfile.statusLabel,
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

    selectedPhotos?.let { photos ->
        PhotoPreviewBottomSheet(
            photos = photos,
            onDismiss = { selectedPhotos = null },
        )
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
                photoPinCount = photoPinCount,
                firstRecordedAt = firstRecordedAt,
            ),
            onDismiss = { showStatsSheet = false },
        )
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            settings = settings,
            permissions = permissions,
            isBatteryOptimizationIgnored = isBatteryOptimizationIgnored,
            photoPinCount = photoPinCount,
            isScanningPhotos = isScanningPhotos,
            photoScanProgress = photoScanProgress,
            isBusyDataOp = isBusyDataOp,
            statusMessage = settingsStatusMessage,
            onTrackingModeChange = { scope.launch { preferences.setTrackingMode(it) } },
            onRenderModeChange = { scope.launch { preferences.setRenderMode(it) } },
            onMapStyleChange = { scope.launch { preferences.setMapStyle(it) } },
            onMeshColorChange = { scope.launch { preferences.setMeshColor(it) } },
            onFogOpacityChange = { scope.launch { preferences.setFogOpacity(it) } },
            onShowPhotoPinsChange = { scope.launch { preferences.setShowPhotoPins(it) } },
            onScanPhotos = {
                if (PhotoScanner.hasPhotoPermissions(context)) {
                    launchPhotoScan()
                } else {
                    photoPermissionLauncher.launch(PhotoScanner.requiredPermissions())
                }
            },
            onImportGpx = { gpxImportLauncher.launch(arrayOf("*/*")) },
            onExportGpx = {
                val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                gpxExportLauncher.launch("tabiato_$date.gpx")
            },
            onRebuildCells = {
                scope.launch {
                    isBusyDataOp = true
                    settingsStatusMessage = "メッシュを再計算中..."
                    try {
                        val total = withContext(Dispatchers.IO) { repository.rebuildCellsFromLogs() }
                        settingsStatusMessage = "再計算完了（合計 %,d マス）".format(total)
                    } catch (e: Exception) {
                        settingsStatusMessage = "再計算に失敗しました: ${e.message ?: "不明なエラー"}"
                    } finally {
                        isBusyDataOp = false
                    }
                }
            },
            onRequestIgnoreBatteryOptimization = {
                BatteryOptimizationHelper.requestIgnoreOptimizations(context)
            },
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
private const val MAX_MAP_PHOTO_PINS = 300

/** 下部のカードが覆う高さ。地図SDK のロゴをこの上に逃がす。 */
private val CARD_RESERVED_HEIGHT = 160.dp
