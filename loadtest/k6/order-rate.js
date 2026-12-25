// 처리량: 초당 RATE건을 DURATION 동안 일정하게 주문한다. 재고가 넉넉해 모두 접수된다.
import exec from 'k6/execution';
import { createProduct, order, summary, summaryTrendStats } from './common.js';

export const options = {
  scenarios: {
    orders: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 100), timeUnit: '1s', duration: __ENV.DURATION || '30s',
      preAllocatedVUs: 200, maxVUs: 1000,
    },
  },
  summaryTrendStats,
};

export const setup = () => createProduct(100000000);

export default function ({ id }) {
  order(id, `shop-${exec.scenario.iterationInTest}`);
}

export const handleSummary = data => summary(data, 'order-rate');
