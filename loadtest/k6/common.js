import http from 'k6/http';
import { Counter, Trend } from 'k6/metrics';

const json = { headers: { 'Content-Type': 'application/json' } };
// 품절·중복(409)은 정해진 응답이므로 실패로 세지 않는다
http.setResponseCallback(http.expectedStatuses(200, 201, 409));

const counts = {
  accepted: new Counter('orders_accepted'), SOLD_OUT: new Counter('orders_sold_out'),
  ALREADY_RESERVED: new Counter('orders_duplicate'), error: new Counter('orders_error'),
};
const acceptedMs = new Trend('accepted_ms');
const rejectedMs = new Trend('rejected_ms');

export const summaryTrendStats = ['avg', 'med', 'p(95)', 'p(99)', 'max'];

export function createProduct(stock) {
  const res = http.post('http://product-api:8082/product', JSON.stringify({
    name: 'raggit 미니 PC', description: '부하 테스트용 가상 상품', price: 590000, stock,
  }), json);
  if (res.status !== 201) throw new Error(`상품 생성 실패: ${res.status}`);
  return { id: res.json('id') };
}

export function order(productId, userId) {
  const res = http.post('http://order-api:8083/order', JSON.stringify({
    userId, productId, shoppingAddress: 'Seoul', quantity: 1, totalPrice: 590000, status: 'PENDING',
  }), json);
  const code = res.status === 200 ? 'accepted' : res.status === 409 ? res.json('code') : 'error';
  (counts[code] || counts.error).add(1);
  if (code === 'accepted') acceptedMs.add(res.timings.duration);
  else if (res.status === 409) rejectedMs.add(res.timings.duration);
}

export function summary(data, name) {
  return {
    [`/results/${__ENV.OUT || name}.json`]:
      JSON.stringify({ productId: data.setup_data.id, metrics: data.metrics }, null, 2),
    stdout: `product ${data.setup_data.id}\n`,
  };
}
