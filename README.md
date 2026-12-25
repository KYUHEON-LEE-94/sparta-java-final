# 선착순 주문 시스템

주문이 한꺼번에 몰려도 **준비한 수량만 정확히 파는** 주문 시스템입니다. Spring Boot 서비스를 주문과 상품으로 나누고 Kafka, Redis, MySQL로 연결했습니다.

부트캠프 최종 과제로 만든 이커머스 MSA를, 부하 테스트로 문제를 재현하고 고치는 방식으로 개선하고 있습니다.

> **가상 시나리오**: 소상공인 AI 도입 지원사업으로 [raggit](https://github.com/KYUHEON-LEE-94/raggit-showcase) 미니 PC 1,000대를 선착순 판매합니다. 실제 지원사업이나 판매가 아닙니다.

## 무엇이 달라졌나

| 상황 | 개선 전 | 개선 후 |
|---|---|---|
| 재고보다 많은 주문이 몰림 | 재고 100개에 1,000건 접수, **900건 초과 판매** | 1,000대에 30,000건을 신청해도 **초과 판매 0건** |
| 판매 중 Kafka가 꺼짐 | 저장된 주문 1,000건이 고객에게는 오류로 응답되고, 재고도 확정되지 않음 | 정상 접수 후 1,000건 모두 확정 |
| 판매 중 주문 서버가 죽음 | 주문 없이 묶인 재고 199대 | 자동으로 되돌려 0대 |
| 읽을 수 없는 메시지가 들어옴 | 메시지 처리가 멈춤 | 따로 보관하고 계속 처리 |

재고를 확인하는 세 방식을 같은 부하(신청 30,000건, 동시 500명)로 비교해 Redis 방식을 골랐습니다. 품절 요청이 DB까지 가지 않아, 초당 처리량이 DB 락 방식의 약 1.8배(4,825 → 8,548건)였습니다.

수치는 노트북 한 대의 Docker에서 잰 값이라 방식끼리 비교하는 용도로만 봐야 합니다. 측정 조건과 한계는 [loadtest/README.md](loadtest/README.md)에 있습니다.

## 주문 한 건의 흐름

```mermaid
sequenceDiagram
    actor C as 구매자
    participant O as 주문 서비스
    participant P as 상품 서비스
    participant R as Redis
    participant K as Kafka

    C->>O: 주문
    O->>P: 1. 재고 예약 요청
    P->>R: 품절·중복 확인
    alt 품절이거나 이미 주문함
        R-->>P: 거절
        P-->>O: 409
        O-->>C: 품절 / 이미 주문한 상품
    else 살 수 있음
        R-->>P: 통과
        Note over P: 2. DB에서 재고를 줄이고 예약 저장
        P-->>O: 예약 번호, 가격
        Note over O: 3. 주문 + 보낼 메시지를<br/>한 트랜잭션으로 저장
        O-->>C: 주문 완료
        O->>K: 4. 주문 메시지 (따로 도는 작업)
        K->>P: 5. 예약 확정
    end
```

중간에 서버가 죽으면 다음이 복구합니다.

| 멈춘 지점 | 복구 방법 |
|---|---|
| 재고만 예약되고 주문이 저장되지 않음 | 상품 서비스가 2분 지난 예약을 주문 서비스에 물어보고 재고를 되돌림 |
| 주문은 저장됐지만 메시지를 보내지 못함 | 메시지가 DB에 남아 있어 다시 보냄 (아웃박스) |
| 메시지를 받았지만 처리에 실패함 | 6번 다시 시도한 뒤 `order-created.DLT`에 보관 |
| Redis 재고가 실제보다 적어짐 | DB 재고로 다시 채움 |

### 핵심 설계

- **최종 기준은 DB입니다.** Redis는 살 수 없는 요청을 빨리 거르는 역할만 합니다. Redis 데이터가 사라지거나 틀려도 DB의 조건부 UPDATE와 유니크 제약이 초과 판매와 중복 구매를 막습니다.
- **예약 하나의 결말은 하나뿐입니다.** "주문됨"과 "포기됨" 중 먼저 기록된 것만 남습니다. 그래서 재고를 되돌리는 순간 늦은 주문이 저장돼도 초과 판매가 나지 않습니다.
- **같은 메시지가 두 번 와도 결과가 같습니다.** 아웃박스는 같은 메시지를 다시 보낼 수 있기 때문입니다.

## 실행

Docker만 있으면 됩니다.

```bash
docker compose -f loadtest/docker-compose.yml up -d --build
```

http://localhost:18080 에서 판매를 열고 주문을 몰아 보내며 결과를 볼 수 있습니다.

```bash
loadtest/test.sh order-api
```

```bash
loadtest/test.sh product-api
```

테스트 38개가 실제 MySQL과 Redis를 띄워 동시 주문, 중복 주문, 장애 복구를 확인합니다. 부하 테스트와 장애 실험 명령은 [loadtest/README.md](loadtest/README.md)에 있습니다.

## 코드 위치

| 보고 싶은 것 | 위치 |
|---|---|
| 재고 예약과 세 방식 | [product-api/.../reservation](product-api/src/main/java/com/ecommerce/product/reservation) |
| 주문 저장과 실패 처리 | [OrderService](order-api/src/main/java/com/ecommerce/order/service/OrderService.java), [OrderWriter](order-api/src/main/java/com/ecommerce/order/service/OrderWriter.java) |
| 아웃박스 | [Outbox](order-api/src/main/java/com/ecommerce/order/outbox/Outbox.java) |
| 재시도와 DLT | [KafkaConsumerConfig](product-api/src/main/java/com/ecommerce/product/config/KafkaConsumerConfig.java) |
| 동시성·복구 테스트 | [ReservationTestBase](product-api/src/test/java/com/ecommerce/product/reservation/ReservationTestBase.java), [OrderRecoveryTest](order-api/src/test/java/com/ecommerce/order/OrderRecoveryTest.java) |
| 부하 테스트와 장애 실험 | [loadtest](loadtest) |

## 남은 과제

- 서버가 꺼져 있는 동안 들어온 주문은 오류로 응답합니다. 서버 확장, 대기열, 캐시를 추가할 예정입니다.
- 확장한 구성에서 부하 중 장애 실험을 다시 할 예정입니다.

## 전체 구성

[docker-compose.yaml](docker-compose.yaml)에는 게이트웨이, 사용자 서비스, 로그·모니터링까지 있습니다.

| 구성 요소 | 역할 | 포트 |
|---|---|---|
| `gateway-service` | API 게이트웨이, JWT 인증 | 8081 |
| `product-api` / `order-api` / `user-api` | 상품 / 주문 / 사용자 | 8082 / 8083 / 8084 |
| `product-db` / `order-db` / `user-db` | 서비스별 MySQL | 3306 / 3307 / 3308 |
| `eureka-server` | 서비스 등록 | 8761 |
| `kafka`, `zookeeper` | 메시지 | 9093, 2181 |
| `redis` | 재고 확인, 캐시 | 6379 |
| `elasticsearch`, `logstash`, `kibana` | 로그 수집과 조회 | 9200, 5001, 5601 |
| `prometheus`, `grafana` | 지표 수집과 화면 | 9090, 3000 |
| `zipkin` | 요청 추적 | 9411 |

```bash
docker compose up -d --build
```

컨테이너가 17개라 메모리를 많이 씁니다. 부하 테스트 구성은 먼저 멈추세요. 게이트웨이는 모든 API에 토큰을 요구하고, 토큰은 코드에 고정된 테스트 계정(`AuthController`)으로 받습니다.

```bash
TOKEN=$(curl -s -X POST http://localhost:8081/auth/login -H "Content-Type: application/json" -d '{"email": "test@example.com", "password": "password"}' | sed 's/.*"accessToken":"\([^"]*\)".*/\1/')
```

```bash
curl http://localhost:8081/product -H "Authorization: Bearer $TOKEN"
```

### 지표

각 서비스의 `/actuator/prometheus`에서 볼 수 있습니다. 주문 흐름에서 볼 만한 지표는 다음과 같습니다.

| 지표 | 의미 |
|---|---|
| `order_create_success_total` | 접수된 주문 |
| `order_create_rejected_total{reason}` | 거절된 주문. `SOLD_OUT`(품절), `ALREADY_RESERVED`(중복) 등 |
| `order_create_failure_total` | 오류로 실패한 주문 |
| `order_outbox_pending` | 아직 Kafka로 보내지 못한 메시지 |
| `stock_reservation_confirmed_total` | 확정된 예약 |
| `stock_reservation_released_total` | 취소돼 재고로 돌아간 예약 |
| `stock_gate_reset_total` | Redis 재고를 DB 값으로 다시 채운 횟수 |

메서드에 `@TimedMetric("이름")`을 붙이면 `이름_success_total`, `이름_failure_total`, `이름_duration_seconds`가 자동으로 생깁니다.
