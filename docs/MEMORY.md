# MEMORY (결정·교훈, 300줄 이내 유지)

## 마일스톤 요약
- **v0.1**: Android 네이티브(Kotlin/Compose) 3스텝 앱, Yahoo+Stooq API·파일 캐시, MA+RSI 확률 엔진, `tools/reference.py` 교차 검증, 단위 테스트 35건.
- **v0.2**: 즐겨찾기 1탭 바로 결과·기간/목표 자동 기억(`UserPrefsStore`)·한국 별칭 카탈로그·세션 메모리 캐시(TTL)·한 줄 통계 요약·확률 비교 바·과거 유사일 내역 펼치기·이평선 가격 사다리·결과 공유·DayNight 테마·적응형 아이콘, 단위 테스트 50건, Debug/Release APK 통과.
- **v0.3**: 모바일 실사용성 리팩터링(첫 화면 2열 히어로 확률 카드·슬림 헤더·Step 2 하단 고정 CTA·Decimal+± 부호 토글·LazyRow 자동 스크롤·실비율 RSI 게이지·ErrorKind별 액션·소표본 넓히기 버튼·초보 용어·48dp 터치타겟), 단위 테스트 51건, Debug/Release APK 통과.

## 결정
- 지표는 MA(5/20/60/120) + RSI(14)만. 1주=5거래일, 1달=21거래일.
- 로컬 캐시/설정은 Room 대신 동기화 + 임시파일 원자 교체 파일 스토어(`FilePriceCache`, `RecentSymbolsStore`, `UserPrefsStore`) 채택.
- `EXACT → LOOSE` 폴백은 1주·1달 **기간별 독립 판정**(`exact < 10 && loose > exact`일 때만 전환).
- `adjclose`가 존재하는 종목은 과거 봉에서 비수정 `close` 혼용 금지(분할/배당 스파이크 방지; 마지막 봉만 허용).

## 교훈/함정 (리뷰·QA에서 발견)
- **기준선 모수 일치**: `baseline`도 반드시 `valid(it)`(워밍업 이후) 모수에서 계산해야 `edge` 왜곡이 없다.
- **Android `org.json` 함정**: 명시적 JSON `null`에 `optString()`이 `"null"`을 반환 → `isNull(key)` 체크 필수.
- **블로킹 HTTP 취소**: `Job.invokeOnCompletion` 대신 `CancelToken`을 ViewModel에 보관해 즉시 플래그 설정 + `ioDispatcher`에서 `disconnect()` 호출.
- **세션 메모리 캐시**: TTL 적용 및 `stale = true` 제외 필수. 캐시 히트 시에도 진행 중이던 이전 `fetchJob`/`fetchToken` 취소 및 `fetchSeq` 증가 필수.
- **비동기 `init` vs 저장 경합**: `UserPrefsStore` 저장은 `initJob?.join()` + `Mutex`로 직렬화하고, 기간/목표/즐겨찾기 변경 플래그를 분리해 초기 로드 전 덮어쓰기 방지.
- **포맷/요약/UI**: `DecimalFormat` 싱글톤 대신 `String.format(Locale.US, ...)` 사용, 요약·배지 임계값(`3.0%p`) 단일 상수 공유, RSI 게이지 눈금은 `SpaceBetween`이 아닌 실제 비율(`30/50/70`) 배치, 적응형 아이콘 전경은 중심 반경 31dp 이내, 다크모드는 `LocalOddsColors` + `values-night/themes.xml` 적용.
