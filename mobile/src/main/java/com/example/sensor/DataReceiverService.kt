package com.example.sensor

import android.content.ContentValues
import android.content.Intent
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
// import androidx.localbroadcastmanager.content.LocalBroadcastManager // Removed deprecated import
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.DataInputStream

class DataReceiverService : WearableListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        super.onChannelOpened(channel)
        Log.d(TAG, "Channel opened from node: ${channel.nodeId}, path: ${channel.path}")

        if (channel.path == FILE_TRANSFER_PATH) {
            Log.d(TAG, "Starting file reception for path: $FILE_TRANSFER_PATH")
            serviceScope.launch {
                receiveFile(channel)
            }
        } else {
            Log.w(TAG, "Channel opened with unexpected path: ${channel.path}, expected: $FILE_TRANSFER_PATH")
        }
    }

    private suspend fun receiveFile(channel: ChannelClient.Channel) {
        var dataInputStream: DataInputStream? = null
        var outputStream: java.io.OutputStream? = null

        try {
            Log.d(TAG, "Getting input stream for channel: nodeId=${channel.nodeId}, path=${channel.path}")
            val channelClient = try {
                Wearable.getChannelClient(this)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get ChannelClient", e)
                throw Exception("Wearable API not available: ${e.message}")
            }
            
            val channelInputStream = channelClient.getInputStream(channel).await()
            Log.d(TAG, "Input stream obtained successfully")
            dataInputStream = DataInputStream(channelInputStream)

            Log.d(TAG, "Reading filename from stream...")
            val fileName = dataInputStream.readUTF()
            Log.d(TAG, "Receiving file: $fileName")

            val resolver = applicationContext.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }

            Log.d(TAG, "Creating MediaStore record for file: $fileName")
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            if (uri == null) {
                throw Exception("Failed to create new MediaStore record.")
            }
            Log.d(TAG, "MediaStore record created: $uri")

            Log.d(TAG, "Opening output stream for URI: $uri")
            outputStream = resolver.openOutputStream(uri)
            if (outputStream == null) {
                throw Exception("Failed to open output stream for $uri")
            }
            Log.d(TAG, "Output stream opened successfully")

            Log.d(TAG, "Starting file copy...")
            dataInputStream.copyTo(outputStream)
            Log.d(TAG, "File received successfully: $uri")

            Handler(Looper.getMainLooper()).post {
                Toast.makeText(applicationContext, "Received $fileName", Toast.LENGTH_LONG).show()
                
                // Use EventBus to notify MainActivity to refresh file list
                Log.d(TAG, "File reception complete. Notifying UI to refresh.")
                serviceScope.launch {
                    FileReceivedEventBus.emitFileReceived(fileName)
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error receiving file", e)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(applicationContext, "Error receiving file: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } finally {
            try {
                outputStream?.close()
                dataInputStream?.close()
                try {
                    Wearable.getChannelClient(this).close(channel)
                } catch (e: Exception) {
                    Log.e(TAG, "Error closing channel", e)
                }
                Log.d(TAG, "Channel and streams closed successfully")
            } catch (e: Exception) {
                Log.e(TAG, "Error closing streams", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "DataReceiverService"
        private const val FILE_TRANSFER_PATH = "/file-transfer"
    }
}