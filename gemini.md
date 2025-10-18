### Development Todo List (Checklist)

**Step 1: Watch App - Sensor Data Collection & UI**
- [x] `wear` module `build.gradle.kts`: Add Wearable, Compose, and Lifecycle libraries
- [x] `AndroidManifest.xml`: Add sensor (HIGH_SAMPLING_RATE_SENSORS) and foreground service permissions
- [x] `MainActivity.kt`: Configure UI with Start/Stop button and status text (Compose)
- [x] `SensorService.kt`: Create a basic skeleton for the `Service` class to receive sensor data
- [x] Connect UI and Service: Implement service start/stop on button click

**Step 2: Watch App - Background Logging & CSV Storage**
- [x] `SensorService.kt`: Convert to `ForegroundService` for background execution
- [x] `SensorService.kt`: Convert sensor data (timestamp, accel, gyro) to CSV format
- [x] `SensorService.kt`: Create a unique filename (`sensor_data_... .csv`) and add a header on service start
- [x] `SensorService.kt`: Implement logic to write data to the file
- [x] `SensorService.kt`: Unregister listener and safely close file stream on service stop

**Step 3: Data Transfer (Watch -> Phone)**
- [x] `mobile` module `build.gradle.kts`: Add Wearable library
- [x] `mobile` module: Create `DataReceiverService` (`WearableListenerService`) to receive files from the watch
- [x] `wear` app: Display a list of saved CSV files in the UI
- [x] `wear` app: Implement `ChannelClient` logic to initiate file transfer
- [x] `mobile` app: Implement logic in `DataReceiverService` to receive and save the file in the `Downloads` folder

**Step 4: Stabilization**
- [ ] Integration testing and bug fixing