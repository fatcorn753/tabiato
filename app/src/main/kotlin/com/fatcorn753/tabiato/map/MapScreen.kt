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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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
import com.fatcorn753.tabiato.mesh.MeshGrid
import com.fatcorn753.tabiato.mesh.MeshStyle
import com.fatcorn753.tabiato.mesh.RenderMode
import com.fatcorn753.tabiato.photo.PhotoScanResult
import com.fatcorn753.tabiato.photo.PhotoScanner
import com.fatcorn753.tabiato.track.BatteryOptimizationHelper
import com.fatcorn753.tabiato.track.LocationPermissionState
import com.fatcorn753.tabiato.track.PermissionStep
import com.fatcorn753.tabiato.track.TrackingService
import com.google.android.gms.location.LocationServices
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
    val keyboard = LocalSoftwareKeyboardController.current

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

    // お店・場所検索の状態
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<PlaceResult>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var selectedPlace by remember { mutableStateOf<PlaceResult?>(null) }
    var showPlaceSheet by remember { mutableStateOf(false) }

    // 地図カメラ・現在地
    val mapHolder = remember { OsmMapControllerHolder() }
    var cameraCommand by remember { mutableStateOf<CameraMoveCommand?>(null) }
    var lastKnownLatLon by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    // 写真スキャン・GPX 操作の状態
    var isScanningPhotos by remember { mutableStateOf(false) }
    var photoScanProgress by remember { mutableStateOf<PhotoScanResult?>(null) }
    var isBusyDataOp by remember { mutableStateOf(false) }
    var settingsStatusMessage by remember { mutableStateOf<String?>(null) }

    fun performSearch() {
        val q = searchQuery.trim()
        if (q.isEmpty()) return
        keyboard?.hide()
        scope.launch {
            isSearching = true
            searchError = null
            try {
                val results = PlaceSearchClient.search(q, viewbox = mapHolder.currentBounds())
                searchResults = results
                if (results.isEmpty()) {
                    searchError = "「$q」に一致する場所が見つかりませんでした"
                }
            } catch (e: Exception) {
                searchResults = emptyList()
                searchError = "検索に失敗しました（通信環境を確認してください）"
            } finally {
                isSearching = false
            }
        }
    }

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

    val fusedClient = remember(context) { LocationServices.getFusedLocationProviderClient(context) }

    // 起動時に現在地（取れなければ最新の記録地点）へ一度だけ移動する。
    LaunchedEffect(hasLocationPermission) {
        if (!hasLocationPermission) return@LaunchedEffect
        val fallback = repository.latestTrackPoint()?.let { it.latitude to it.longitude }
        fusedClient.lastLocation
            .addOnSuccessListener { loc ->
                val target = loc?.let { it.latitude to it.longitude } ?: fallback
                if (target != null) {
                    lastKnownLatLon = target
                    cameraCommand = CameraMoveCommand(target.first, target.second, DEFAULT_ZOOM, animate = false)
                }
            }
            .addOnFailureListener {
                if (fallback != null) {
                    lastKnownLatLon = fallback
                    cameraCommand = CameraMoveCommand(fallback.first, fallback.second, DEFAULT_ZOOM, animate = false)
                }
            }
    }

    Box(modifier = modifier.fillMaxSize()) {
        OsmMapView(
            grid = repository.grid,
            index = index,
            meshStyle = meshStyle,
            mapStyle = settings.mapStyle,
            hasLocationPermission = hasLocationPermission,
            showPhotoPins = settings.showPhotoPins,
            groupedPhotoPins = groupedPhotoPins,
            selectedPlace = selectedPlace,
            cameraCommand = cameraCommand,
            controllerHolder = mapHolder,
            onPhotoPinClick = { selectedPhotos = it },
            onSearchPinClick = {
                selectedPlace = it
                showPlaceSheet = true
            },
            onMapLongPress = { lat, lon ->
                scope.launch {
                    val place = PlaceSearchClient.reverse(lat, lon)
                    selectedPlace = place
                    showPlaceSheet = true
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 上部オーバーレイ: 検索バー + ステータス/現在地ボタン + 検索結果 + 権限バナー
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // お店・場所検索バー（右端に設定ボタン）
            PlaceSearchBar(
                query = searchQuery,
                isSearching = isSearching,
                onQueryChange = {
                    searchQuery = it
                    if (it.isBlank()) {
                        searchResults = emptyList()
                        searchError = null
                    }
                },
                onSearch = ::performSearch,
                onClear = {
                    searchQuery = ""
                    searchResults = emptyList()
                    searchError = null
                    keyboard?.hide()
                },
                onOpenSettings = { showSettingsSheet = true },
            )

            // 検索結果ドロップダウン
            if (searchResults.isNotEmpty() || searchError != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (searchError != null && searchResults.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = searchError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { searchError = null },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "閉じる", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                        ) {
                            items(searchResults) { place ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPlace = place
                                            showPlaceSheet = true
                                            searchResults = emptyList()
                                            searchError = null
                                            cameraCommand = CameraMoveCommand(
                                                latitude = place.latitude,
                                                longitude = place.longitude,
                                                zoom = 16.5,
                                                animate = true,
                                            )
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Place,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = place.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            place.categoryLabel?.let { cat ->
                                                Text(
                                                    text = cat,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        Text(
                                            text = place.address,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            }

            // 記録ステータス（タップでも ON/OFF 可能） + 現在地ボタン
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    isTracking = isTracking,
                    modeLabel = trackingProfile.statusLabel,
                    onClick = onToggleTracking,
                )

                SmallFloatingActionButton(
                    onClick = {
                        if (!hasLocationPermission) return@SmallFloatingActionButton
                        fusedClient.lastLocation.addOnSuccessListener { loc ->
                            if (loc != null) {
                                lastKnownLatLon = loc.latitude to loc.longitude
                                cameraCommand = CameraMoveCommand(
                                    latitude = loc.latitude,
                                    longitude = loc.longitude,
                                    zoom = maxOf(mapHolder.currentZoom(), DEFAULT_ZOOM),
                                    animate = true,
                                )
                            }
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "現在地へ移動")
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

        // 下部エリア: 地図出典 + サマリー＆操作カード
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = when (settings.mapStyle) {
                    MapStyleType.OSM -> "© OpenStreetMap contributors"
                    MapStyleType.GSI_PALE, MapStyleType.GSI_PHOTO -> "地図データ: 国土地理院"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                modifier = Modifier
                    .align(Alignment.End)
                    .background(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                        MaterialTheme.shapes.extraSmall,
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            ) {
                Column(Modifier.padding(14.dp)) {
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
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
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
                                text = if (isTracking) {
                                    stringResource(R.string.tracking_stop)
                                } else {
                                    stringResource(R.string.tracking_start)
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPlaceSheet && selectedPlace != null) {
        val place = selectedPlace!!
        val cellKey = repository.grid.cellOf(place.latitude, place.longitude)
        val visitCount = index.visitCountOf(cellKey)
        val dist = lastKnownLatLon?.let { (lat, lon) ->
            MeshGrid.distanceMeters(lat, lon, place.latitude, place.longitude)
        }
        PlaceDetailBottomSheet(
            place = place,
            visitCountAtPlace = visitCount,
            distanceMeters = dist,
            onClearPin = { selectedPlace = null },
            onDismiss = { showPlaceSheet = false },
        )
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
private fun PlaceSearchBar(
    query: String,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isSearching) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "検索",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable(onClick = onSearch),
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "お店・駅・場所を検索（長押しで調査）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (query.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "クリア",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "設定",
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    isTracking: Boolean,
    modeLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shadowElevation = 2.dp,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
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

private const val DEFAULT_ZOOM = 15.5
private const val MAX_MAP_PHOTO_PINS = 300
