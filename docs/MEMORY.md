# MEMORY (결정·교훈, 300줄 이내 유지)

## 마일스톤 요약
- **v0.1 (M0~M5 완료)**: Android 네이티브(Kotlin/Compose) 3스텝 앱, Yahoo+Stooq API·파일 캐시, MA+RSI 확률 엔진, `tools/reference.py` 교차 검증, 단위 테스트 35건, 리뷰어·UX·QA 2차 반복 후 블로커 0건, Debug/Release APK 빌드 통과.

## 결정
- 지표는 MA(5/20/60/120) + RSI(14)만. 1주=5거래일, 1달=21거래일.
- 로컬 캐시는 Room 대신 `FilePriceCache`(동기화 + 임시파일 원자 교체 + 단조 타임스탬프) 채택: KSP/마이그레이션 부담 제거, 단위 테스트 단순화.
- `EXACT → LOOSE` 폴백은 1주·1달 **기간별 독립 판정**(`exact < 10 && loose > exact`일 때만 전환): 1개월 구간에서 1달 표본 부족으로 1주까지 강제 열화되는 문제 방지.
- `adjclose`가 존재하는 종목은 과거 봉에서 비수정 `close` 혼용 금지(분할/배당 스파이크 방지; 마지막 봉만 허용).

## 교훈/함정 (리뷰·QA에서 발견)
- **기준선 모수 일치**: `baseline`도 반드시 `valid(it)`(워밍업 이후) 모수에서 계산해야 `edge` 왜곡이 없다.
- **Android `org.json` 함정**: 명시적 JSON `null`에 `optString()`이 `"null"` 문자열을 반환(JVM 테스트와 다름) → `isNull(key)` 체크 필수.
- **코루틴 블로킹 HTTP 취소**: 1인자 `Job.invokeOnCompletion`은 종료 후에만 실행되어 블로킹 소켓을 못 끊음 → `CancelToken`을 ViewModel에 보관하고 즉시 플래그 설정 + `ioDispatcher`에서 `disconnect()` 호출(`NetworkOnMainThreadException` 방지).
- **UI/IME**: `enableEdgeToEdge()` 사용 시 커스텀 상단바 `statusBarsPadding()`, 하단은 `consumeWindowInsets(innerPadding).imePadding()`, 다크모드는 `LocalOddsColors` 분리, 음수% 입력은 `KeyboardType.Text` 사용.
- **수익률 부동소수점**: `c2/c1 - 1.0` 대신 `(c2 - c1) / c1` 사용.
