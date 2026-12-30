# MEMORY (결정·교훈, 300줄 이내 유지)

## 마일스톤 요약
- **v0.1**: Android 네이티브(Kotlin/Compose) 3스텝 앱, Yahoo+Stooq API·파일 캐시, MA+RSI 확률 엔진, `tools/reference.py` 교차 검증, 단위 테스트 35건.
- **v0.2**: 즐겨찾기 1탭 바로 결과·기간/목표 자동 기억(`UserPrefsStore`)·한국 별칭 카탈로그·세션 메모리 캐시(TTL)·한 줄 통계 요약·확률 비교 바·과거 유사일 내역 펼치기·이평선 가격 사다리·결과 공유·DayNight 테마·적응형 아이콘, 단위 테스트 50건, Debug/Release APK 통과.
- **v0.3**: 모바일 실사용성 리팩터링(첫 화면 2열 히어로 확률 카드·슬림 헤더·Step 2 하단 고정 CTA·Decimal+± 부호 토글·LazyRow 자동 스크롤·실비율 RSI 게이지·ErrorKind별 액션·소표본 넓히기 버튼·초보 용어·48dp 터치타겟), 단위 테스트 51건, Debug/Release APK 통과.
- **v0.4**: 사용자 설정 보유기간(프리셋 3일~1년 + 직접 거래일, 1~4개 동시 분석·영구 저장) 및 한글·영문 종목명 검색(네이버 금융 자동완성 2단 폴백 + 야후 검색 병합 + 1탭 구글 티커 찾기 폴백), 단위 테스트 55건, 서명 APK(`6.35 MB`) 검증 완료.
- **v0.5**: 다중 지표 자유 선택(기본 MA+RSI + 옵션 MACD·볼린저밴드·거래량 비율, 4+ 지표 경고·1탭 복구, v2 거래량 캐시, 적응형 MACD 포맷·실비율 볼린저/거래량 게이지), 단위 테스트 62건, 서명 APK 검증 완료.

## 결정
- 기본 지표는 MA(5/20/60/120) + RSI(14), 옵션으로 MACD(12,26,9)·볼린저(20,±2σ)·거래량 비율(20일) 자유 ON/OFF. 기본 보유기간 1주=5거래일·1달=21거래일, 사용자 설정은 `1..365` 거래일(최대 4개).
- 로컬 캐시/설정은 Room 대신 동기화 + 임시파일 원자 교체 파일 스토어(`FilePriceCache` v2, `RecentSymbolsStore`, `UserPrefsStore`) 채택.
- `EXACT → LOOSE` 폴백은 보유기간별 **독립 판정**(`exact < 10 && loose > exact`), 모든 지표에서 `EXACT ⊆ LOOSE` 상위 집합 불변식 유지.
- `adjclose`가 존재하는 종목은 과거 봉에서 비수정 `close` 혼용 금지(분할/배당 스파이크 방지; 마지막 봉만 허용).

## 교훈/함정 (리뷰·QA에서 발견)
- **기준선 모수 일치**: `baseline`도 반드시 `valid(it)`(워밍업 이후) 모수에서 계산해야 `edge` 왜곡이 없다.
- **Android `org.json` 함정**: 명시적 JSON `null`에 `optString()`이 `"null"`을 반환 → `isNull(key)` 체크 필수.
- **블로킹 HTTP 취소**: `Job.invokeOnCompletion` 대신 `CancelToken`을 ViewModel에 보관해 즉시 플래그 설정 + `ioDispatcher`에서 `disconnect()` 호출.
- **세션 메모리 캐시**: TTL 적용 및 `stale = true` 제외 필수. 캐시 히트 시에도 진행 중이던 이전 `fetchJob`/`fetchToken` 취소 및 `fetchSeq` 증가 필수.
- **비동기 `init` vs 저장 경합**: `UserPrefsStore` 저장은 `initJob?.join()` + `Mutex`로 직렬화하고, 기간/목표/보유기간/지표/즐겨찾기 변경 플래그를 분리해 초기 로드 전 덮어쓰기 방지.
- **포맷/요약/UI**: `DecimalFormat` 대신 `String.format(Locale.US, ...)` 사용, MACD는 가격 스케일 적응형 포맷(`formatSignedNumber`), `baselineN == 0`은 "분석 기간 부족"으로 분기, 게이지 경계선은 다크모드 가시성을 위해 `onSurface(0.5)` 2dp 사용, 적응형 아이콘 전경은 중심 반경 31dp 이내.
- **네이버 자동완성 파서 분기 순서**: ① 지수 → ② 코인(`FDUSD` 접미어 보존) → ③ 한국 종목(6자리 검증, `KONEX` 제외) → ④ 미국 종목(`USA`/미국 거래소 한정).
- **다중 지표 함정**: 거래량 `LOOSE`가 `EXACT`를 포함하려면 4구간(`<0.7/0.7~1.0/1.0~1.5/≥1.5`) 필요; 볼린저 보합 판정은 가격 비례 상대 오차(`abs(m)*1e-10`) 필수; Yahoo 동일 날짜 스냅샷 중복 시 기존 유효 거래량 보존 필수.
- **v0.6 최적 조건/알림**: 70/30 분할은 학습 진입의 만기 ≤ 검증 시작으로 누수 차단, 순위는 Train 기준(Test 미사용). WorkManager 주기 최소 15분·배터리 절약 시 지연되므로 12시간 일봉 확인. 알림은 `areNotificationsEnabled()`+`POST_NOTIFICATIONS`를 함께 확인하고 ON_RESUME 재확인 필요. 리뷰 서브에이전트 쿼터 소진 시 셀프 리뷰로 대체.
- **v0.7 일목균형표 & UX 개선**: Yahoo `quote.high`/`low`는 비수정 값이므로 반드시 `adjclose/close` 비율 보정 + `high ≥ close ≥ low` 클램핑 적용(v3 OHLCV 캐시로 v2 자동 업그레이드). 일목 구름대(9·26·52, 선행 26)는 `i-26` 시점 값으로 미래 누수 0 보장, 4분류(구름 아래/안/돌파 5일 내/위)는 `LOOSE(구름 위 vs 안·아래) ⊇ EXACT` 불변식 유지. 대표 4대 기법(구름 상단 돌파·전환/기준 골든크로스·삼역호전·양운 위)을 `StrategyRule`로 통합해 1탭 검증·알림 구현. 검증 표본 <5는 `INSUFFICIENT`로 분리, `ResultTabSwitch`를 종목 헤더 직하단으로 이동. 단위 테스트 70건.
- **v0.8 고급 리스크·진단 & 투자 대가 스코어카드**: 결과 화면 3탭(`오늘 확률`/`리스크·진단`/`최적·대가`) 분리. `Diagnostics.kt`로 손익비·수익팩터·기대값·장중 MAE/MFE·200일선 상승/하락 국면별 승률·52주 위치·Wilder ATR(14)·1년 MDD·날짜 정렬 벤치마크 RS(`^KS11`/`^GSPC`/`BTC-USD`, 세션 캐시 재사용) 구현. 투자 대가 5대 전략(미너비니·터틀 20/55·래리 코너스 RSI(2)·와인스타인)을 `AtomicCondition.MasterSignal`로 통합해 일봉 알림 및 9개 대표 기법 신호 합의 배너 제공. `tools/reference.py` ATR14 교차검증 일치, 단위 테스트 74건.
- **v0.9 Top 30 스크리너 & 대표 ETF 비교**: `MarketUniverses`(한국 Top 30·나스닥 Top 30·즐겨찾기 + `SPY`/`QQQ`/`QLD`/`069500.KS`)와 `MarketScreener` 구현. `Semaphore(4)` 병렬 스캔 + 메모리 캐시로 조건 변경 시 0 HTTP 즉시 재순위화, 신뢰 표본(`n≥10, clusters≥3`) 우선 + Wilson 하한 중심 점수로 소표본 착시 차단, `QLD` 2배 레버리지 MDD·MAE 경고 병기. 개별 종목 `리스크·진단` 탭에도 동일 목표 ETF 비교 카드 탑재. 단위 테스트 77건.
- **v0.10 종목별 지표 적합도 진단**: `IndicatorFitness`로 6개 지표(`MA`·`RSI`·`MACD`·`볼린저`·`거래량`·`일목균형표`)를 엄밀한 70/30(Train 만기 ≤ Test 시작) 분할 채점. Train에서만 Wilson 보수 점수로 유리/불리 구간을 고르고 최근 30% Test로 일관성 검증(`CONFIRMED`/`MIXED`/`FAILED`/`INSUFFICIENT_TEST`), 국면 반전(`FAILED`) 감점 및 거래량 결측 자동 제외. `오늘 확률` 탭 원탭 추천 배너 + `리스크·진단` 탭 순위 카드(상위 3개 기본·전체 6개 펼치기·추천 조합/단독 지표 1탭 적용) 탑재. 단위 테스트 83건.
- **v0.11 가상 보유 매일 추적 & 유지 점검**: `PositionMonitor` + `PositionStore`(원자 TSV, 최대 20개)로 Step 3 결과 화면 1탭 '지금 샀다고 가정하기' 스냅샷 저장(매수가·목표·보유기간·과거 평균/최악 MAE·ATR·20/200일선·일목 구름·진입 승률). 일봉 기준 목표 도달·보유 중 MFE/MAE·과거 낙폭 이탈·추세선 붕괴·오늘 재계산 승률 및 남은 기간 목표 도달 확률을 종합 판정(`TARGET_REACHED`/`FLOW_CHANGED`/`WATCH_CLOSELY`/`ON_TRACK`). `DailyAlertWorker`에 통합해 12시간 백그라운드 푸시(상태 전환 시에만 발송, 중복 억제) + `EXTRA_OPEN_POSITIONS` 딥링크 + 상단 `📌 추적`·홈 요약·인라인 매수가 수정 지원. `memoryCache` 동기화 강화. 단위 테스트 89건.
- **v0.12 Gemini BYOK 설정 · AI 종합 브리핑 · 유사 사업 피어 비교**: `GeminiSettingsStore`(앱 내부 전용 JSON + 소유자 권한 + 마스킹)와 `GeminiClient`(`x-goog-api-key` 헤더 전송, URL/로그 키 노출 차단, `responseMimeType=application/json`, 코드 펜스 방어, 401/403/404/429 한국어 오류 매핑) 구현. `AiAdvisor`로 앱 계산 확정 수치 JSON 기반 4단 브리핑(`긍정·리스크·확인항목·지표팁`) 및 동종 코스피·나스닥 피어 후보 실존 티커 검증(`.KS`/`.KQ`/종목명 검색 폴백) 후 동일 조건 직접 계산·순위화. 세션 캐시로 조건 변경 시 0 API 재계산 및 피어 탭 0ms 상세 이동. 상단 `⚙️` 설정 오버레이(연결 테스트·모델 선택·AI Studio 발급 링크) 탑재. 단위 테스트 94건.
- **v0.12.1 Gemini 실시간 모델 조회 & 404 자동 폴백**: 2026년 12월 기준 `gemini-2.5-flash`/`pro`가 신규 API 키에서 제한·종료되어 404 발생 → 기본 프리셋을 최신 공식 모델(`gemini-3.5-flash-lite`·`gemini-helium`·`gemini-3.8-flash`·`gemini-4-neon`·`gemini-4-carbon`)로 갱신하고 `GET /v1beta/models` 실시간 모델 조회 + HTTP 404 시 내 키로 실제 동작하는 모델 자동 전환·저장 + 모델 ID 직접 입력을 추가해 향후 모델 세대교체에도 무중단 동작. 단위 테스트 95건.
