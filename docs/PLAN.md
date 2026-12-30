# 설계 계획 (PLAN)

## 1. 플랫폼
- **Android 네이티브: Kotlin + Jetpack Compose (Material 3)**
- 구조: `ui`(Compose/ViewModel) → `domain`(순수 Kotlin) → `data`(API/캐시).
- iOS는 v2에서 Swift로 `domain` 로직 이식 (`tools/reference.py` 테스트 벡터 공유).

## 2. UX: 3스텝
1. **종목** — 한글/영문 종목명·티커 검색창(로컬 카탈로그 + 네이버 금융 자동완성 + 야후 검색 병합, 미검색 시 구글 티커 찾기 1탭 폴백) + 즐겨찾기·최근 본 종목 + 시장 필터(한국/미국/코인/지수). 6자리 코드 입력 시 `.KS`/`.KQ` 병행 제안.
2. **조건 설정** — 기간 칩(1/3/6/12/60/120개월) + 보유기간 칩(3일~1년 + 직접 거래일, 1~4개) + 목표% 칩(1/3/5/10/20% + 직접입력) + 지표 칩(기본 이평선·RSI + 옵션 MACD·볼린저·거래량·일목균형표, 1~3개 권장). 종목 선택 즉시 시세 프리페치.
3. **결과 (3탭)** — `오늘 확률`(히어로 확률·한 줄 요약·손익비/MAE 요약·지표 상태) / `리스크·진단`(손익비·수익팩터·기대값·장중 MAE↔MFE·200일선 국면별 승률·52주 위치·ATR 14 변동성 범위·1년 MDD·벤치마크 상대강도 RS) / `최적·대가`(9개 대표 기법 신호 합의·투자 대가 5대 전략 스코어카드·일목 4대 기법·70/30 검증 Top 5·원탭 알림).
- 결과 화면 상단 칩을 바꾸면 네트워크 호출 없이 즉시 재계산(벤치마크 RS는 세션 메모리+디스크 캐시 재사용).

## 3. 데이터 API
- 시세 1순위: Yahoo Finance v8 chart(키 불필요, 비공식) — 수정종가(`adjclose`) 일관 사용 + `adjclose/close` 비율로 보정한 고가/저가(`high`/`low`) + 거래량(`volume`) 파싱.
- 시세 2순위(폴백): Stooq CSV (UTF-8 BOM + 고가/저가/거래량 대응).
- 종목명 검색: 로컬 인기·별칭 카탈로그 + 네이버 금융 자동완성(`m.stock.naver.com/front-api/search/autoComplete`, 실패 시 `ac.stock.naver.com/ac` 폴백) + Yahoo Search 병합(최대 15건, 중복 제거).
- `FilePriceCache`(v3 5열 OHLCV CSV + 6시간 TTL + 구버전 v1/v2 온라인 자동 업그레이드/오프라인 폴백) 및 `UserPrefsStore`(기간·목표·보유기간·지표·즐겨찾기 저장).
- MA120·200·일목균형표·52주 진단을 포함하기 위해 15년치(`range=15y`, 부족 시 `max`)를 요청한다.

## 4. 알고리즘 (domain)
- 입력 정제(유한 양수 가격 필터, 날짜 중복 제거 시 유효 거래량·고가·저가 보존, 오름차순 정렬) 후 전체 이력으로 지표 계산, **표본 날짜만** 선택 기간으로 제한.
- 지원 지표: `MA(5/20/60/120)`, `RSI(14, Wilder)`, `MACD(12,26,9)`, `볼린저밴드(20,±2σ)`, `거래량 비율(20일)`, `일목균형표(9,26,52)`, `Wilder ATR(14)`.
- 리스크·진단(`Diagnostics`): 손익비·수익팩터·기대값·장중 MAE/MFE·200일선 상승/하락 국면별 승률·52주 위치·연환산 변동성·1년 MDD·날짜 정렬 벤치마크 상대강도(`^KS11`/`^GSPC`/`BTC-USD`)·대표 ETF(`SPY`/`QQQ`/`QLD`/`069500.KS`) 동일 목표 비교.
- Gemini AI 종합 브리핑 & 유사 사업 비교(`GeminiClient`·`GeminiSettingsStore`·`AiAdvisor`): 사용자 본인 API 키(`x-goog-api-key` 헤더 전송, 앱 내부 전용 파일 저장)로 앱 확정 통계 JSON 기반 4단 브리핑 생성 + 코스피·나스닥 동종 피어 후보 실존 티커 검증 후 동일 조건(`Analyzer`) 직접 비교·세션 캐시 재사용.
- 가상 보유 추적(`PositionMonitor`·`PositionStore`): 1탭 진입 스냅샷(진입가·목표·보유기간·과거 평균/최악 MAE·ATR·20/200일선·일목 구름·진입 확률) 저장 후 매일 일봉으로 목표 도달·낙폭 이탈·추세 붕괴·오늘/남은 기간 확률 변화를 점검하고 `DailyAlertWorker`로 푸시 알림 발송(중복 발송 억제).
- 지표 적합도 진단(`IndicatorFitness`): 종목·목표별 6개 지표(`MA`·`RSI`·`MACD`·`볼린저`·`거래량`·`일목균형표`)를 앞 70% Train / 최근 30% Test 격리로 채점해 구간 변별력·실전 일관성 순위(1~6위)와 상위 1~2개 추천 조합 원탭 적용 제공.
- 시장 스크리너(`MarketScreener`): 한국 Top 30 / 나스닥 Top 30 / 즐겨찾기 병렬 스캔(`Semaphore(4)` + 캐시 0ms 재순위화), 신뢰 표본(`n≥10 && clusters≥3`) 우선 + Wilson 하한 중심 정렬, ETF 대비 우위 배지.
- 역방향 탐색 & 대가(`StrategyOptimizer`): 앞 70% Train / 뒤 30% Test 격리 + 투자 대가 5선(미너비니·터틀 20/55·코너스 RSI(2)·와인스타인)·일목 4선 즉시 검증(손익비·MAE 포함) 및 `DailyAlertWorker` 알림 연동.

## 5. 테스트
- `AiAdvisorTest`, `AnalyzerTest`, `DiagnosticsTest`, `IndicatorFitnessTest`, `MarketScreenerTest`, `PositionMonitorTest`, `PriceRepositoryTest`, `StrategyOptimizerTest`, `ResultFormattersTest`, `MainViewModelTest`.

## 6. 마일스톤
M0~M12(v0.1~v0.10 완료) → M13 가상 보유 매일 추적 · 목표/흐름 이탈 감지 · 유지 점검(v0.11 완료) → M14 Gemini BYOK 설정 · AI 종합 브리핑 · 유사 사업 피어 비교(v0.12 완료)
