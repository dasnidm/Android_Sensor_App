package com.example.sensor

import android.app.Application
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class CsvFile(val uri: Uri, val name: String, val size: Long)

data class MainUiState(
    val files: List<CsvFile> = emptyList(),
    val isLoading: Boolean = true,
    val connectedWatches: List<String> = emptyList()
)

class MainViewModel(application: Application) : AndroidViewModel(application), NodeClient.OnNodeListChangedListener {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState = _uiState.asStateFlow()

    private val nodeClient by lazy {
        try {
            Wearable.getNodeClient(application)
        } catch (e: Exception) {
            Log.e("MainViewModel", "Failed to initialize Wearable NodeClient", e)
            null
        }
    }

    init {
        refreshFileList()
        // Only check connected watches if Wearable API is available
        if (nodeClient != null) {
            nodeClient?.addListener(this)
            checkConnectedWatches()
        } else {
            _uiState.value = _uiState.value.copy(connectedWatches = listOf("Wearable API not available"))
        }
    }

    override fun onCleared() {
        super.onCleared()
        nodeClient?.removeListener(this)
    }

    override fun onConnectedNodes(nodes: List<Node>) {
        Log.d("MainViewModel", "Connected nodes list changed, refreshing...")
        checkConnectedWatches()
    }

    fun checkConnectedWatches() {
        if (nodeClient == null) {
            _uiState.value = _uiState.value.copy(connectedWatches = listOf("Wearable API not available"))
            return
        }

        viewModelScope.launch {
            try {
                val connectedNodes = nodeClient!!.connectedNodes.await()
                val watchNames = connectedNodes.map { "${it.displayName} (${it.id})" }
                Log.d("MainViewModel", "Connected watches: $watchNames")
                _uiState.value = _uiState.value.copy(connectedWatches = watchNames)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error checking connected watches", e)
                _uiState.value = _uiState.value.copy(connectedWatches = listOf("Error: ${e.message}"))
            }
        }
    }

    fun refreshFileList() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true)

            val fileList = mutableListOf<CsvFile>()
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE
            )
            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ?"
            val selectionArgs = arrayOf("text/csv")

            val contentResolver = getApplication<Application>().contentResolver
            Log.d("MainViewModel", "Querying MediaStore for CSV files...")
            contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)

                Log.d("MainViewModel", "Found ${cursor.count} CSV files")
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn)
                    val size = cursor.getLong(sizeColumn)
                    val contentUri: Uri = ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, id
                    )
                    fileList.add(CsvFile(contentUri, name, size))
                    Log.d("MainViewModel", "Added file: $name (${size} bytes)")
                }
            }
            Log.d("MainViewModel", "Total files found: ${fileList.size}")
            _uiState.value = MainUiState(files = fileList, isLoading = false, connectedWatches = _uiState.value.connectedWatches)
        }
    }
}
