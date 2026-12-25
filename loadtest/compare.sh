#!/bin/sh
# 재고 예약 방식 세 가지를 같은 부하로 비교한다. 시간에 따른 컴퓨터 상태 차이를 줄이려고 순서를 뒤집어 두 바퀴 돈다.
set -e
cd "$(dirname "$0")/.."
compose="docker compose -f loadtest/docker-compose.yml"
load="ORDERS=30000 BUYERS=25000 VUS=500 STOCK=1000"
round=1
for order in "pessimistic conditional redis" "redis conditional pessimistic"; do
  for s in $order; do
    STOCK_STRATEGY=$s $compose up -d product-api >/dev/null 2>&1
    until $compose exec -T web wget -qO- http://product-api:8082/actuator/health >/dev/null 2>&1; do sleep 2; done
    python3 loadtest/run.py flash-sale OUT=warmup $load >/dev/null
    for n in 1 2 3; do python3 loadtest/run.py flash-sale OUT=s2-$s-$round-$n $load; done
  done
  round=2
done
rm -f loadtest/results/warmup.json
