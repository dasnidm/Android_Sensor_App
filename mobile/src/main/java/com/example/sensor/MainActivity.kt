package com.example.sensor

import android.Manifest
// import android.content.BroadcastReceiver // Removed unused imports
// import android.content.Context
import android.content.Intent
// import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
// import androidx.localbroadcastmanager.content.LocalBroadcastManager // Removed deprecated import
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.sensor.ui.theme.SensorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SensorTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PhoneAppUi()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneAppUi(viewModel: MainViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted: Boolean ->
            if (isGranted) {
                viewModel.refreshFileList()
            }
        }
    )

    // Listen for file received events using EventBus
    LaunchedEffect(Unit) {
        FileReceivedEventBus.fileReceivedEvents.collect { fileName ->
            android.util.Log.d("MainActivity", "File received event: $fileName")
            viewModel.refreshFileList()
        }
    }

    LaunchedEffect(Unit) {
        val permissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        
        val hasAllPermissions = permissions.all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
        
        if (hasAllPermissions) {
            viewModel.refreshFileList()
        } else {
            // For simplicity, just request the first permission
            permissionLauncher.launch(permissions[0])
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Column {
                        Text("Sensor Data Files")
                        if (uiState.connectedWatches.isNotEmpty()) {
                            Text(
                                "Connected: ${uiState.connectedWatches.size} watch(es)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { 
                        viewModel.refreshFileList()
                        viewModel.checkConnectedWatches()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { paddingValues ->
        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (uiState.files.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No CSV files found in Downloads.")
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Connected Watches:", style = MaterialTheme.typography.titleMedium)
                    if (uiState.connectedWatches.isEmpty()) {
                        Text("No watches connected", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        uiState.connectedWatches.forEach { watch ->
                            Text(watch, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 8.dp)
            ) {
                items(uiState.files) { file ->
                    Card(modifier = Modifier.padding(vertical = 4.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, style = MaterialTheme.typography.titleMedium)
                                Text("${file.size / 1024} KB", style = MaterialTheme.typography.bodySmall)
                            }
                            Button(onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_STREAM, file.uri)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share CSV"))
                            }) {
                                Text("Share")
                            }
                        }
                    }
                }
            }
        }
    }
}
