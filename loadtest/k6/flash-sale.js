// 선착순 오픈: 재고 STOCK대에 구매자 BUYERS명이 모두 ORDERS번 주문한다.
// BUYERS가 ORDERS보다 작으면 차이만큼은 같은 구매자의 중복 주문이다.
import exec from 'k6/execution';
import { createProduct, order, summary, summaryTrendStats } from './common.js';

const ORDERS = Number(__ENV.ORDERS || 30000);
const BUYERS = Number(__ENV.BUYERS || ORDERS);

export const options = {
  scenarios: {
    sale: { executor: 'shared-iterations', vus: Number(__ENV.VUS || 500), iterations: ORDERS, maxDuration: '5m' },
  },
  summaryTrendStats,
};

export const setup = () =>
  __ENV.PRODUCT_ID ? { id: Number(__ENV.PRODUCT_ID) } : createProduct(Number(__ENV.STOCK || 1000));

export default function ({ id }) {
  order(id, `shop-${exec.scenario.iterationInTest % BUYERS}`);
}

export const handleSummary = data => summary(data, 'flash-sale');
