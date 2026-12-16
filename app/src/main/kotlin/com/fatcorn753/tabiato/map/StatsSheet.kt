package com.fatcorn753.tabiato.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FootprintStats(
    val totalCells: Int,
    val newToday: Int,
    val newThisWeek: Int,
    val newThisMonth: Int,
    val areaKm2: Double,
    val totalVisits: Int,
    val maxVisitCount: Int,
    val trackPointCount: Int,
    val photoPinCount: Int,
    val firstRecordedAt: Long?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsBottomSheet(
    stats: FootprintStats,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "旅跡の統計",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            // メイン指標（2x2 グリッド風）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatTile(
                    label = "開拓したマス",
                    value = "%,d".format(stats.totalCells),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "面積の目安",
                    value = formatArea(stats.areaKm2),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatTile(
                    label = "今日の新規",
                    value = "+%,d".format(stats.newToday),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "今週の新規",
                    value = "+%,d".format(stats.newThisWeek),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "今月の新規",
                    value = "+%,d".format(stats.newThisMonth),
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailRow("累計訪問回数", "%,d 回".format(stats.totalVisits))
                DetailRow("最も通ったマス", "%,d 回".format(stats.maxVisitCount))
                DetailRow("生の測位ログ", "%,d 点".format(stats.trackPointCount))
                DetailRow("位置情報つき写真", "%,d 枚".format(stats.photoPinCount))
                stats.firstRecordedAt?.let { firstAt ->
                    val formatted = SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).format(Date(firstAt))
                    DetailRow("記録開始日", formatted)
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

internal fun formatArea(areaKm2: Double): String =
    if (areaKm2 < 0.1) {
        "%,d m²".format((areaKm2 * 1_000_000.0).toInt())
    } else {
        "%.2f km²".format(areaKm2)
    }
