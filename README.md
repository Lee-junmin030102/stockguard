# StockGuard — 실시간 매장 재고 · 물류 관제 시스템

다지점 매장의 재고 불균형과 동시 주문 시 발생하는 초과 판매(Overselling) 문제를 해결하기 위해 설계한 **PostgreSQL 16 + Spring Boot** 기반 실시간 재고·물류 관제 플랫폼입니다.
총 재고와 장바구니 예약 수량을 분리한 3NF 스키마와 `SELECT ... FOR UPDATE` 행 잠금 트랜잭션으로 데이터 무결성을 보장하며, **Leaflet GIS 최단거리 이송 추천**, **Three.js 3D 디지털 트윈 창고**, **요일·성별 패턴 기반 발주 추천** 기능을 하나의 관제 웹으로 통합했습니다.

---

## 1. 실행 환경

| 구분 | 버전 / 사양 |
| :--- | :--- |
| **Database** | PostgreSQL 16 (실습 서버 16.14 검증) |
| **Language** | Java 17 (`build.gradle` Toolchain 기준) |
| **Backend Framework** | Spring Boot 4.2.0 (Spring WebMVC, Spring JDBC, HikariCP) |
| **Build Tool** | Gradle (Gradle Wrapper `./gradlew`, `.\gradlew.bat` 포함) |
| **Frontend** | HTML5 / CSS3 / Vanilla JavaScript, Leaflet (GIS 지도), Three.js (3D 창고) |

---

## 2. 실행 절차

프로젝트 최상위 폴더에서 아래 명령어를 순서대로 복사해 실행하면 됩니다.

### 1) 스키마 생성 (테이블 · 제약조건 · 인덱스)

```bash
psql -h localhost -p 5432 -U postgres -d postgres -f sql/schema.sql
```

### 2) 초기 가상 데이터 입력

```bash
psql -h localhost -p 5432 -U postgres -d postgres -f sql/seed.sql
```

### 3) 접속 정보 설정 (`.env` 또는 환경변수)

`.env.example`을 참고하여 DB 접속 정보를 환경변수로 설정합니다. (`src/main/resources/application.yml`과 동일한 변수명을 사용하며, 실제 비밀번호는 저장소에 포함하지 않습니다.)

**Windows (PowerShell):**

```powershell
$env:SERVER_PORT="8080"
$env:DB_HOST="localhost"
$env:DB_PORT="5432"
$env:DB_NAME="postgres"
$env:DB_USERNAME="postgres"
$env:DB_PASSWORD="여기에_DB_비밀번호_입력"
$env:DB_MAX_POOL_SIZE="5"
```

**Linux / macOS (Bash):**

```bash
export SERVER_PORT=8080
export DB_HOST=localhost
export DB_PORT=5432
export DB_NAME=postgres
export DB_USERNAME=postgres
read -s -p "DB 비밀번호 입력: " DB_PASSWORD && echo ""
export DB_PASSWORD
export DB_MAX_POOL_SIZE=5
```

### 4) 프로그램 실행

**Windows (PowerShell):**

```powershell
.\gradlew.bat bootRun
```

**Linux / macOS (Bash):**

```bash
./gradlew bootRun
```

실행 후 브라우저에서 `http://localhost:8080`으로 접속합니다.

---

## 3. 시연 상황별 실행 방법 및 결과 검증

시연 영상에서는 웹 대시보드의 6개 핵심 모듈을 순차적으로 시연했으며, 4가지 필수 검증 상황은 아래 절차로 재현할 수 있습니다.

### 1) 정상 실행과 결과 검증 (시연 영상 0:06 ~ 6:42)

* **실시간 재고 조회 (`실시간 재고` 탭):** 매장 ID(`1`, `2`, `3` 또는 빈칸 전체)를 입력하고 `재고 조회`를 클릭해 총 재고(`stock_qty`), 예약 수량(`reserved_qty`), 판매 가능 수량(`available_qty`)을 확인합니다.
* **지도 관제 & 최단거리 원클릭 이송 (`지도 관제` 탭):** 빨간 경고 핀이 표시된 `강남1호점`의 부족 품목(`라거 맥주 500ml`)에서 `최단거리 경로 보기` 클릭 -> `중앙물류센터 -> 강남1호점 (12.99 km)` 경로 및 권장 이송 수량(5개) 확인 -> `원클릭 긴급 이송 실행` 클릭 시 안전재고 미만 품목 합계가 `9건 -> 8건`으로 즉시 갱신됩니다.
* **3D 디지털 트윈 창고 (`3D 창고` 탭):** `천연 탄산수 500ml` 선택 후 `즉시 예약 실행`(5개) 클릭 시 가용 재고가 `120 -> 115`로 감소하고 초록 박스 위에 노란 예약 박스가 생성됩니다. 빨간 경고 상품에서 `최단거리 긴급 보충` 클릭 시 경고등이 꺼지며 초록 정상 박스로 복구됩니다.
* **재고 트랜잭션 작업 (`재고 작업` 탭):**
  * 장바구니 예약: `userId=1, storeId=1, productId=1, reserveQty=1, ttlMinutes=15` -> `예약 실행` (`HTTP 200`, `status: ACTIVE`)
  * 매장 간 이송: `fromStoreId=4, toStoreId=2, productId=1, transferQty=1` -> `재고 이동 실행` (`HTTP 200`, `status: COMPLETED`)
  * 반품 처리: `orderItemId=1, returnQty=1, reason="단순 변심"` -> `반품 실행` (`HTTP 200`, `status: APPROVED`)
* **매출 요약 & 발주 추천 (`매출 요약`, `발주 추천` 탭):** `매출 새로고침`으로 매장·카테고리·월별 매출을 조회하고, `발주 추천`에서 요일 번호 `5`(금요일)를 입력해 주류 수요 기반 권장 발주량을 확인합니다.

### 2) 동시 트랜잭션 (행 잠금 및 갱신 손실 방지)

동일 매장·상품에 두 개의 예약 요청을 동시에 전송하면 `CartReservationService.reserve()`의 `SELECT ... FOR UPDATE` 비관적 행 잠금으로 순차 처리되어 초과 판매(Lost Update)를 방지합니다. 매장 간 역방향 동시 이송 역시 `StockTransferService.transfer()`에서 `ORDER BY store_id ASC FOR UPDATE`로 잠금 순서를 고정해 교착 상태(Deadlock)를 예방합니다.

```bash
# 터미널 2개에서 동시에 실행 (또는 백그라운드 동시 요청)
curl -X POST http://localhost:8080/api/cart-reservations \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"storeId":1,"productId":1,"reserveQty":20,"ttlMinutes":15}' &
curl -X POST http://localhost:8080/api/cart-reservations \
  -H "Content-Type: application/json" \
  -d '{"userId":2,"storeId":1,"productId":1,"reserveQty":20,"ttlMinutes":15}' &
wait
```

* **검증 결과:** 가용 재고가 25개인 경우 행 잠금을 먼저 획득한 첫 번째 트랜잭션만 성공(`HTTP 200`, `ACTIVE`)하고, 잠금 해제 후 진입한 두 번째 트랜잭션은 `IllegalStateException (insufficient available stock)`으로 거부·롤백됩니다.

### 3) 잘못된 입력 (예외 처리 및 DB 제약조건 방어)

음수 수량, 출발·도착 매장 동일 지정, 또는 주문 수량을 초과하는 반품 요청을 보내 예외 방어를 확인합니다.

```bash
# 예시 1: 예약 수량이 0 이하인 잘못된 입력
curl -X POST http://localhost:8080/api/cart-reservations \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"storeId":1,"productId":1,"reserveQty":-3,"ttlMinutes":15}'

# 예시 2: 출발 매장과 도착 매장이 동일한 이송 요청
curl -X POST http://localhost:8080/api/stock-transfers \
  -H "Content-Type: application/json" \
  -d '{"fromStoreId":1,"toStoreId":1,"productId":1,"transferQty":5,"memo":"잘못된 입력 테스트"}'

# 예시 3: 주문 수량을 초과하는 중복/초과 반품 요청
curl -X POST http://localhost:8080/api/returns \
  -H "Content-Type: application/json" \
  -d '{"orderItemId":1,"returnQty":999,"reason":"초과 반품 테스트"}'
```

* **검증 결과:** 서비스 입력 검증(`IllegalArgumentException` / `IllegalStateException`)과 PostgreSQL `CHECK` 제약조건(`chk_different_stores`, `chk_stock_ge_reserved`)에 의해 요청이 차단·롤백되며 DB 재고는 변경되지 않습니다.

### 4) 실행 중 중단과 롤백 (ACID 원자성 검증)

매장 간 이송(`POST /api/stock-transfers`)은 출발 매장 차감 -> 도착 매장 증가 -> `stock_transfers` 이력 기록을 단일 `@Transactional` 범위로 묶어 처리합니다.

```bash
# 예시 1: 존재하지 않는 도착 매장(storeId=999)으로 이송 시도
curl -X POST http://localhost:8080/api/stock-transfers \
  -H "Content-Type: application/json" \
  -d '{"fromStoreId":4,"toStoreId":999,"productId":1,"transferQty":10,"memo":"롤백 테스트"}'

# 예시 2: 출발 매장(1)의 가용 재고를 초과하는 수량으로 이송 시도
curl -X POST http://localhost:8080/api/stock-transfers \
  -H "Content-Type: application/json" \
  -d '{"fromStoreId":1,"toStoreId":2,"productId":1,"transferQty":99999,"memo":"가용 재고 초과 롤백 테스트"}'
```

* **검증 결과:** 작업 도중 예외가 발생하면 전체 트랜잭션이 즉시 `ROLLBACK`되어 출발 매장 차감, 도착 매장 증가, 이력 테이블(`stock_transfers`) 모두 반영되지 않고 이전 상태를 유지합니다.

---

## 4. 시연 동영상 링크

* **YouTube 시연 영상:** <https://youtu.be/z54P17ZlH_4>
