package com.example.sensor.presentation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.material.*
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import com.example.sensor.R
import com.example.sensor.presentation.theme.SensorTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Request battery optimization exemption for better sensor data collection
        requestBatteryOptimizationExemption()

        setContent {
            SensorApp()
        }
    }
    
    private fun requestBatteryOptimizationExemption() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val packageName = packageName
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    val intent = Intent().apply {
                        action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                        data = Uri.parse("package:$packageName")
                    }
                    // Check if there's an activity that can handle this intent
                    if (intent.resolveActivity(packageManager) != null) {
                        startActivity(intent)
                        Toast.makeText(
                            this, 
                            "Please allow battery optimization exemption for better data collection", 
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        // Wear OS may not support this setting UI
                        Log.d("MainActivity", "Battery optimization settings not available on this device")
                        // Toast 안 띄우거나 다른 메시지
                    }
                } catch (e: Exception) {
                    Log.e("MainActivity", "Failed to request battery optimization exemption", e)
                }
            } else {
                Log.d("MainActivity", "Battery optimization already disabled")
            }
        }
    }
}

@Composable
fun SensorApp(viewModel: MainViewModel = viewModel()) {
    SensorTheme {
        val context = LocalContext.current
        val uiState by viewModel.uiState.collectAsState()
        val listState = rememberScalingLazyListState()

        // Effect to auto-clear the status message
        LaunchedEffect(uiState.sendingStatus) {
            if (uiState.sendingStatus != null) {
                delay(5000)
                viewModel.clearSendingStatus()
            }
        }

        // --- PERMISSION HANDLING ---
        val requiredPermissions = remember {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(
                    Manifest.permission.HIGH_SAMPLING_RATE_SENSORS,
                    Manifest.permission.POST_NOTIFICATIONS
                )
            } else {
                arrayOf(Manifest.permission.HIGH_SAMPLING_RATE_SENSORS)
            }
        }

        val permissionsLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
            onResult = { permissions ->
                if (!permissions.values.all { it }) {
                    Toast.makeText(context, R.string.permission_denied, Toast.LENGTH_LONG).show()
                }
            }
        )

        LaunchedEffect(Unit) {
            val allPermissionsGranted = requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
            if (!allPermissionsGranted) {
                permissionsLauncher.launch(requiredPermissions)
            }
        }
        // --- END OF PERMISSION HANDLING ---

        Scaffold(
            timeText = { TimeText() },
            vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
            positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
        ) {
            ScalingLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Recording controls
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (uiState.isRecording) stringResource(R.string.status_recording) else stringResource(R.string.status_waiting),
                            style = MaterialTheme.typography.body1,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (uiState.isRecording) {
                                    viewModel.stopRecording()
                                } else {
                                    // Check permissions before starting
                                    val allPermissionsGranted = requiredPermissions.all {
                                        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                                    }
                                    if (allPermissionsGranted) {
                                        viewModel.startRecording()
                                    } else {
                                        Toast.makeText(context, "Please grant required permissions", Toast.LENGTH_SHORT).show()
                                        permissionsLauncher.launch(requiredPermissions)
                                    }
                                }
                            },
                            modifier = Modifier.width(120.dp)
                        ) {
                            Text(text = if (uiState.isRecording) stringResource(R.string.button_stop) else stringResource(R.string.button_start))
                        }
                    }
                }

                // Status message
                item {
                    if (uiState.sendingStatus != null) {
                        Text(
                            text = uiState.sendingStatus!!,
                            modifier = Modifier.padding(vertical = 8.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // File list header
                item {
                    ListHeader {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Saved Files")
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = { viewModel.refreshFileList() },
                                modifier = Modifier.size(40.dp)
                            ) { Text("R") }
                        }
                    }
                }

                // File list
                items(uiState.fileList) { file ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = file.name,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Start
                        )
                        Button(
                            onClick = { viewModel.sendFile(file) },
                            modifier = Modifier.size(60.dp)
                        ) {
                            Text("Send")
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Button(
                            onClick = { viewModel.deleteFile(file) },
                            modifier = Modifier.size(60.dp),
                            colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.error)
                        ) {
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun DefaultPreview() {
    SensorTheme {
        // This is a simplified preview and won't fully match the ScalingLazyColumn behavior
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = stringResource(R.string.status_waiting))
            Button(onClick = {}) { Text(text = stringResource(R.string.button_start)) }
            Spacer(Modifier.height(16.dp))
            Text("Saved Files")
            Text("sensor_data_....csv")
        }
    }
}