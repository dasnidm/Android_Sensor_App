import pandas as pd
import numpy as np
import os
from pathlib import Path

def analyze_sensor_data(file_path):
    """센서 데이터 파일을 분석하여 시간 간격과 누락 현상을 파악"""
    try:
        df = pd.read_csv(file_path)
        
        # 타임스탬프를 초 단위로 변환
        df['timestamp_sec'] = df['timestamp_ns'] / 1e9
        
        # 시간 간격 계산 (밀리초)
        df['time_diff_ms'] = df['timestamp_sec'].diff() * 1000
        
        # 통계 계산
        total_records = len(df)
        duration_sec = df['timestamp_sec'].iloc[-1] - df['timestamp_sec'].iloc[0]
        avg_interval_ms = df['time_diff_ms'].mean()
        median_interval_ms = df['time_diff_ms'].median()
        max_gap_ms = df['time_diff_ms'].max()
        
        # 비정상적인 간격 찾기 (100ms 이상을 큰 간격으로 판단)
        large_gaps = df[df['time_diff_ms'] > 100].copy()
        
        result = {
            'file': os.path.basename(file_path),
            'total_records': total_records,
            'duration_sec': duration_sec,
            'avg_interval_ms': avg_interval_ms,
            'median_interval_ms': median_interval_ms,
            'max_gap_ms': max_gap_ms,
            'large_gaps_count': len(large_gaps),
            'expected_records': int(duration_sec * 1000 / median_interval_ms) if median_interval_ms > 0 else 0,
            'missing_percent': 0
        }
        
        if result['expected_records'] > 0:
            result['missing_percent'] = (result['expected_records'] - total_records) / result['expected_records'] * 100
        
        return result, large_gaps
    
    except Exception as e:
        print(f"Error analyzing {file_path}: {e}")
        return None, None

def main():
    swm_path = Path(r'c:\Users\sjm01\Music\Sensor\swm')
    
    print("=" * 100)
    print("수영 센서 데이터 분석 리포트")
    print("=" * 100)
    print()
    
    all_results = []
    
    # 각 세트별로 분석
    for set_folder in sorted(swm_path.glob('set*')):
        print(f"\n{'=' * 100}")
        print(f"📊 {set_folder.name.upper()} 분석")
        print(f"{'=' * 100}\n")
        
        csv_files = sorted(set_folder.glob('*.csv'))
        
        swim_types = {
            'bk': '배영 (Backstroke)',
            'bs': '평영 (Breaststroke)', 
            'bt': '접영 (Butterfly)',
            'fr': '자유형 (Freestyle)'
        }
        
        for csv_file in csv_files:
            swim_code = csv_file.stem[:2]
            swim_name = swim_types.get(swim_code, '알 수 없음')
            
            print(f"\n🏊 {swim_name} - {csv_file.name}")
            print("-" * 100)
            
            result, large_gaps = analyze_sensor_data(csv_file)
            
            if result:
                all_results.append(result)
                
                print(f"총 레코드 수: {result['total_records']:,}")
                print(f"측정 시간: {result['duration_sec']:.2f}초 ({result['duration_sec']/60:.2f}분)")
                print(f"평균 샘플링 간격: {result['avg_interval_ms']:.2f}ms")
                print(f"중간값 샘플링 간격: {result['median_interval_ms']:.2f}ms")
                print(f"최대 간격: {result['max_gap_ms']:.2f}ms")
                print(f"예상 레코드 수: {result['expected_records']:,}")
                print(f"누락 비율: {result['missing_percent']:.2f}%")
                
                if len(large_gaps) > 0:
                    print(f"\n⚠️  100ms 이상 큰 간격 발견: {len(large_gaps)}개")
                    print("\n상위 10개 큰 간격:")
                    print(f"{'인덱스':<10} {'시간 간격(ms)':<15} {'타임스탬프(초)':<20}")
                    print("-" * 50)
                    
                    top_gaps = large_gaps.nlargest(10, 'time_diff_ms')
                    for idx, row in top_gaps.iterrows():
                        print(f"{idx:<10} {row['time_diff_ms']:<15.2f} {row['timestamp_sec']:<20.3f}")
                else:
                    print("\n✅ 정상: 큰 간격 없음")
    
    # 전체 요약
    print(f"\n\n{'=' * 100}")
    print("📈 전체 요약")
    print(f"{'=' * 100}\n")
    
    if all_results:
        df_results = pd.DataFrame(all_results)
        
        print(f"총 파일 수: {len(all_results)}")
        print(f"평균 누락 비율: {df_results['missing_percent'].mean():.2f}%")
        print(f"최대 누락 비율: {df_results['missing_percent'].max():.2f}% ({df_results.loc[df_results['missing_percent'].idxmax(), 'file']})")
        print(f"총 큰 간격 수: {df_results['large_gaps_count'].sum()}")
        
        print("\n누락 비율이 높은 파일 (상위 5개):")
        print(f"{'파일명':<15} {'누락 비율':<15} {'큰 간격 수':<15}")
        print("-" * 50)
        top_missing = df_results.nlargest(5, 'missing_percent')
        for _, row in top_missing.iterrows():
            print(f"{row['file']:<15} {row['missing_percent']:<15.2f}% {row['large_gaps_count']:<15}")
    
    print("\n" + "=" * 100)
    print("\n💡 분석 결과:")
    print("-" * 100)
    print("""
가능한 원인:
1. 워치 앱의 백그라운드 제한: 안드로이드/Wear OS는 백그라운드 앱의 CPU 사용을 제한할 수 있습니다
2. 배터리 최적화: 배터리 절약을 위해 센서 샘플링이 일시적으로 중단될 수 있습니다
3. 메모리 부족: 메모리 압박 상황에서 시스템이 앱을 일시 중지할 수 있습니다
4. 센서 하드웨어 이슈: 센서 드라이버나 하드웨어 문제
5. 파일 쓰기 지연: 디스크 I/O 지연으로 버퍼 오버플로우 발생 가능
6. 포어그라운드 서비스 부재: 앱이 포어그라운드 서비스로 실행되지 않아 우선순위가 낮을 수 있습니다

해결 방법:
1. 포어그라운드 서비스 사용
2. Wake Lock 적용
3. 배터리 최적화 제외 요청
4. 센서 샘플링 빈도 조정
5. 버퍼 크기 증가
    """)

if __name__ == "__main__":
    main()
