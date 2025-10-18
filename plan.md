갤럭시 워치 7 스탠드얼론 센서 로거 앱 개발 계획서

1. 프로젝트 개요

목표: 갤럭시 워치 7에서 가속도 및 자이로스코프 센서 데이터를 독립적으로(스탠드얼론) CSV 파일에 기록하고, 추후 스마트폰과 연결되었을 때 해당 파일을 전송받을 수 있는 Wear OS 애플리케이션을 개발한다.

핵심 기능:

독립적 데이터 로깅: 스마트폰 연결 없이 워치 단독으로 센서 데이터(가속도, 자이로)를 수집하고 저장합니다.

백그라운드 실행: 앱이 화면에 보이지 않아도 안정적으로 데이터를 기록합니다.

CSV 파일 저장: 수집된 데이터를 표준 CSV 형식의 파일로 워치 내장 저장소에 저장합니다.

파일 전송: 사용자가 원할 때 저장된 CSV 파일을 페어링된 스마트폰으로 전송합니다.

2. 개발 환경 및 주요 기술 스택

OS: Wear OS 4.0 이상 (Android 13 기반)

IDE: Android Studio (최신 버전)

언어: Kotlin (Jetpack Compose 기반 UI)

주요 API 및 라이브러리:

Sensor API (SensorManager): 안드로이드 기본 센서 API를 사용하여 가속도계 및 자이로스코프 데이터에 접근합니다. (android.hardware.SensorManager)

Foreground Service: 백그라운드에서 센서 데이터를 지속적으로 수집하기 위해 사용합니다. OS에 의해 앱이 종료되는 것을 방지합니다.

File I/O API: 워치 내부 저장소에 CSV 파일을 생성하고 데이터를 쓰기 위해 사용합니다. (java.io.File, FileOutputStream)

Wearable Data Layer API (ChannelClient): 워치에서 스마트폰으로 대용량 데이터(파일)를 안정적으로 전송하기 위해 사용합니다.

참고 SDK:

Samsung Health SDK: 배터리 효율적인 데이터 수집 방식이나 추가적인 건강 데이터(심박수 등) 확장 가능성을 탐색하기 위해 검토합니다. 초기 개발 단계에서는 표준 Sensor API를 우선 사용합니다.

3. 애플리케이션 아키텍처

앱은 **워치 앱(Wear Module)**과 스마트폰 앱(Mobile Module) 두 부분으로 구성됩니다.

워치 앱 (핵심 모듈):

UI (Compose for Wear OS):

데이터 기록 시작/중지 버튼

현재 상태 표시 (예: "대기 중", "기록 중", "저장 완료")

저장된 파일 목록 표시 및 전송 버튼

SensorService (ForegroundService):

SensorEventListener를 구현하여 센서 데이터를 수신합니다.

백그라운드에서 동작하며, 수신된 데이터를 CSV 형식으로 변환하고 파일에 기록합니다.

FileTransferManager:

ChannelClient를 사용하여 스마트폰과의 통신 채널을 열고, 선택된 CSV 파일을 전송하는 로직을 담당합니다.

스마트폰 앱 (데이터 수신 모듈):

UI (Jetpack Compose):

워치와의 연결 상태 표시

수신된 파일 목록 표시

수신된 파일을 열거나 공유하는 기능

DataReceiverService (WearableListenerService):

워치로부터 들어오는 파일 전송 요청(Channel)을 수신 대기합니다.

데이터를 스트림으로 받아 스마트폰의 저장소(예: Downloads 폴더)에 파일로 저장합니다.

4. 단계별 개발 로드맵

1단계: 워치 앱 - 센서 데이터 수집 및 UI 구현

목표: 워치 앱의 기본 구조를 만들고, 센서 데이터를 화면에 실시간으로 표시하는 기능을 구현합니다.

세부 작업:

Android Studio에서 Wear OS 모듈이 포함된 신규 프로젝트 생성.

Jetpack Compose for Wear OS를 사용하여 시작/중지 버튼과 센서 데이터(X, Y, Z)를 표시할 Text 컴포저블로 UI 구성.

SensorManager를 초기화하고 가속도, 자이로 센서 리스너 등록.

onSensorChanged 콜백에서 수신한 데이터를 ViewModel 또는 State로 전달하여 UI에 업데이트.

HIGH_SAMPLING_RATE_SENSORS 권한을 요청하고 처리하는 로직 구현.

2단계: 워치 앱 - 백그라운드 로깅 및 CSV 파일 저장

목표: ForegroundService를 이용하여 앱이 백그라운드에 있을 때도 데이터를 CSV 파일로 안정적으로 저장하는 기능을 구현합니다.

세부 작업:

ForegroundService 클래스를 생성하고 SensorEventListener 로직을 서비스로 이전.

'시작' 버튼 클릭 시 서비스를 시작하고, 상태 표시줄에 지속적인 알림을 표시.

onSensorChanged에서 받은 데이터(타임스탬프, 센서 값)를 콤마(,)로 구분된 문자열로 변환.

서비스 시작 시 sensor_data_YYYYMMDD_HHMMSS.csv와 같은 고유한 파일명을 생성하고, 헤더(timestamp,acc_x,acc_y,acc_z,gyro_x,gyro_y,gyro_z)를 기록.

데이터를 버퍼에 쌓아두었다가 주기적으로 파일에 쓰는 방식(Batch-write)으로 I/O 효율성 증대.

'중지' 버튼 클릭 시 서비스 종료, 센서 리스너 해제, 파일 스트림을 안전하게 닫기.

3단계: 데이터 전송 - 워치와 스마트폰 연동

목표: 워치에 저장된 CSV 파일을 스마트폰으로 전송하는 기능을 구현합니다.

세부 작업:

프로젝트에 'Mobile' 모듈 추가.

(스마트폰 앱) WearableListenerService를 구현하여 onChannelOpened 콜백에서 데이터 수신 및 파일 저장 로직 작성.

(워치 앱) 저장된 파일 목록을 UI에 표시.

'전송' 버튼 클릭 시 NodeClient로 연결된 스마트폰 노드(Node)를 확인.

ChannelClient를 사용하여 스마트폰으로 채널을 열고, 선택된 파일의 Uri를 OutputStream을 통해 전송.

전송 시작, 진행, 완료/실패 상태를 양쪽 기기 UI에 피드백으로 제공.

4단계: 안정화, 최적화 및 배포

목표: 앱의 안정성을 높이고, 배터리 사용량을 최적화하며, 실제 사용을 위한 최종 테스트를 진행합니다.

세부 작업:

예외 처리: 스마트폰 미연결, 저장 공간 부족, 전송 중단 등 다양한 예외 상황에 대한 처리 로직 추가.

배터리 최적화:

센서 샘플링 속도(SensorManager.SENSOR_DELAY_*)를 앱의 목적에 맞게 조정.

Samsung Health SDK의 Sensor API가 더 효율적인지 검토하고, 필요시 전환 고려.

사용성 개선(UX): 모든 기능의 흐름을 직관적으로 개선하고, 사용자에게 명확한 피드백 제공.

실제 갤럭시 워치 기기에서 장시간 로깅 및 파일 전송 테스트 진행.

앱 아이콘, 설명 등 스토어 배포를 위한 리소스 준비.

5. 참고 자료 및 커뮤니티

공식 문서 (필수):

Wear OS 센서 데이터 가이드

Wear OS 데이터 동기화 (Data Layer)

Wear OS에서 백그라운드 작업 실행

삼성 개발자 문서:

Samsung Health SDK

커뮤니티:

XDA Developers - Wearables: 실제 기기에서의 문제나 비공식적인 팁을 얻기 위해 참고.

Stack Overflow: 개발 중 발생하는 구체적인 문제에 대한 해결책 검색.