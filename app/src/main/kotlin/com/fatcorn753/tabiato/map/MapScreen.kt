package com.fatcorn753.tabiato.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberCameraPositionState
import com.fatcorn753.tabiato.data.FootprintRepository
import com.fatcorn753.tabiato.mesh.MeshRasterizer
import com.fatcorn753.tabiato.mesh.MeshStyle

@Composable
fun MapScreen(
    repository: FootprintRepository,
    hasLocationPermission: Boolean,
    isTracking: Boolean,
    onToggleTracking: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val index by repository.index.collectAsStateWithLifecycle()
    val cellCount by repository.cellCount.collectAsStateWithLifecycle(initialValue = 0)
    val newToday by repository.newCellCountSince(startOfToday())
        .collectAsStateWithLifecycle(initialValue = 0)

    var fogMode by remember { mutableStateOf(false) }
    var satellite by remember { mutableStateOf(false) }

    // マスが増えたら新しい提供元に差し替える。地図側がタイルを描き直す。
    val tileProvider = remember(index, fogMode) {
        MeshTileProvider(
            rasterizer = MeshRasterizer(repository.grid, MeshStyle(fog = fogMode)),
            currentIndex = { index },
        )
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(TOKYO, 15f)
    }
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()

    Box(modifier = modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            // 地図は画面いっぱいに描くが、地図SDK が置くボタンや Google ロゴは
            // この余白の内側に収まる。これを渡さないと現在地ボタンがステータスバーに潜って
            // 押せなくなり、Google ロゴが下のカードに隠れる（ロゴの表示は利用規約上の義務）。
            contentPadding = PaddingValues(
                top = safeInsets.calculateTopPadding() + 8.dp,
                bottom = CARD_RESERVED_HEIGHT,
                start = 8.dp,
                end = 8.dp,
            ),
            properties = MapProperties(
                isMyLocationEnabled = hasLocationPermission,
                mapType = if (satellite) MapType.SATELLITE else MapType.NORMAL,
            ),
            uiSettings = MapUiSettings(
                myLocationButtonEnabled = hasLocationPermission,
                zoomControlsEnabled = false,
            ),
        ) {
            TileOverlay(tileProvider = tileProvider)
        }

        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Stat("塗ったマス", "%,d".format(cellCount))
                    Stat("今日の新規", "%,d".format(newToday))
                    Stat("面積の目安", "%.2f km²".format(areaKm2(cellCount, repository)))
                }
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = fogMode,
                        onClick = { fogMode = !fogMode },
                        label = { Text("霧") },
                    )
                    FilterChip(
                        selected = satellite,
                        onClick = { satellite = !satellite },
                        label = { Text("航空写真") },
                    )
                    Button(onClick = onToggleTracking) {
                        Text(if (isTracking) "記録を停止" else "記録を開始")
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/** 面積は緯度で変わるので、東京付近の1マスを基準にしたおおよその値。 */
private fun areaKm2(cellCount: Int, repository: FootprintRepository): Double {
    val side = repository.grid.cellSizeMeters(35.0)
    return cellCount * side * side / 1_000_000.0
}

private fun startOfToday(): Long {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private val TOKYO = LatLng(35.681236, 139.767125)

/** 下部のカードが覆う高さ。地図SDK のロゴとボタンをこの上に逃がす。 */
private val CARD_RESERVED_HEIGHT = 150.dp
