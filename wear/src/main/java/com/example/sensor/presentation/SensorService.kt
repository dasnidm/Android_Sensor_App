package com.example.sensor.presentation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.example.sensor.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.BufferedWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SensorService : LifecycleService(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelSensor: Sensor? = null
    private var gyroSensor: Sensor? = null

    private val accelData = FloatArray(3)
    private val gyroData = FloatArray(3)

    private var fileWriter: BufferedWriter? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val csvChannel = Channel<String>(2048)

    override fun onCreate() {
        super.onCreate()
        _isServiceRunning.value = true
        createNotificationChannel()
        setupSensors()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Sensor Logger")
            .setContentText("Recording sensor data...")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        setupFile()
        startDataProcessing()
        startListening()

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        stopListening()
        // Closing the channel will gracefully end the processing coroutine loop
        csvChannel.close()
        // Cancelling the scope ensures all coroutines are stopped
        serviceScope.cancel()
        _isServiceRunning.value = false
    }

    private fun startDataProcessing() {
        serviceScope.launch {
            val batch = mutableListOf<String>()
            var totalLinesProcessed = 0
            try {
                for (line in csvChannel) {
                    batch.add(line)
                    totalLinesProcessed++
                    if (batch.size >= 100) {
                        try {
                            // Sort the batch by timestamp before writing
                            batch.sortBy { it.substringBefore(',').toLong() }
                            fileWriter?.apply {
                                write(batch.joinToString(""))
                                flush()
                            }
                            Log.d(TAG, "Wrote batch of ${batch.size} lines to file (total: $totalLinesProcessed)")
                            batch.clear()
                        } catch (e: IOException) {
                            Log.e(TAG, "Error writing batch to file", e)
                        }
                    }
                }
            } finally {
                // This block will always be executed when the loop terminates or is cancelled.
                // Write any remaining lines before closing.
                if (batch.isNotEmpty()) {
                    try {
                        // Sort the final batch by timestamp before writing
                        batch.sortBy { it.substringBefore(',').toLong() }
                        fileWriter?.apply {
                            write(batch.joinToString(""))
                            flush()
                        }
                        Log.d(TAG, "Wrote final batch of ${batch.size} lines to file")
                    } catch (e: IOException) {
                        Log.e(TAG, "Error writing final batch to file", e)
                    }
                }
                Log.d(TAG, "Total lines processed: $totalLinesProcessed")
                closeFile()
            }
        }
    }

    private fun setupSensors() {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    }

    private fun setupFile() {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "sensor_data_$timestamp.csv"
        val directory = getExternalFilesDir(null)
        Log.d(TAG, "File directory: ${directory?.absolutePath}")
        val file = File(directory, fileName)

        try {
            // Use a buffered writer over a FileOutputStream to reduce risk of data loss
            val fos = FileOutputStream(file, false)
            fileWriter = BufferedWriter(OutputStreamWriter(fos))
            fileWriter?.apply {
                write("timestamp_ns,acc_x,acc_y,acc_z,gyro_x,gyro_y,gyro_z\n")
                flush()
            }
            Log.d(TAG, "File created successfully: ${file.absolutePath}")
        } catch (e: IOException) {
            Log.e(TAG, "Error setting up file writer", e)
        }
    }

    private fun closeFile() {
        try {
            fileWriter?.flush()
            fileWriter?.close()
            Log.i(TAG, "File writer closed successfully.")
        } catch (e: IOException) {
            Log.e(TAG, "Error closing file writer", e)
        }
    }

    private fun startListening() {
        accelSensor?.also { accel ->
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_FASTEST)
        }
        gyroSensor?.also { gyro ->
            sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    private fun stopListening() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                System.arraycopy(event.values, 0, gyroData, 0, 3)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelData, 0, 3)

                // Accel is the trigger, combine with the latest gyro data and send
                val timestamp = event.timestamp // Use high-precision event timestamp (nanoseconds)
                val csvLine = "$timestamp,${accelData[0]},${accelData[1]},${accelData[2]},${gyroData[0]},${gyroData[1]},${gyroData[2]}\n"
                
                val result = csvChannel.trySend(csvLine)
                if (!result.isSuccess) {
                    Log.w(TAG, "Failed to send data to channel, buffer may be full.")
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Can be ignored for this use case
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    companion object {
        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning = _isServiceRunning.asStateFlow()

        private const val TAG = "SensorService"
        private const val CHANNEL_ID = "SensorServiceChannel"
        private const val CHANNEL_NAME = "Sensor Service"
        private const val NOTIFICATION_ID = 1
    }
}
