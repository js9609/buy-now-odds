# 설계 계획 (PLAN)

## 1. 플랫폼
- **Android 네이티브: Kotlin + Jetpack Compose (Material 3)**
- 구조: `ui`(Compose/ViewModel) → `domain`(순수 Kotlin) → `data`(API/캐시).
- iOS는 v2에서 Swift로 `domain` 로직 이식 (`tools/reference.py` 테스트 벡터 공유).

## 2. UX: 3스텝
1. **종목** — 한글/영문 종목명·티커 검색창(로컬 카탈로그 + 네이버 금융 자동완성 + 야후 검색 병합, 미검색 시 구글 티커 찾기 1탭 폴백) + 즐겨찾기·최근 본 종목 + 시장 필터(한국/미국/코인/지수). 6자리 코드 입력 시 `.KS`/`.KQ` 병행 제안.
2. **조건 설정** — 기간 칩(1/3/6/12/60/120개월) + 보유기간 칩(3일~1년 + 직접 거래일, 1~4개) + 목표% 칩(1/3/5/10/20% + 직접입력) + 지표 칩(기본 이평선·RSI + 옵션 MACD·볼린저·거래량, 1~3개 권장). 종목 선택 즉시 시세 프리페치.
3. **결과** — 선택한 보유기간별 히어로 확률 카드 + 한 줄 요약 + 기준선 비교·기간 중 도달(종가)·표본/클러스터 경고·오늘의 지표 상태(이평 사다리·RSI/볼린저/거래량 게이지·MACD)·면책 문구.
- 결과 화면 상단 칩(`과거`/`목표`/`보유`/`지표`)을 바꾸면 네트워크 호출 없이 즉시 재계산.

## 3. 데이터 API
- 시세 1순위: Yahoo Finance v8 chart(키 불필요, 비공식) — 주식·ETF·코인·한국주식 지원. 수정종가(`adjclose`) 일관 사용 + 일 거래량(`volume`) 파싱(동일 날짜 스냅샷 중복 시 유효 거래량 보존).
- 시세 2순위(폴백): Stooq CSV (UTF-8 BOM + 거래량 대응).
- 종목명 검색: 로컬 인기·별칭 카탈로그 + 네이버 금융 자동완성(`m.stock.naver.com/front-api/search/autoComplete`, 실패 시 `ac.stock.naver.com/ac` 폴백) + Yahoo Search 병합(최대 15건, 중복 제거).
- `FilePriceCache`(v2 3열 CSV + 6시간 TTL + 구버전 v1 온라인 자동 업그레이드/오프라인 폴백) 및 `UserPrefsStore`(기간·목표·보유기간·지표·즐겨찾기 저장).
- MA120 워밍업을 포함하기 위해 15년치(`range=15y`, 부족 시 `max`)를 요청한다.

## 4. 알고리즘 (domain)
- 입력 정제(유한 양수 가격 필터, 날짜 중복 제거 시 유효 거래량 보존, 오름차순 정렬) 후 전체 이력으로 지표 계산, **표본 날짜만** 선택 기간으로 제한.
- 지원 지표: `MA(5/20/60/120)`, `RSI(14, Wilder)`, `MACD(12,26,9)`, `볼린저밴드(20,±2σ 모표준편차, 상대 허용오차)`, `거래량 비율(20일 평균 대비, 4구간)`.
- 각 보유기간(`1..365` 거래일)별로 독립적으로 `EXACT → LOOSE`(엄밀 상위 집합) 폴백 판정(`exact < 10 && loose > exact`).
- 확률 = `count((close[d+h]-close[d])/close[d] ≥ 목표) / N`. Wilson 95% 신뢰구간 + 연속 유사일 묶음 수(클러스터) + 기준선 비교.

## 5. 테스트
- `AnalyzerTest`(도메인 + `tools/reference.py` 교차 검증), `PriceRepositoryTest`(API/파서/v2캐시/네이버·야후 검색), `ResultFormattersTest`(포맷·한줄 요약·공유), `MainViewModelTest`(상태 전이·레이스 컨디션·지표 토글·거래량 누락 복구).

## 6. 마일스톤
M0~M5(v0.1~v0.3 완료) → M6 가변 보유기간·종목명 검색(v0.4 완료) → M7 다중 지표 자유 선택(v0.5 완료) → M8 최적 조건 탐색기(70/30 검증) + 일봉 알림(v0.6 완료: `StrategyOptimizer`, `AlertStore`/`DailyAlertWorker`)
