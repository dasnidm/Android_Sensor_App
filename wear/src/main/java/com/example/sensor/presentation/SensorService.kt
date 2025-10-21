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
import android.os.PowerManager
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
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class SensorService : LifecycleService(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelSensor: Sensor? = null
    private var gyroSensor: Sensor? = null

    private val accelData = FloatArray(3)
    private val gyroData = FloatArray(3)

    private var fileWriter: FileWriter? = null
    private var bufferedWriter: BufferedWriter? = null
    
    // Wake Lock for preventing CPU sleep
    private var wakeLock: PowerManager.WakeLock? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Increased buffer size to prevent overflow
    private val csvChannel = Channel<String>(20480)
    
    // Statistics
    private val droppedSamples = AtomicInteger(0)
    private var lastSensorEventTime = 0L
    private var maxGapDetected = 0L

    override fun onCreate() {
        super.onCreate()
        _isServiceRunning.value = true
        
        // Acquire Wake Lock to prevent CPU from sleeping
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SensorService::WakeLock"
        ).apply {
            // Set timeout as safety measure (10 minutes max)
            // This prevents battery drain if service doesn't stop properly
            acquire(10 * 60 * 1000L)
            Log.d(TAG, "Wake Lock acquired with 10 min timeout")
        }
        
        createNotificationChannel()
        setupSensors()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Sensor Logger")
            .setContentText("Recording sensor data...")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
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
        
        // Release Wake Lock
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
                Log.d(TAG, "Wake Lock released")
            }
        }
        
        stopListening()
        // Closing the channel will gracefully end the processing coroutine loop
        csvChannel.close()
        // Cancelling the scope ensures all coroutines are stopped
        serviceScope.cancel()
        
        // Log statistics
        Log.i(TAG, "Service stopped. Dropped samples: ${droppedSamples.get()}, Max gap detected: ${maxGapDetected}ms")
        
        _isServiceRunning.value = false
    }

    private fun startDataProcessing() {
        serviceScope.launch {
            val batch = mutableListOf<String>()
            var totalLinesProcessed = 0
            var lastFlushTime = System.currentTimeMillis()
            var consecutiveErrors = 0
            
            try {
                for (line in csvChannel) {
                    batch.add(line)
                    totalLinesProcessed++
                    
                    val currentTime = System.currentTimeMillis()
                    val timeSinceFlush = currentTime - lastFlushTime
                    
                    // Write batch if: 100 lines accumulated OR 1 second passed
                    if (batch.size >= 100 || timeSinceFlush >= 1000) {
                        try {
                            // Use BufferedWriter for better performance
                            bufferedWriter?.apply {
                                batch.forEach { append(it) }
                                flush() // Explicit flush to ensure data is written
                            }
                            lastFlushTime = currentTime
                            consecutiveErrors = 0 // Reset error counter on success
                            Log.d(TAG, "Wrote batch of ${batch.size} lines to file (total: $totalLinesProcessed)")
                            batch.clear()
                        } catch (e: IOException) {
                            consecutiveErrors++
                            Log.e(TAG, "Error writing batch to file (consecutive errors: $consecutiveErrors)", e)
                            
                            // If too many consecutive errors, data might be corrupted
                            if (consecutiveErrors >= 5) {
                                Log.e(TAG, "CRITICAL: Too many consecutive I/O errors. Storage may be full or corrupted.")
                                // Clear batch anyway to prevent memory buildup
                                // Data is lost but prevents OOM
                                batch.clear()
                            } else {
                                batch.clear() // Clear to prevent memory buildup
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Unexpected error writing batch to file", e)
                            batch.clear()
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Normal cancellation during service shutdown - not an error
                Log.d(TAG, "Data processing loop cancelled (normal service shutdown)")
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error in data processing loop", e)
            } finally {
                // This block will always be executed when the loop terminates or is cancelled.
                // Write any remaining lines before closing.
                if (batch.isNotEmpty()) {
                    try {
                        bufferedWriter?.apply {
                            batch.forEach { append(it) }
                            flush()
                        }
                        Log.d(TAG, "Wrote final batch of ${batch.size} lines to file")
                    } catch (e: IOException) {
                        Log.e(TAG, "Error writing final batch to file", e)
                    } catch (e: Exception) {
                        Log.e(TAG, "Unexpected error writing final batch", e)
                    }
                }
                Log.i(TAG, "Total lines processed: $totalLinesProcessed")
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
        
        if (directory == null) {
            Log.e(TAG, "Cannot access external files directory!")
            stopSelf()
            return
        }
        
        val file = File(directory, fileName)

        try {
            fileWriter = FileWriter(file)
            // Use BufferedWriter for better I/O performance
            bufferedWriter = BufferedWriter(fileWriter, 8192 * 4) // 32KB buffer
            bufferedWriter?.append("timestamp_ns,acc_x,acc_y,acc_z,gyro_x,gyro_y,gyro_z\n")
            Log.d(TAG, "File created successfully: ${file.absolutePath}")
        } catch (e: IOException) {
            Log.e(TAG, "Error setting up file writer", e)
            stopSelf() // Stop service if file cannot be created
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error setting up file writer", e)
            stopSelf()
        }
    }

    private fun closeFile() {
        try {
            bufferedWriter?.flush()
            bufferedWriter?.close()
            fileWriter?.close()
            Log.i(TAG, "File writer closed successfully.")
        } catch (e: IOException) {
            Log.e(TAG, "Error closing file writer", e)
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error closing file writer", e)
        } finally {
            bufferedWriter = null
            fileWriter = null
        }
    }

    private fun startListening() {
        // Use explicit 100Hz sampling rate (10ms interval)
        // This matches the original sampling rate and is optimal for swimming motion analysis
        // 100Hz allows accurate capture of movements up to 50Hz (Nyquist theorem)
        val samplingPeriodUs = 10_000 // 10ms in microseconds = 100Hz
        
        // Check if sensors are available
        if (accelSensor == null || gyroSensor == null) {
            Log.e(TAG, "Required sensors not available! Accel: ${accelSensor != null}, Gyro: ${gyroSensor != null}")
            stopSelf() // Stop service if sensors not available
            return
        }
        
        accelSensor?.also { accel ->
            sensorManager.registerListener(this, accel, samplingPeriodUs)
            Log.d(TAG, "Accelerometer registered at 100Hz (${samplingPeriodUs}us period)")
        }
        gyroSensor?.also { gyro ->
            sensorManager.registerListener(this, gyro, samplingPeriodUs)
            Log.d(TAG, "Gyroscope registered at 100Hz (${samplingPeriodUs}us period)")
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

                // Monitor sensor event gaps
                val currentTime = event.timestamp
                if (lastSensorEventTime > 0) {
                    val gap = (currentTime - lastSensorEventTime) / 1_000_000 // Convert to ms
                    if (gap > maxGapDetected) {
                        maxGapDetected = gap
                        if (gap > 100) {
                            Log.w(TAG, "Large sensor gap detected: ${gap}ms at timestamp ${currentTime}")
                        }
                    }
                }
                lastSensorEventTime = currentTime

                // Accel is the trigger, combine with the latest gyro data and send
                val timestamp = event.timestamp // Use high-precision event timestamp (nanoseconds)
                val csvLine = "$timestamp,${accelData[0]},${accelData[1]},${accelData[2]},${gyroData[0]},${gyroData[1]},${gyroData[2]}\n"
                
                // Send current sample
                val result = csvChannel.trySend(csvLine)
                if (!result.isSuccess) {
                    val dropped = droppedSamples.incrementAndGet()
                    
                    if (dropped % 100 == 0) {
                        Log.e(TAG, "Channel buffer full! Total dropped samples: $dropped")
                    }
                    // CRITICAL: Log detailed information for debugging
                    if (dropped == 1 || dropped % 1000 == 0) {
                        Log.e(TAG, "First/Major data loss event. Channel capacity may be insufficient.")
                        Log.e(TAG, "Consider: 1) Reducing sampling rate, 2) Increasing buffer size, 3) Optimizing I/O")
                    }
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
