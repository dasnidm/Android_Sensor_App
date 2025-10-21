# 워치 센서 로깅 앱 데이터 누락 분석 보고서

## 📊 요약

### 심각도: **높음** ⚠️
- **평균 데이터 누락률: 51.53%**
- **최대 누락률: 84.21% (배영 set4)**
- **총 52개의 큰 시간 간격 (100ms 이상) 발견**

### 영법별 누락 패턴
| 영법 | 평균 누락률 | 특징 |
|------|-----------|------|
| **배영 (Backstroke)** | **77.32%** | 가장 심각한 데이터 누락 |
| **자유형 (Freestyle)** | **71.37%** | 두 번째로 심각 |
| **접영 (Butterfly)** | **49.36%** | 중간 수준 |
| **평영 (Breaststroke)** | **8.33%** | 비교적 양호 ✅ |

## 🔍 주요 발견 사항

### 1. 대규모 데이터 누락 간격
분석 결과, 각 파일에서 수 초에서 수십 초 단위의 큰 데이터 누락 간격이 발견되었습니다:

**가장 큰 간격들:**
- `bk1.csv (set2)`: **41,130ms (41초)** - 565번째 레코드에서
- `bk4.csv`: **42,442ms (42초)** - 474번째 레코드에서
- `fr3.csv`: **34,809ms (34초)** - 415번째 레코드에서
- `fr2.csv`: **23,991ms (24초)** - 456번째 레코드에서

### 2. 영법별 차이
**평영(Breaststroke)은 왜 상대적으로 괜찮을까?**
- 평영: 평균 누락률 8.33% ✅
- 배영: 평균 누락률 77.32% ❌

가능한 이유:
1. **측정 시간이 더 길다** - 평영이 46-52초로 다른 영법보다 조금 더 긴 시간 측정
2. **워치 포지션** - 평영 시 워치의 위치와 움직임이 센서 작동에 유리할 수 있음
3. **운동 패턴** - 평영의 비교적 규칙적인 움직임이 영향을 줄 수 있음

### 3. 시간에 따른 패턴
데이터 누락은 측정 중간에 집중적으로 발생하며, 주로 **한두 번의 큰 간격**으로 나타남:
- 대부분 파일에서 **1-6개의 큰 간격** 발견
- 각 간격이 수 초에서 수십 초 단위

## 🔎 근본 원인 분석

### 현재 코드의 문제점

#### 1. **Wake Lock 미적용** ⚠️ 중요!
```kotlin
// AndroidManifest.xml에는 권한이 있지만
<uses-permission android:name="android.permission.WAKE_LOCK" />

// SensorService.kt에서 실제로 사용하지 않음
// ❌ WakeLock 획득 코드 없음
```

**영향:** 화면이 꺼지거나 워치가 저전력 모드에 들어가면 CPU가 절전 모드로 전환되어 센서 샘플링이 중단될 수 있습니다.

#### 2. **배터리 최적화 미대응**
앱이 배터리 최적화 제외 목록에 추가되지 않았을 가능성:
- Wear OS는 적극적으로 배터리를 절약하려 함
- 백그라운드에서 실행 중인 앱의 센서 접근을 제한할 수 있음

#### 3. **버퍼 크기 제한**
```kotlin
private val csvChannel = Channel<String>(2048)
```
- 채널 용량: 2048개
- 센서 샘플링 속도: ~100Hz (10ms 간격)
- 버퍼가 가득 차면 데이터 손실 발생

```kotlin
val result = csvChannel.trySend(csvLine)
if (!result.isSuccess) {
    Log.w(TAG, "Failed to send data to channel, buffer may be full.")
}
```

**버퍼 오버플로우 시나리오:**
1. I/O 작업이 느려짐 (파일 쓰기 지연)
2. 채널이 가득 참
3. `trySend()`가 실패하고 데이터 버림
4. 로그만 남기고 데이터는 영구 손실

#### 4. **센서 동기화 이슈**
```kotlin
Sensor.TYPE_ACCELEROMETER -> {
    System.arraycopy(event.values, 0, accelData, 0, 3)
    // 가속도계를 트리거로 사용하고 최신 자이로 데이터와 결합
    val csvLine = "$timestamp,${accelData[0]},${accelData[1]},${accelData[2]},${gyroData[0]},${gyroData[1]},${gyroData[2]}\n"
}
```

- 가속도계 이벤트만 기록
- 자이로스코프는 최신 값만 사용
- 두 센서의 샘플링 속도가 다를 수 있음

## 💡 해결 방안

### 즉각적 조치 (Critical)

#### 1. Wake Lock 적용 ✅
```kotlin
class SensorService : LifecycleService(), SensorEventListener {
    private var wakeLock: PowerManager.WakeLock? = null
    
    override fun onCreate() {
        super.onCreate()
        _isServiceRunning.value = true
        
        // Wake Lock 획득
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SensorService::WakeLock"
        ).apply {
            acquire()
        }
        
        createNotificationChannel()
        setupSensors()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
        // ... 기존 코드
    }
}
```

#### 2. 배터리 최적화 제외 요청
```kotlin
// MainActivity에서
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
    val intent = Intent()
    val packageName = packageName
    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
    if (!pm.isIgnoringBatteryOptimizations(packageName)) {
        intent.action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
        intent.data = Uri.parse("package:$packageName")
        startActivity(intent)
    }
}
```

#### 3. 버퍼 크기 증가 및 백프레셔 처리
```kotlin
// 버퍼 크기를 10배 증가
private val csvChannel = Channel<String>(20480)

// 또는 무제한 버퍼 사용 (메모리 주의)
private val csvChannel = Channel<String>(Channel.UNLIMITED)

// 백프레셔 처리 개선
override fun onSensorChanged(event: SensorEvent?) {
    // ... 기존 코드 ...
    
    val result = csvChannel.trySend(csvLine)
    if (!result.isSuccess) {
        Log.e(TAG, "Channel buffer full! Data loss occurring.")
        // 통계 수집
        _droppedSamples.incrementAndGet()
    }
}
```

#### 4. Notification 우선순위 상향
```kotlin
val notification = NotificationCompat.Builder(this, CHANNEL_ID)
    .setContentTitle("Sensor Logger")
    .setContentText("Recording sensor data...")
    .setSmallIcon(R.mipmap.ic_launcher)
    .setPriority(NotificationCompat.PRIORITY_MAX) // 추가
    .setOngoing(true) // 추가 - 사용자가 스와이프로 제거 불가
    .build()
```

### 중기 개선 사항

#### 5. 센서 샘플링 속도 조정
```kotlin
// SENSOR_DELAY_FASTEST 대신 명시적 샘플링 레이트 사용
private fun startListening() {
    // 50Hz (20ms 간격) - 수영 동작 분석에 충분
    val samplingPeriodUs = 20_000 // 20ms in microseconds
    
    accelSensor?.also { accel ->
        sensorManager.registerListener(this, accel, samplingPeriodUs)
    }
    gyroSensor?.also { gyro ->
        sensorManager.registerListener(this, gyro, samplingPeriodUs)
    }
}
```

#### 6. 배치 쓰기 주기 조정
```kotlin
private fun startDataProcessing() {
    serviceScope.launch {
        val batch = mutableListOf<String>()
        var totalLinesProcessed = 0
        var lastFlushTime = System.currentTimeMillis()
        
        try {
            for (line in csvChannel) {
                batch.add(line)
                totalLinesProcessed++
                
                val currentTime = System.currentTimeMillis()
                val timeSinceFlush = currentTime - lastFlushTime
                
                // 100개 또는 1초마다 flush
                if (batch.size >= 100 || timeSinceFlush >= 1000) {
                    try {
                        fileWriter?.append(batch.joinToString(""))
                        fileWriter?.flush() // 명시적 flush 추가
                        lastFlushTime = currentTime
                        Log.d(TAG, "Wrote batch of ${batch.size} lines (total: $totalLinesProcessed)")
                        batch.clear()
                    } catch (e: IOException) {
                        Log.e(TAG, "Error writing batch to file", e)
                    }
                }
            }
        } finally {
            // ... 기존 코드
        }
    }
}
```

#### 7. 센서 이벤트 타임스탬프 모니터링 추가
```kotlin
private var lastSensorEventTime = 0L
private var maxGapDetected = 0L

override fun onSensorChanged(event: SensorEvent?) {
    if (event == null) return

    when (event.sensor.type) {
        Sensor.TYPE_ACCELEROMETER -> {
            val currentTime = event.timestamp
            if (lastSensorEventTime > 0) {
                val gap = (currentTime - lastSensorEventTime) / 1_000_000 // ms
                if (gap > maxGapDetected) {
                    maxGapDetected = gap
                    if (gap > 100) {
                        Log.w(TAG, "Large sensor gap detected: ${gap}ms")
                    }
                }
            }
            lastSensorEventTime = currentTime
            
            // ... 기존 코드
        }
    }
}
```

## 📈 예상 효과

### Wake Lock 적용 후:
- **예상 개선: 누락률 50% → 5% 이하**
- 가장 큰 영향을 줄 것으로 예상

### 배터리 최적화 제외 후:
- **예상 개선: 추가 10-20% 개선**
- Wake Lock과 함께 사용 시 시너지 효과

### 버퍼 크기 증가:
- **예상 개선: 버퍼 오버플로우 방지**
- 일시적인 I/O 지연 대응

## 🎯 권장 구현 우선순위

1. **Wake Lock 적용** ⭐⭐⭐⭐⭐ (최우선)
2. **배터리 최적화 제외** ⭐⭐⭐⭐
3. **버퍼 크기 증가** ⭐⭐⭐⭐
4. **Notification 우선순위 상향** ⭐⭐⭐
5. **센서 샘플링 속도 명시적 설정** ⭐⭐⭐
6. **배치 쓰기 주기 조정** ⭐⭐
7. **타임스탬프 모니터링** ⭐

## 🧪 테스트 계획

1. **Wake Lock 적용 후 1세트 측정**
   - 각 영법별 1회씩 측정
   - 누락률 비교

2. **전체 개선 사항 적용 후 4세트 측정**
   - 이전 데이터와 동일한 조건으로 측정
   - 개선 정도 정량화

3. **장시간 안정성 테스트**
   - 5분 이상 연속 측정
   - 메모리 누수 및 성능 저하 확인

## 📝 결론

현재 앱의 가장 큰 문제는 **Wake Lock 미적용**입니다. Wear OS의 공격적인 전력 관리로 인해 화면이 꺼지거나 손목을 내리면 CPU가 절전 모드에 들어가 센서 샘플링이 중단됩니다. 특히 배영과 자유형에서 누락률이 높은 것은 이러한 영법 수행 시 워치 화면이 아래를 향하거나 물에 잠겨 화면이 꺼지기 쉽기 때문으로 추정됩니다.

Wake Lock과 배터리 최적화 제외를 적용하면 누락률을 **5% 이하**로 낮출 수 있을 것으로 예상됩니다.
