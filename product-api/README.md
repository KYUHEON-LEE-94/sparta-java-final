# 상품 서비스

상품과 재고를 관리합니다. 재고 예약 방식은 `STOCK_STRATEGY` 환경 변수로 바꿉니다(`redis`, `conditional`, `pessimistic`). 전체 흐름은 [루트 README](../README.md#주문-한-건의-흐름)에 있습니다.

## 상품 등록과 조회

```bash
curl -X POST http://localhost:8082/product -H "Content-Type: application/json" -d '{"name": "raggit 미니 PC", "description": "가상 상품", "price": 590000, "stock": 1000}'
```

```bash
curl http://localhost:8082/product/1
```

Swagger: http://localhost:8082/swagger-ui/index.html
