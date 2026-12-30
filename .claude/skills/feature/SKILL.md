---
name: feature
description: Rezy에 기능(API)을 추가하거나 버그를 고칠 때의 절차. 기존 톤 파악 → 구현 → 통합 테스트 → 보고. 새 엔드포인트, 서비스 로직, 엔티티 변경 작업에 사용.
---

$ARGUMENTS 를 아래 순서로 진행한다. 커밋은 하지 않는다. 끝나면 변경 내용을 설명하고 멈춘다.
구현 규칙은 CLAUDE.md 를 따른다.

## 1. 기존 톤 파악
작성 전에 아래 파일을 읽고 같은 톤으로 쓴다.
- `ReservationController` — 엔드포인트 위 한 줄 주석, 상태 코드 선택
- `StoreService` — 조회는 `@Transactional(readOnly = true)`, 검증 → 생성 → 저장 → `Response.from()`
- `StockReconciliationBatch` — 주석은 "왜"만, 한국어로 짧게
- `StockReconciliationBatchTest` — `@DisplayName` 한국어, 주석으로 기대값 근거

## 2. 테스트
- 성공 경로는 통합 테스트로 쓴다. `IntegrationTestSupport` 를 상속한다
  - 정리는 부모의 `cleanUp()` 이 한다. `@AfterEach` 를 따로 만들지 않는다
  - 데이터는 부모 헬퍼를 쓴다: `saveStore()`, `saveSlot()`, `saveUsers()`, `tomorrowAt()`, `request()`
  - 마감/지난 슬롯은 `moveSlotTo()` 로 시각만 옮긴다
- 동시성 테스트는 `ExecutorService` + `CountDownLatch`
- `ReservationServiceTest` 는 Mockito 단위 테스트다. `registerSynchronization` 에 도달하기 전에 끝나는 예외 경로만 넣는다
- 실행: `./gradlew test --tests '<테스트 클래스>'` 로 새 테스트만 먼저 돌리고, 통과하면 전체 `./gradlew test`

## 3. 보고
- 바뀐 파일과 이유
- 테스트 결과 (실제 출력 기준. 안 돌렸으면 안 돌렸다고)
- 커밋 메시지 제안 (`feat:` / `fix:` / `test:` 형식, 기능과 테스트는 커밋을 나눈다)
