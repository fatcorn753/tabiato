package com.fatcorn753.tabiato.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fatcorn753.tabiato.data.MapStyleType
import com.fatcorn753.tabiato.data.MeshColorPreset
import com.fatcorn753.tabiato.data.TrackingMode
import com.fatcorn753.tabiato.data.UserSettings
import com.fatcorn753.tabiato.mesh.RenderMode
import com.fatcorn753.tabiato.photo.PhotoScanResult
import com.fatcorn753.tabiato.track.LocationPermissionState
import com.fatcorn753.tabiato.track.PermissionStep
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    settings: UserSettings,
    permissions: LocationPermissionState,
    isBatteryOptimizationIgnored: Boolean,
    photoPinCount: Int,
    isScanningPhotos: Boolean,
    photoScanProgress: PhotoScanResult?,
    isBusyDataOp: Boolean,
    statusMessage: String?,
    onTrackingModeChange: (TrackingMode) -> Unit,
    onRenderModeChange: (RenderMode) -> Unit,
    onMapStyleChange: (MapStyleType) -> Unit,
    onMeshColorChange: (MeshColorPreset) -> Unit,
    onFogOpacityChange: (Float) -> Unit,
    onShowPhotoPinsChange: (Boolean) -> Unit,
    onScanPhotos: () -> Unit,
    onImportGpx: () -> Unit,
    onExportGpx: () -> Unit,
    onRebuildCells: () -> Unit,
    onRequestIgnoreBatteryOptimization: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = "表示と記録の設定",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            statusMessage?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            // 1. 記録モード
            SettingSection(title = "記録モード") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackingMode.entries.forEach { mode ->
                        val selected = settings.trackingMode == mode
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onTrackingModeChange(mode) },
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 2. メッシュの表示モード
            SettingSection(title = "メッシュの表示") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RenderMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.renderMode == mode,
                            onClick = { onRenderModeChange(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }

            // 3. 塗りつぶし色 or 霧の濃さ
            if (settings.renderMode == RenderMode.FILL) {
                SettingSection(title = "メッシュの色") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MeshColorPreset.entries.forEach { preset ->
                            val selected = settings.meshColor == preset
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { onMeshColorChange(preset) },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.previewArgb))
                                        .then(
                                            if (selected) {
                                                Modifier.border(
                                                    width = 2.5.dp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    shape = CircleShape,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = preset.label,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            } else if (settings.renderMode == RenderMode.FOG) {
                SettingSection(title = "霧の濃さ (${(settings.fogOpacity * 100).roundToInt()}%)") {
                    Slider(
                        value = settings.fogOpacity,
                        onValueChange = onFogOpacityChange,
                        valueRange = 0.35f..0.92f,
                    )
                }
            }

            // 4. 地図タイプ
            SettingSection(title = "地図の種類") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MapStyleType.entries.forEach { style ->
                        FilterChip(
                            selected = settings.mapStyle == style,
                            onClick = { onMapStyleChange(style) },
                            label = { Text(style.label) },
                        )
                    }
                }
            }

            HorizontalDivider()

            // 5. 写真（EXIF）連携
            SettingSection(title = "写真から足跡を取り込む") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "地図上に写真ピンを表示",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "取り込み済み: %,d 枚".format(photoPinCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.showPhotoPins,
                        onCheckedChange = onShowPhotoPinsChange,
                    )
                }

                if (isScanningPhotos) {
                    val prog = photoScanProgress
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (prog != null && prog.totalCount > 0) {
                            LinearProgressIndicator(
                                progress = { prog.scannedCount.toFloat() / prog.totalCount.toFloat() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "スキャン中: %,d / %,d 枚（GPS付き %,d 枚）".format(
                                    prog.scannedCount,
                                    prog.totalCount,
                                    prog.matchedWithGps,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "端末の写真を検索中...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    FilledTonalButton(
                        onClick = onScanPhotos,
                        enabled = !isBusyDataOp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("位置情報つき写真をスキャン")
                    }
                }
            }

            HorizontalDivider()

            // 6. データ管理（GPX インポート / エクスポート / 再計算）
            SettingSection(title = "データ管理・GPX 連携") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onImportGpx,
                        enabled = !isBusyDataOp && !isScanningPhotos,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("GPX 読込")
                    }
                    OutlinedButton(
                        onClick = onExportGpx,
                        enabled = !isBusyDataOp && !isScanningPhotos,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("GPX 書出")
                    }
                }

                TextButton(
                    onClick = onRebuildCells,
                    enabled = !isBusyDataOp && !isScanningPhotos,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("生ログと写真からメッシュを再計算")
                }
            }

            HorizontalDivider()

            // 7. 権限・バックグラウンド安定動作ステータス
            SettingSection(title = "バックグラウンド記録の権限・安定動作") {
                val isReady = permissions.step == PermissionStep.Ready
                val statusText = when (permissions.step) {
                    PermissionStep.Ready -> "常に許可・通知ともに設定済み"
                    PermissionStep.NeedBackground -> "位置情報が「常に許可」になっていません"
                    PermissionStep.NeedNotification -> "常駐通知の権限が未許可です"
                    PermissionStep.NeedForeground -> "位置情報が未許可です"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (isReady) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!isReady) {
                        TextButton(
                            onClick = {
                                if (permissions.backgroundNeedsSettings) {
                                    permissions.openAppSettings()
                                } else {
                                    permissions.request()
                                }
                            },
                        ) {
                            Text(if (permissions.backgroundNeedsSettings) "設定を開く" else "許可する")
                        }
                    }
                }

                // バッテリー最適化（Doze）の除外確認
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = if (isBatteryOptimizationIgnored) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.WarningAmber
                            },
                            contentDescription = null,
                            tint = if (isBatteryOptimizationIgnored) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (isBatteryOptimizationIgnored) {
                                "バッテリー制限なし（画面消灯中も安定記録）"
                            } else {
                                "バッテリー最適化が有効（記録が止まる場合あり）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!isBatteryOptimizationIgnored) {
                        TextButton(onClick = onRequestIgnoreBatteryOptimization) {
                            Text("解除する")
                        }
                    }
                }

                Text(
                    text = "※ 同じ場所に5分以上留まると自動で滞在省電力（3分間隔）へ切り替わり、動き出すと自動で復帰します。電池残量15%以下でも省電力に自動切替されます。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun SettingSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}
