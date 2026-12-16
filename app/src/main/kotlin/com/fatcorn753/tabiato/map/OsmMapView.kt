package com.fatcorn753.tabiato.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fatcorn753.tabiato.data.MapStyleType
import com.fatcorn753.tabiato.data.PhotoPinEntity
import com.fatcorn753.tabiato.mesh.MeshGrid
import com.fatcorn753.tabiato.mesh.MeshStyle
import com.fatcorn753.tabiato.mesh.VisitedCellIndex
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File

/** カメラ移動のリクエスト。nonce を変えることで同じ座標への再移動も発火できる。 */
data class CameraMoveCommand(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double = 15.5,
    val animate: Boolean = true,
    val nonce: Long = System.nanoTime(),
)

/** 地図の現在表示領域を親から参照するためのホルダ（お店検索の周辺優先に使う）。 */
class OsmMapControllerHolder {
    internal var mapView: MapView? = null

    fun currentZoom(): Double = mapView?.zoomLevelDouble ?: 15.0

    fun currentBounds(): DoubleArray? {
        val b = mapView?.boundingBox ?: return null
        return doubleArrayOf(b.lonWest, b.latSouth, b.lonEast, b.latNorth)
    }
}

private val GSI_PALE_SOURCE: OnlineTileSourceBase = object : XYTileSource(
    "GsiPale",
    5,
    18,
    256,
    ".png",
    arrayOf("https://cyberjapandata.gsi.go.jp/xyz/pale/"),
    "出典: 国土地理院",
) {
    override fun getTileURLString(pMapTileIndex: Long): String =
        "$baseUrl${MapTileIndex.getZoom(pMapTileIndex)}/${MapTileIndex.getX(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}$mImageFilenameEnding"
}

private val GSI_PHOTO_SOURCE: OnlineTileSourceBase = object : XYTileSource(
    "GsiSeamlessPhoto",
    2,
    18,
    256,
    ".jpg",
    arrayOf("https://cyberjapandata.gsi.go.jp/xyz/seamlessphoto/"),
    "出典: 国土地理院",
) {
    override fun getTileURLString(pMapTileIndex: Long): String =
        "$baseUrl${MapTileIndex.getZoom(pMapTileIndex)}/${MapTileIndex.getX(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}$mImageFilenameEnding"
}

@Composable
fun OsmMapView(
    grid: MeshGrid,
    index: VisitedCellIndex,
    meshStyle: MeshStyle,
    mapStyle: MapStyleType,
    hasLocationPermission: Boolean,
    showPhotoPins: Boolean,
    groupedPhotoPins: List<List<PhotoPinEntity>>,
    selectedPlace: PlaceResult?,
    cameraCommand: CameraMoveCommand?,
    controllerHolder: OsmMapControllerHolder,
    onPhotoPinClick: (List<PhotoPinEntity>) -> Unit,
    onSearchPinClick: (PlaceResult) -> Unit,
    onMapLongPress: (Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // osmdroid の初期設定（User-Agent とアプリ内キャッシュディレクトリ）
    remember(context) {
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = context.packageName
        cfg.osmdroidBasePath = File(context.cacheDir, "osmdroid")
        cfg.osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
        true
    }

    val meshOverlay = remember(grid) { MeshMapOverlay(grid) }
    val photoPinIcon = remember(context) { createCirclePinDrawable(context, 0xFFF59E0B.toInt(), 28) }
    val searchPinIcon = remember(context) { createCirclePinDrawable(context, 0xFFEF4444.toInt(), 34) }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(tileSourceFor(mapStyle))
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 4.0
            maxZoomLevel = 19.5
            controller.setZoom(15.0)
            controller.setCenter(GeoPoint(35.681236, 139.767125))
            overlays.add(meshOverlay)
            overlays.add(
                MapEventsOverlay(
                    object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean = false
                        override fun longPressHelper(p: GeoPoint): Boolean {
                            onMapLongPress(p.latitude, p.longitude)
                            return true
                        }
                    },
                ),
            )
        }
    }

    val myLocationOverlay = remember(mapView) {
        MyLocationNewOverlay(GpsMyLocationProvider(context), mapView)
    }

    // ライフサイクル連動
    DisposableEffect(lifecycleOwner, mapView) {
        controllerHolder.mapView = mapView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    if (hasLocationPermission) myLocationOverlay.enableMyLocation()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    myLocationOverlay.disableMyLocation()
                    mapView.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            myLocationOverlay.disableMyLocation()
            controllerHolder.mapView = null
            mapView.onDetach()
        }
    }

    // 現在地オーバーレイの有効化
    LaunchedEffect(hasLocationPermission, mapView) {
        if (hasLocationPermission) {
            if (!mapView.overlays.contains(myLocationOverlay)) {
                mapView.overlays.add(myLocationOverlay)
            }
            myLocationOverlay.enableMyLocation()
        } else {
            myLocationOverlay.disableMyLocation()
            mapView.overlays.remove(myLocationOverlay)
        }
        mapView.invalidate()
    }

    // 地図タイルソースの切り替え
    LaunchedEffect(mapStyle, mapView) {
        mapView.setTileSource(tileSourceFor(mapStyle))
        mapView.invalidate()
    }

    // メッシュデータの更新
    LaunchedEffect(index, meshStyle, mapView) {
        if (meshOverlay.update(index, meshStyle)) {
            mapView.invalidate()
        }
    }

    // カメラ移動コマンドの実行
    LaunchedEffect(cameraCommand, mapView) {
        val cmd = cameraCommand ?: return@LaunchedEffect
        val target = GeoPoint(cmd.latitude, cmd.longitude)
        if (cmd.animate) {
            mapView.controller.animateTo(target, cmd.zoom, 420L)
        } else {
            mapView.controller.setZoom(cmd.zoom)
            mapView.controller.setCenter(target)
        }
    }

    // 写真ピン＆検索結果ピンの同期
    LaunchedEffect(showPhotoPins, groupedPhotoPins, selectedPlace, mapView) {
        mapView.overlays.removeAll { it is Marker }

        if (showPhotoPins) {
            for (group in groupedPhotoPins) {
                val rep = group.first()
                val marker = Marker(mapView).apply {
                    position = GeoPoint(rep.latitude, rep.longitude)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = photoPinIcon
                    title = if (group.size == 1) "写真" else "写真 ${group.size}枚"
                    setOnMarkerClickListener { _, _ ->
                        onPhotoPinClick(group)
                        true
                    }
                }
                mapView.overlays.add(marker)
            }
        }

        if (selectedPlace != null) {
            val marker = Marker(mapView).apply {
                position = GeoPoint(selectedPlace.latitude, selectedPlace.longitude)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = searchPinIcon
                title = selectedPlace.name
                setOnMarkerClickListener { _, _ ->
                    onSearchPinClick(selectedPlace)
                    true
                }
            }
            mapView.overlays.add(marker)
        }

        mapView.invalidate()
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
    )
}

private fun tileSourceFor(style: MapStyleType): OnlineTileSourceBase = when (style) {
    MapStyleType.OSM -> TileSourceFactory.MAPNIK
    MapStyleType.GSI_PALE -> GSI_PALE_SOURCE
    MapStyleType.GSI_PHOTO -> GSI_PHOTO_SOURCE
}

/** 地図上でくっきり見える白縁つきの丸型ピンを描画する。 */
private fun createCirclePinDrawable(context: Context, fillColor: Int, sizeDp: Int): Drawable {
    val density = context.resources.displayMetrics.density
    val px = (sizeDp * density).toInt().coerceAtLeast(24)
    val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = px / 2f
    val cy = px / 2f
    val r = px * 0.38f

    // 落ち影
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55000000
    }
    canvas.drawCircle(cx, cy + density * 1.5f, r + density * 2f, shadowPaint)

    // 白い外枠
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    canvas.drawCircle(cx, cy, r + density * 2f, borderPaint)

    // 本体色
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
    }
    canvas.drawCircle(cx, cy, r, fillPaint)

    // 中央の白い点
    canvas.drawCircle(cx, cy, r * 0.34f, borderPaint)

    return BitmapDrawable(context.resources, bmp)
}
