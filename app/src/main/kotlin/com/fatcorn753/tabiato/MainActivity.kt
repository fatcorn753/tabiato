package com.fatcorn753.tabiato

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.fatcorn753.tabiato.map.MapScreen
import com.fatcorn753.tabiato.track.PermissionStep
import com.fatcorn753.tabiato.track.TrackingService
import com.fatcorn753.tabiato.track.rememberLocationPermissionState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    AppRoot((application as TabiatoApp))
                }
            }
        }
    }
}

@Composable
private fun AppRoot(app: TabiatoApp) {
    val context = LocalContext.current
    val permissions = rememberLocationPermissionState()
    val isTracking by TrackingService.isRunning.collectAsStateWithLifecycle()

    // 位置情報さえ許可されていれば地図は見せる。
    // 「常に許可」や通知が未設定でも、地図と過去の足跡は見られたほうがよい。
    if (permissions.step == PermissionStep.NeedForeground) {
        PermissionGate(
            message = stringResource(R.string.permission_location_rationale),
            actionLabel = stringResource(R.string.permission_grant),
            onAction = permissions::request,
        )
        return
    }

    MapScreen(
        repository = app.repository,
        hasLocationPermission = true,
        isTracking = isTracking,
        onToggleTracking = {
            if (isTracking) TrackingService.stop(context) else TrackingService.start(context)
        },
    )
}

@Composable
private fun PermissionGate(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.permission_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        Button(onClick = onAction, modifier = Modifier.padding(top = 24.dp)) {
            Text(actionLabel)
        }
        if (secondaryLabel != null && onSecondary != null) {
            TextButton(onClick = onSecondary) { Text(secondaryLabel) }
        }
    }
}
