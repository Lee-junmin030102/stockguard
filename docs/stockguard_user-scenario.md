# 사용자 시나리오 — StockGuard (다지점 매장 실시간 재고 · 물류 관제 시스템)

| 항목 | 내용 |
| --- | --- |
| 팀명 | stockguard |
| 팀원 (이름/학번) | 이준민 / 2022112032 |
| 제출일 | 2026-12-20 |
| 문서 버전 | v2 (최종 제출본) |
| 시연 동영상 | <https://youtu.be/z54P17ZlH_4> |

## 1. 프로젝트 개요

StockGuard는 다지점 오프라인 매장(강남1호점, 홍대2호점, 성수3호점)과 중앙물류센터 간의 실시간 재고를 통합 관리하고, 장바구니 예약·매장 간 재고 이동·반품 처리 과정에서 발생하는 재고 불일치와 동시성 충돌을 데이터베이스 트랜잭션으로 방지하는 웹 기반 실시간 재고·물류 관제 시스템입니다. PostgreSQL 16에 10개의 3NF 정규화 테이블(`users`, `stores`, `categories`, `products`, `store_inventory`, `stock_transfers`, `cart_reservations`, `orders`, `order_items`, `returns`)을 설계하고, 모든 재고 갱신 연산을 단일 ACID 트랜잭션과 행 잠금(`SELECT ... FOR UPDATE`)으로 처리하여 데이터 정합성을 보장합니다. 또한 Leaflet 기반 **지도 관제(최단거리 이송 추천)**, Three.js 기반 **3D 디지털 트윈 창고**, 그리고 1,200건 이상의 누적 주문 이력을 분석하는 **월별 매출 요약** 및 **요일·성별 패턴 기반 발주 추천** 기능을 하나의 관제 화면에 통합했습니다.

## 2. 사용자

| 사용자 | 설명 | 데이터 접근 범위 |
| --- | --- | --- |
| 고객 (`CUSTOMER`) | 매장의 판매 가능 재고를 확인하고 장바구니에 재고를 임시 예약하거나, 구매한 주문 품목의 반품을 요청하는 일반 사용자 | 매장별 실시간 재고 조회(`store_inventory`), 장바구니 예약 등록(`cart_reservations`), 본인 주문 및 주문 상세 조회(`orders`, `order_items`), 반품 신청(`returns`) |
| 매장 관리자 (`MANAGER`) | 지점별 재고 현황을 실시간·지도·3D 창고로 모니터링하고 만료 예약 해제, 최단거리 긴급 이송, 반품 승인 및 재고 복구, 매출·발주 분석을 수행하는 운영자 | 전 지점 실시간 재고 조회(`store_inventory`), 지도 관제 및 3D 창고 조회, 만료 예약 일괄 해제(`cart_reservations`), 매장 간 재고 이동 실행(`stock_transfers`), 반품 승인 및 주문 상태 갱신(`returns`, `orders`), 월별 매출 요약 및 패턴 기반 발주 추천 조회 |

### UML 유스케이스 다이어그램 (사용자와 기능의 관계)

```mermaid
flowchart LR
    Customer(["고객 (CUSTOMER)"])
    Manager(["매장 관리자 (MANAGER)"])

    subgraph StockGuard["StockGuard 실시간 재고 · 물류 관제 시스템"]
        UC1(("실시간 매장 재고 조회"))
        UC2(("장바구니 재고 예약"))
        UC3(("만료 예약 일괄 해제"))
        UC4(("지도 관제 · 최단거리 매장 간 이송"))
        UC5(("3D 창고 시각화 · 즉시 예약/보충"))
        UC6(("반품 승인 및 재고 복구"))
        UC7(("월별 매출 요약 조회"))
        UC8(("패턴 기반 발주 추천 조회"))
        UC9(("가용 재고 행 잠금 검증"))
        UC10(("반품 가능 수량 검증"))
    end

    Customer --- UC1
    Customer --- UC2
    Customer --- UC6

    Manager --- UC1
    Manager --- UC3
    Manager --- UC4
    Manager --- UC5
    Manager --- UC6
    Manager --- UC7
    Manager --- UC8

    UC2 -.->|"«include»"| UC9
    UC4 -.->|"«include»"| UC9
    UC5 -.->|"«include»"| UC9
    UC6 -.->|"«include»"| UC10
```

## 3. 시나리오

### SC-01. 실시간 재고 조회, 장바구니 재고 예약 및 만료 예약 일괄 해제

* **사용자**: 고객(`CUSTOMER`) 및 매장 관리자(`MANAGER`)
* **상황**: 고객이 강남1호점(`store_id=1`)의 `라거 맥주 500ml`(`product_id=1`)를 장바구니에 담아 재고를 임시 선점하고, 이후 결제하지 않아 예약 유효 시간(`expires_at`)이 만료되었을 때 관리자가 만료 예약을 일괄 해제해야 하는 상황
* **목표**: 예약 시 판매 가능 수량(`stock_qty - reserved_qty`)을 원자적으로 차감하고, 만료 해제 시 예약 수량을 오차 없이 원복한다.

**진행 흐름**

1. 사용자가 대시보드 `실시간 재고` 탭에서 매장 ID(`1` 강남1호점, `2` 홍대2호점, `3` 성수3호점 또는 전체)를 조회해 총 재고(`stock_qty`), 예약 수량(`reserved_qty`), 판매 가능 수량(`available_qty`)을 확인한다(`QRY-01`).
2. `재고 작업` 탭에서 `userId=1, storeId=1, productId=1, reserveQty=1, ttlMinutes=15`로 **예약 실행**을 요청한다.
3. `CartReservationService.reserve()`가 트랜잭션 내에서 `store_inventory` 해당 행을 `FOR UPDATE`로 잠금 조회(`QRY-02`)한 뒤, 가용 재고 충분 여부를 확인하고 `reserved_qty`를 `+1` 갱신(`QRY-03`)하며 `cart_reservations`에 `status='ACTIVE'` 행을 삽입(`QRY-04`)하고 커밋한다.
4. 만료 시각 경과 후 관리자가 **만료 예약 일괄 해제**를 요청하면 `CartReservationService.expireReservations()`가 만료된 `ACTIVE` 행을 `EXPIRED`로 일괄 갱신(`QRY-05`)하고 반환된 수량만큼 `store_inventory.reserved_qty`를 차감(`QRY-06`)해 커밋한다.

**실행 예시 (시연 영상 검증 결과)**

```bash
$ curl -X POST http://localhost:8080/api/cart-reservations \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"storeId":1,"productId":1,"reserveQty":1,"ttlMinutes":15}'
HTTP 200
{"reservationId":2,"status":"ACTIVE","reservedQty":1,"expiresAt":"2026-12-15T23:08:39.793778200"}
```

**결과**: `cart_reservations`에 `ACTIVE` 예약이 생성되고, 만료 해제 실행 시 `EXPIRED`로 전환되며 `store_inventory.reserved_qty`가 정확히 원복된다.

### SC-02. 지도 관제 최단거리 원클릭 이송 및 매장 간 재고 이동

* **사용자**: 매장 관리자(`MANAGER`)
* **상황**: 지도 관제 화면에서 안전재고 미만 경고 핀이 표시된 `강남1호점`(`store_id=1`)의 `라거 맥주 500ml`(현재 25개 / 안전재고 30개)를 가장 가까운 여유 매장에서 긴급 보충하거나, `중앙물류센터`(`store_id=4`)에서 `홍대2호점`(`store_id=2`)으로 재고를 이동해야 하는 상황
* **목표**: 위경도 기반 최단거리 여유 매장을 자동 탐색하고, 출발 매장 차감·도착 매장 증가·이력 저장을 단일 트랜잭션으로 처리하여 전 지점 총 재고 합계를 보존한다.

**진행 흐름**

1. 관리자가 `지도 관제` 탭에서 빨간 경고 핀이 표시된 `강남1호점`을 클릭하고 `라거 맥주 500ml`의 **최단거리 경로 보기**를 누른다.
2. PostgreSQL이 여유 재고가 있는 매장 중 위경도 거리 공식으로 최단거리 매장인 `중앙물류센터 -> 강남1호점 (12.99 km)`과 권장 이송 수량(`5개`)을 산출해 지도에 경로를 표시한다.
3. **원클릭 긴급 이송 실행**(또는 `재고 작업` 탭에서 `fromStoreId=4, toStoreId=2, productId=1, transferQty=1` 입력 후 **재고 이동 실행**)을 누른다.
4. `StockTransferService.transfer()`가 교착 상태 방지를 위해 두 매장의 `store_inventory` 행을 `store_id` 오름차순으로 `FOR UPDATE` 잠금 조회(`QRY-07`)하고 출발 매장의 가용 재고를 검증한 뒤, 출발 차감(`QRY-08`), 도착 증가(`QRY-09`), `stock_transfers` 이력 삽입(`QRY-10`)을 단일 트랜잭션으로 커밋한다.

**실행 예시 (시연 영상 검증 결과)**

```bash
$ curl -X POST http://localhost:8080/api/stock-transfers \
  -H "Content-Type: application/json" \
  -d '{"fromStoreId":4,"toStoreId":2,"productId":1,"transferQty":1,"memo":"재고 균형 이동"}'
HTTP 200
{"transferId":6,"status":"COMPLETED","transferQty":1}
```

**결과**: 지도 관제 상단의 안전재고 미만 품목 합계가 `9건 -> 8건`으로 즉시 감소하고, 두 매장의 재고 합계가 정확히 보존되며 `stock_transfers`에 `COMPLETED` 이력이 기록된다.

### SC-03. 3D 디지털 트윈 창고 시각화 및 즉시 예약 · 긴급 보충

* **사용자**: 매장 관리자(`MANAGER`)
* **상황**: `강남1호점`의 창고 선반 상태를 3D 입체 화면으로 확인하면서 정상 상품(`천연 탄산수 500ml`)을 즉시 예약하고, 안전재고 미만 경고 상품(`에일 맥주 500ml`)을 최단거리 여유 매장에서 즉시 보충해야 하는 상황
* **목표**: DB의 실시간 재고 수치를 3D 박스 높이·색상(초록: 정상 가용, 노랑: 예약, 빨강: 안전재고 미만)과 실시간 동기화한다.

**진행 흐름**

1. 관리자가 `3D 창고` 탭에서 `천연 탄산수 500ml`(총 120개 / 가용 120개)를 선택하고 수량 `5`로 **즉시 예약 실행**을 클릭한다.
2. DB 예약 트랜잭션이 커밋되면서 가용 재고가 `120 -> 115`로 감소하고, 3D 선반 위 초록 박스 상단에 노란 예약 박스가 즉시 생성된다.
3. 이어서 빨간 경고 상태인 `에일 맥주 500ml`(현재 25개 / 안전재고 30개)를 선택해 **최단거리 긴급 보충**을 클릭한다.
4. `중앙물류센터 -> 강남1호점` 이송 트랜잭션이 커밋되면서 재고가 `30개`로 채워지고, 3D 선반의 빨간 경고 박스가 초록 정상 박스로 즉시 복구된다.

**결과**: 예약·이송 트랜잭션 결과가 DB와 3D 디지털 트윈 화면에 오차 없이 실시간 반영된다.

### SC-04. 주문 상품 부분 반품 처리 및 재고 자동 복구

* **사용자**: 고객(`CUSTOMER`) 및 매장 관리자(`MANAGER`)
* **상황**: `order_item_id=1`(`라거 맥주 500ml`, 단가 `3,500원`) 중 1개에 대해 `단순 변심` 사유로 반품을 승인하고 원 구매 매장의 재고를 복구해야 하는 상황
* **목표**: 잔여 반품 가능 수량 검증, 환불액 계산, 원 구매 매장 재고 복구, 주문 상태(`PARTIAL_RETURNED` / `RETURNED`) 자동 전환을 단일 트랜잭션으로 처리한다.

**진행 흐름**

1. 관리자가 `재고 작업` 탭에서 `orderItemId=1, returnQty=1, reason="단순 변심"`으로 **반품 실행**을 요청한다.
2. `ReturnService.createReturn()`이 `order_items`와 `orders`를 조인해 행 잠금(`FOR UPDATE OF oi`)으로 주문 상세와 원 구매 매장을 조회(`QRY-11`)하고, 기존 비반려 반품 수량 합계를 조회(`QRY-12`)한다.
3. 잔여 반품 가능 수량 이내임을 확인한 뒤 `returns`에 `APPROVED` 이력을 삽입(`QRY-13`), 원 구매 매장 재고를 `+1` 복구(`QRY-14`), `orders.order_status`를 갱신(`QRY-15`)하고 커밋한다.

**실행 예시 (시연 영상 검증 결과)**

```bash
$ curl -X POST http://localhost:8080/api/returns \
  -H "Content-Type: application/json" \
  -d '{"orderItemId":1,"returnQty":1,"reason":"단순 변심"}'
HTTP 200
{"returnId":21,"orderId":1,"status":"APPROVED","refundAmount":3500}
```

**결과**: `returns`에 `return_id=21`이 저장되고, 원 구매 매장 재고가 `+1` 복구되며 주문 상태가 갱신된다.

### SC-05. 기간별 매출 요약 및 구매 패턴 기반 발주 추천 조회

* **사용자**: 매장 관리자(`MANAGER`)
* **상황**: 매장·카테고리별 월간 매출 현황을 점검하고, 최근 90일간의 요일별·성별 구매 패턴을 분석해 금요일(`dayOfWeek=5`) 수요가 급증하는 품목의 권장 발주 수량을 산출해야 하는 상황
* **목표**: 다중 테이블 JOIN·집계 및 CTE·윈도우 함수 쿼리를 통해 실시간 경영 지표를 조회한다.

**진행 흐름**

1. 관리자가 `매출 요약` 탭에서 **매출 새로고침**을 클릭하면 `AnalyticsService.getSalesSummary()`가 유효 주문(`PAID`, `PARTIAL_RETURNED`) 기준으로 5개 테이블을 조인·집계해 매장·카테고리·월별 주문 건수, 판매 수량, 총 매출액을 반환한다(`QRY-16`).
2. 관리자가 `발주 추천` 탭에서 조회 일수 `90`, 요일 번호 `5`(금요일)를 입력하고 **발주 추천 조회**를 클릭한다.
3. `AnalyticsService.getPatternReplenishmentRecommendations()`가 `WITH` CTE와 `ROW_NUMBER()` 윈도우 함수로 금요일 주류·생활용품 수요와 주력 성별, 안전재고 대비 권장 발주량을 산출해 반환한다(`QRY-17`).

**결과**: 읽기 전용 트랜잭션으로 데이터 변경 없이 최신 매출 집계와 금요일 패턴 기반 발주 추천 목록이 정확히 출력된다.

### SC-06. \[예외 상황\] 초과 반품 시도, 동시 예약 경합 및 제약조건 위반 시 롤백

* **사용자**: 고객(`CUSTOMER`) 및 매장 관리자(`MANAGER`)
* **상황**:
  * **(예외 1 — 잘못된 입력 / 업무 규칙 위반)**: 잔여 반품 가능 수량을 초과하는 `returnQty=999` 요청 또는 출발·도착 매장이 동일한(`fromStoreId=1, toStoreId=1`) 이송 요청
  * **(예외 2 — 동시 트랜잭션 경합)**: 특정 매장 상품의 가용 재고가 부족해지는 수량으로 두 사용자가 동시에 예약(`POST /api/cart-reservations`)을 요청하는 상황
  * **(예외 3 — 실행 중 중단과 롤백)**: 출발 매장의 가용 재고를 초과하는 수량(`transferQty=99999`) 이송 시도 또는 트랜잭션 중간 오류 발생
* **기대 동작**: 예외 발생 시 전체 트랜잭션이 즉시 `ROLLBACK`되어 반쯤 반영된 데이터가 남지 않으며, 동시 예약 요청 2건 중 행 잠금을 먼저 획득한 1건만 성공하고 나머지 1건은 재고 부족 예외로 차단되어야 한다.

**진행 흐름**

1. **(예외 1)** `ReturnService.createReturn()`이 `order_items` 행을 잠근 뒤 잔여 수량을 검증해 초과 요청을 차단·롤백하며, 동일 매장 이동은 서비스 검증 및 `CHECK (from_store_id <> to_store_id)` 제약조건으로 차단한다.
2. **(예외 2)** 트랜잭션 T1이 `SELECT ... FOR UPDATE`로 행 잠금을 선점해 `reserved_qty`를 갱신하고 커밋하는 동안 T2는 대기하며, 잠금 해제 후 진입한 T2는 갱신된 가용 재고를 읽어 부족 시 즉시 롤백된다.
3. **(예외 3)** 단일 `@Transactional` 범위 내에서 중간 예외가 발생하면 출발 차감·도착 증가·이력 저장이 모두 취소되어 이전 상태를 유지한다.

### UML 시퀀스 다이어그램 (트랜잭션 흐름: 사용자–응용 프로그램–DB)

#### 1) 장바구니 재고 예약 트랜잭션 (`SC-01`, `SC-06`)

```mermaid
sequenceDiagram
    autonumber
    actor User as 사용자 (Web Dashboard)
    participant Ctrl as CartReservationController
    participant Svc as CartReservationService
    participant DB as PostgreSQL 16

    User->>Ctrl: POST /api/cart-reservations (userId, storeId, productId, reserveQty, ttlMinutes)
    Ctrl->>Svc: reserve(request)
    Svc->>DB: BEGIN (@Transactional)
    Svc->>DB: QRY-02 SELECT stock_qty, reserved_qty FROM store_inventory ... FOR UPDATE
    DB-->>Svc: 행 잠금 획득 및 현재 재고 반환

    alt availableQty >= reserveQty (정상 예약)
        Svc->>DB: QRY-03 UPDATE store_inventory SET reserved_qty = reserved_qty + ?
        Svc->>DB: QRY-04 INSERT INTO cart_reservations (..., 'ACTIVE', ?) RETURNING reservation_id
        DB-->>Svc: reservationId 반환
        Svc->>DB: COMMIT
        Svc-->>Ctrl: {reservationId, status: "ACTIVE", reservedQty, expiresAt}
        Ctrl-->>User: HTTP 200 OK
    else availableQty < reserveQty (재고 부족 / 동시 경합 실패)
        Svc->>DB: ROLLBACK
        Svc-->>Ctrl: IllegalStateException (insufficient available stock)
        Ctrl-->>User: 오류 응답 (재고 및 예약 테이블 변경 없음)
    end
```

#### 2) 반품 승인 및 초과 반품 차단 트랜잭션 (`SC-04`, `SC-06`)

```mermaid
sequenceDiagram
    autonumber
    actor User as 매장 관리자 (Web Dashboard)
    participant Ctrl as ReturnController
    participant Svc as ReturnService
    participant DB as PostgreSQL 16

    User->>Ctrl: POST /api/returns (orderItemId, returnQty, reason)
    Ctrl->>Svc: createReturn(request)
    Svc->>DB: BEGIN (@Transactional)
    Svc->>DB: QRY-11 SELECT oi.*, o.store_id FROM order_items oi JOIN orders o ... FOR UPDATE OF oi
    DB-->>Svc: 주문 상세 행 잠금 및 원 구매 매장 반환
    Svc->>DB: QRY-12 SELECT COALESCE(SUM(return_qty), 0) FROM returns WHERE order_item_id=?
    DB-->>Svc: alreadyReturnedQty 반환

    alt returnQty <= (orderedQty - alreadyReturnedQty) (정상 반품)
        Svc->>DB: QRY-13 INSERT INTO returns (..., 'APPROVED', CURRENT_TIMESTAMP) RETURNING return_id
        Svc->>DB: QRY-14 UPDATE store_inventory SET stock_qty = stock_qty + ? WHERE store_id=? AND product_id=?
        Svc->>DB: QRY-15 UPDATE orders SET order_status = 'RETURNED' / 'PARTIAL_RETURNED'
        Svc->>DB: COMMIT
        Svc-->>Ctrl: {returnId, orderId, status: "APPROVED", refundAmount}
        Ctrl-->>User: HTTP 200 OK
    else returnQty > returnableQty (초과 반품 차단)
        Svc->>DB: ROLLBACK
        Svc-->>Ctrl: IllegalStateException (exceeds returnable quantity)
        Ctrl-->>User: 오류 응답 (returns/재고/주문상태 변경 없음)
    end
```

## 4. 시스템 구조

### 4.1 구성 요소

```text
[사용자 (브라우저)] ──HTTP/JSON──▶ [Web Dashboard (Leaflet GIS / Three.js 3D)] ──REST API──▶ [Spring Boot (Java 17 / JdbcTemplate)] ──PreparedStatement──▶ [PostgreSQL 16]
                                                                                                      │                                                       └─ 10 Tables (3NF)
                                                                                                      └── 예외 발생 시 @Transactional ROLLBACK, 오류 응답 반환
```

| 구성 요소 | 역할 | 사용 기술 |
| --- | --- | --- |
| 웹 대시보드 | 실시간 재고, 지도 관제(최단거리 이송), 3D 디지털 트윈 창고, 재고 작업, 매출 요약, 발주 추천 6개 탭 제공 | HTML5, CSS3, Vanilla JS (`Fetch API`), Leaflet, Three.js |
| 백엔드 응용 프로그램 | REST API 요청 처리, 입력값 검증, `@Transactional` 트랜잭션 경계 관리, `PreparedStatement` 기반 SQL 실행 | Java 17, Spring Boot 4.2.0, Spring Web, Spring JDBC (`JdbcTemplate`), HikariCP, Gradle |
| 관계형 데이터베이스 | 10개 업무 테이블 관리, PK·FK·UNIQUE·CHECK 무결성 보장, 행 잠금 동시성 제어, 복합 인덱스 6종 기반 조회 | PostgreSQL 16 (16.14), PostgreSQL JDBC Driver |

### 4.2 테이블 구성

| 테이블 | 설명 | 기본키 | 외래키 | 주요 제약조건 (UNIQUE, CHECK, NOT NULL) |
| --- | --- | --- | --- | --- |
| `users` | 고객 및 매장 관리자 회원 정보 | `user_id` | 없음 | `email UNIQUE NOT NULL`, `role CHECK IN ('CUSTOMER','MANAGER')`, `gender CHECK IN ('F','M','OTHER')` |
| `stores` | 오프라인 매장 및 중앙물류센터 정보 | `store_id` | 없음 | `store_name UNIQUE NOT NULL`, `region/address/phone NOT NULL`, `latitude CHECK (-90~90)`, `longitude CHECK (-180~180)` |
| `categories` | 상품 분류 및 주기적 구매 여부 | `category_id` | 없음 | `category_name UNIQUE NOT NULL`, `is_periodic NOT NULL DEFAULT FALSE` |
| `products` | 판매 상품 마스터 및 단가 | `product_id` | `category_id → categories(category_id)` | `product_name NOT NULL`, `unit_price CHECK (>= 0)` |
| `store_inventory` | 매장별·상품별 총 재고, 예약 수량, 안전 재고 | `inventory_id` | `store_id → stores(store_id)`, `product_id → products(product_id)` | `UNIQUE (store_id, product_id)`, `stock_qty >= 0`, `reserved_qty >= 0`, `safety_stock >= 0`, `CHECK (stock_qty >= reserved_qty)` |
| `stock_transfers` | 매장 간 재고 이동 이력 | `transfer_id` | `from_store_id → stores`, `to_store_id → stores`, `product_id → products` | `transfer_qty > 0`, `status CHECK IN ('PENDING','COMPLETED','FAILED')`, `CHECK (from_store_id <> to_store_id)` |
| `cart_reservations` | 고객 장바구니 재고 임시 예약 및 만료 이력 | `reservation_id` | `user_id → users(ON DELETE CASCADE)`, `store_id → stores`, `product_id → products` | `reserved_qty > 0`, `status CHECK IN ('ACTIVE','ORDERED','EXPIRED','CANCELLED')`, `expires_at NOT NULL` |
| `orders` | 고객 주문 헤더 | `order_id` | `user_id → users`, `store_id → stores` | `total_amount >= 0`, `order_status CHECK IN ('PENDING','PAID','CANCELLED','PARTIAL_RETURNED','RETURNED')` |
| `order_items` | 주문 내 개별 품목·수량·결제 금액 | `order_item_id` | `order_id → orders(ON DELETE CASCADE)`, `product_id → products` | `quantity > 0`, `unit_price >= 0`, `line_amount >= 0` |
| `returns` | 주문 상세 단위 반품 승인·이력 | `return_id` | `order_item_id → order_items(order_item_id)` | `return_qty > 0`, `reason NOT NULL`, `return_status CHECK IN ('REQUESTED','APPROVED','REJECTED')` |

* 정규화 수준: **3NF (제3정규형)**. 모든 비키 속성이 기본키에 완전 함수 종속이며 이행적 종속을 제거하기 위해 마스터 테이블과 트랜잭션 이력 테이블을 분리했습니다.

### 4.3 트랜잭션·동시성 처리

| 작업 | 트랜잭션 범위 (포함되는 질의 ID) | 격리 수준 · 잠금 방식 | 사용 이유 |
| --- | --- | --- | --- |
| 장바구니 재고 예약 | `QRY-02` ~ `QRY-04` | `READ COMMITTED` + 비관적 행 잠금(`SELECT ... FOR UPDATE`) | 동일 매장·상품에 동시 예약 요청 시 갱신 손실(Lost Update) 및 초과 예약 방지 |
| 만료 예약 일괄 해제 | `QRY-05` ~ `QRY-06` | `READ COMMITTED` + `UPDATE ... RETURNING` 원자적 상태 전이 | 만료 해제 중복 실행 시 이미 만료된 예약이 이중 차감되는 현상 방지 |
| 매장 간 재고 이동 | `QRY-07` ~ `QRY-10` | `READ COMMITTED` + `store_id ASC` 정렬 `FOR UPDATE` 행 잠금 | 출발 차감·도착 증가·이력 저장의 원자성 보장 및 역방향 동시 이동 교착 상태(Deadlock) 방지 |
| 반품 처리 및 재고 복구 | `QRY-11` ~ `QRY-15` | `READ COMMITTED` + `FOR UPDATE OF oi` 행 잠금 | 동일 주문 상세에 대한 동시 반품 시 주문 수량 초과 환불·재고 과다 복구 방지 |
| 실시간 조회 · GIS · 3D · 통계 분석 | `QRY-01`, `QRY-16`, `QRY-17`, `QRY-19` ~ `QRY-23` | `@Transactional(readOnly = true)` (`READ COMMITTED`) | 불필요한 쓰기 잠금 배제 및 일관된 스냅샷 읽기 제공 |

### 4.4 인덱스

| 인덱스 | 테이블(컬럼) | 사용하는 질의 ID | 이유 |
| --- | --- | --- | --- |
| `idx_orders_user_status_ordered_at` | `orders (user_id, order_status, ordered_at DESC)` | `QRY-18` | 특정 회원의 상태별 최근 주문 조회 시 전체 스캔 및 정렬 비용 제거 |
| `idx_orders_store_ordered_at` | `orders (store_id, ordered_at DESC)` | `QRY-16`, `QRY-17` | 매장별 기간 필터링 매출 요약 및 최근 N일 패턴 분석 속도 향상 |
| `idx_order_items_order_id` | `order_items (order_id)` | `QRY-15`, `QRY-16`, `QRY-17`, `QRY-18` | `orders`–`order_items` FK 조인 및 주문 전체 반품 여부 검사 최적화 |
| `idx_order_items_product_id` | `order_items (product_id)` | `QRY-16`, `QRY-17` | 상품별 판매 집계 및 패턴 분석 조인 성능 향상 |
| `idx_cart_reservations_status_expires_at` | `cart_reservations (status, expires_at)` | `QRY-05` | `status='ACTIVE' AND expires_at <= CURRENT_TIMESTAMP` 만료 대상 고속 탐색 |
| `idx_store_inventory_product_id` | `store_inventory (product_id)` | `QRY-01`, `QRY-17`, `QRY-21` | 상품 기준 전 지점 재고 조회, 최단거리 이송 탐색 및 발주 추천 조인 최적화 |

### 4.5 실행 환경과 초기화 절차

* 실행 환경: PostgreSQL 16 (16.14), Java 17, Spring Boot 4.2.0, Gradle Wrapper
* 스키마 및 인덱스 생성: `psql -h localhost -p 5432 -U postgres -d postgres -f sql/schema.sql`
* 초기 데이터 입력: `psql -h localhost -p 5432 -U postgres -d postgres -f sql/seed.sql`
* 프로그램 실행:

  ```powershell
  $env:SERVER_PORT="8080"
  $env:DB_HOST="localhost"
  $env:DB_PORT="5432"
  $env:DB_NAME="postgres"
  $env:DB_USERNAME="postgres"
  $env:DB_PASSWORD="<PostgreSQL_비밀번호>"
  $env:DB_MAX_POOL_SIZE="5"
  .\gradlew.bat bootRun
  ```

  실행 후 브라우저에서 `http://localhost:8080` 접속

## 5. 역할 분담

| 팀원 | 담당 |
| --- | --- |
| 이준민 (2022112032) | 1인 단독 프로젝트 전체 담당 (요구사항 분석, ERD 및 3NF 스키마 설계, 초기 데이터·인덱스 구축, Spring Boot REST API 및 트랜잭션 구현, 지도 관제·3D 창고 웹 대시보드 구현, 기능·예외·동시성·성능 테스트 및 학교 서버 배포) |