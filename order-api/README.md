# 주문 서비스

재고 예약을 받은 주문만 저장합니다. 전체 흐름은 [루트 README](../README.md#주문-한-건의-흐름)에 있습니다.

## 주문 생성

금액과 상태는 서버가 정하므로 보내지 않습니다.

```bash
curl -X POST http://localhost:8083/order -H "Content-Type: application/json" -d '{"userId": "shop-1", "productId": 1, "shoppingAddress": "서울", "quantity": 1}'
```

| 응답 | 의미 |
|---|---|
| 200 | 주문 완료 |
| 409 `SOLD_OUT` / `ALREADY_RESERVED` / `LIMIT_EXCEEDED` | 품절 / 이미 주문함 / 수량 초과(한 번에 1개) |
| 404 `NOT_FOUND` | 없는 상품 |
| 503 `STOCK_UNAVAILABLE` | 상품 서비스에 연결할 수 없음 |

## 주문 조회

```bash
curl http://localhost:8083/order/4
```
