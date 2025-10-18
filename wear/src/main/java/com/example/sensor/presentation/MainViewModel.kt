package com.example.sensor.presentation

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.ChannelClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.DataOutputStream
import java.io.File

// UI State data class
data class MainUiState(
    val isRecording: Boolean = false,
    val fileList: List<File> = emptyList(),
    val sendingStatus: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState = _uiState.asStateFlow()

    private val channelClient by lazy { Wearable.getChannelClient(application) }
    private val nodeClient by lazy { Wearable.getNodeClient(application) }

    init {
        var previousRunning = false
        SensorService.isServiceRunning.onEach { isRunning ->
            // When the service stops (previously running -> now stopped), refresh and auto-send latest file
            if (!isRunning && previousRunning) {
                refreshFileList()
                // Auto-send the newest file if available and not currently sending
                val newest = _uiState.value.fileList.firstOrNull()
                if (newest != null && _uiState.value.sendingStatus == null) {
                    sendFile(newest)
                }
            }
            previousRunning = isRunning
            _uiState.value = _uiState.value.copy(isRecording = isRunning)
        }.launchIn(viewModelScope)

        refreshFileList()
    }

    fun refreshFileList() {
        val directory = getApplication<Application>().getExternalFilesDir(null)
        Log.d(TAG, "Refreshing file list from directory: ${directory?.absolutePath}")
        val files = directory?.listFiles { _, name -> name.endsWith(".csv") } ?: emptyArray()
        Log.d(TAG, "Found ${files.size} CSV files: ${files.map { "${it.name} (${it.length()} bytes)" }}")
        _uiState.value = _uiState.value.copy(fileList = files.sortedByDescending { it.lastModified() })
    }

    fun sendFile(file: File) {
        viewModelScope.launch {
            var channel: ChannelClient.Channel? = null
            try {
                val connectedNodes = nodeClient.connectedNodes.await()
                Log.d(TAG, "Connected nodes: ${connectedNodes.map { "${it.displayName} (${it.id})" }}")

                // Log all connected nodes for debugging
                connectedNodes.forEach { node ->
                    Log.d(TAG, "Connected node: displayName='${node.displayName}', id='${node.id}', isNearby=${node.isNearby}")
                }

                // Avoid sending to the local node (watch itself)
                val localNode = try {
                    nodeClient.localNode.await()
                } catch (e: Exception) {
                    Log.w(TAG, "Could not get local node: ${e.message}")
                    null
                }

                // Prefer a nearby node (likely the phone) and ensure it's not the local node
                val mobileNode = connectedNodes
                    .filter { it.id != localNode?.id }
                    .sortedWith(compareByDescending<com.google.android.gms.wearable.Node> { it.isNearby }.thenBy { it.displayName })
                    .firstOrNull()
                    ?: run {
                        _uiState.value = _uiState.value.copy(sendingStatus = "Error: No phone connected")
                        Log.w(TAG, "No connected node found (after filtering local node).")
                        return@launch
                    }

                _uiState.value = _uiState.value.copy(sendingStatus = "Sending ${file.name}...")
                Log.d(TAG, "Attempting to send file: ${file.name} (${file.length()} bytes) to ${mobileNode.displayName} (${mobileNode.id})")

                // Check if file exists and is readable
                if (!file.exists()) {
                    Log.e(TAG, "File does not exist: ${file.absolutePath}")
                    _uiState.value = _uiState.value.copy(sendingStatus = "Error: File not found")
                    return@launch
                }
                
                if (!file.canRead()) {
                    Log.e(TAG, "Cannot read file: ${file.absolutePath}")
                    _uiState.value = _uiState.value.copy(sendingStatus = "Error: Cannot read file")
                    return@launch
                }

                channel = channelClient.openChannel(mobileNode.id, FILE_TRANSFER_PATH).await()
                Log.d(TAG, "Channel opened successfully: nodeId=${channel.nodeId}, path=${channel.path}")

                withContext(Dispatchers.IO) {
                    val channelOutputStream = channelClient.getOutputStream(channel).await()
                    Log.d(TAG, "Channel output stream obtained")
                    channelOutputStream.use { outputStream ->
                        DataOutputStream(outputStream).use { dataOutputStream ->
                            // 1. Send filename
                            dataOutputStream.writeUTF(file.name)
                            Log.d(TAG, "Filename sent: ${file.name}")

                            // 2. Send file content
                            file.inputStream().use { fileInputStream ->
                                val bytesCopied = fileInputStream.copyTo(dataOutputStream)
                                Log.d(TAG, "File content sent: $bytesCopied bytes")
                            }
                        }
                    }
                    Log.d(TAG, "File sent successfully: ${file.name}")
                }
                _uiState.value = _uiState.value.copy(sendingStatus = "Sent: ${file.name}")
            } catch (e: Exception) {
                Log.e(TAG, "Error sending file", e)
                _uiState.value = _uiState.value.copy(sendingStatus = "Error: ${e.message}")
                
                // Try to close the channel if it was opened
                if (channel != null) {
                    try {
                        channelClient.close(channel)
                    } catch (closeException: Exception) {
                        Log.e(TAG, "Error closing channel", closeException)
                    }
                }
            }
        }
    }

    fun clearSendingStatus() {
        _uiState.value = _uiState.value.copy(sendingStatus = null)
    }

    fun startRecording() {
        getApplication<Application>().startService(Intent(getApplication(), SensorService::class.java))
    }

    fun stopRecording() {
        getApplication<Application>().stopService(Intent(getApplication(), SensorService::class.java))
    }

    fun deleteFile(file: File) {
        if (file.exists()) {
            if (file.delete()) {
                refreshFileList()
            }
        }
    }

    companion object {
        private const val TAG = "MainViewModel"
        private const val FILE_TRANSFER_PATH = "/file-transfer"
    }
}
