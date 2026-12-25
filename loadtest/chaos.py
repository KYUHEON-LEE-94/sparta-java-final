#!/usr/bin/env python3
"""판매 중에 서버를 강제로 죽이고, 다시 켠 뒤 주문·예약·재고가 맞는지 DB와 Redis에서 직접 센다.

  python3 loadtest/chaos.py after              # 네 가지를 모두
  python3 loadtest/chaos.py after kafka-down   # 하나만

첫 인자는 결과 파일 이름에 붙는 표시다(before, after).
"""
import json, subprocess, sys, time

from pathlib import Path

HERE = Path(__file__).parent
COMPOSE = ["docker", "compose", "-f", str(HERE / "docker-compose.yml")]
WAIT = 120  # 복구를 기다리는 최대 시간(초)


def dc(*args, stdin=None, check=True):
    out = subprocess.run([*COMPOSE, *args], capture_output=True, text=True, input=stdin)
    if check and out.returncode:
        sys.exit(f"{' '.join(args)}\n{out.stdout}{out.stderr}")
    return out.stdout


def rows(service, db, query):
    return dc("exec", "-T", service, "mysql", "-uroot", "-prootpassword", "-N", "-e", query, db).split("\n")[:-1]


def web(path, data=None):
    args = ["-qO-", "-T", "5"]
    if data is not None:
        args += ["--header", "Content-Type: application/json", "--post-data", json.dumps(data)]
    return dc("exec", "-T", "web", "wget", *args, path)


def wait_up(service, port):
    for _ in range(60):
        if subprocess.run([*COMPOSE, "exec", "-T", "web", "wget", "-qO-", "-T", "2",
                           f"http://{service}:{port}/actuator/prometheus"], capture_output=True).returncode == 0:
            return
        time.sleep(1)
    sys.exit(f"{service}가 켜지지 않음")


def wait_kafka():
    while subprocess.run([*COMPOSE, "exec", "-T", "kafka", "kafka-topics", "--bootstrap-server", "kafka:9092", "--list"],
                         capture_output=True).returncode:
        time.sleep(1)


def create_product(stock):
    return json.loads(web("http://product-api:8082/product", {
        "name": "raggit 미니 PC", "description": "장애 실험용 가상 상품", "price": 590000, "stock": stock}))["id"]


def sale(pid, orders, vus=200):
    return subprocess.Popen([*COMPOSE, "run", "--rm", "k6", "run", "--quiet", "-e", f"PRODUCT_ID={pid}", "-e", f"ORDERS={orders}",
                             "-e", f"VUS={vus}", "-e", "OUT=chaos-k6", "/scripts/flash-sale.js"],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def finish(proc):
    out = proc.communicate()[0]
    if proc.returncode:
        sys.exit(out)
    path = HERE / "results" / "chaos-k6.json"
    m = json.loads(path.read_text())["metrics"]
    path.unlink()
    count = lambda n: int(m.get(n, {}).get("values", {}).get("count", 0))
    return {"accepted": count("orders_accepted"), "rejected": count("orders_sold_out"), "error": count("orders_error")}


def orders_of(pid):
    return int(rows("order-db", "orderdb", f"select count(*) from `order` where product_id={pid}")[0])


def wait_orders(pid, n):
    while orders_of(pid) < n:
        time.sleep(0.1)


def state(pid, stock):
    buyers = set(rows("order-db", "orderdb", f"select user_id from `order` where product_id={pid}"))
    held = dict(r.split("\t") for r in rows("product-db", "productdb",
                f"select user_id, status from stock_reservation where product_id={pid}"))
    left = int(rows("product-db", "productdb", f"select stock from products where id={pid}")[0])
    gate = dc("exec", "-T", "redis", "redis-cli", "get", f"stock:{pid}").strip()
    return {
        "orders": orders_of(pid), "stock_left": left, "redis_left": int(gate) if gate else None,
        "unconfirmed_orders": sum(held.get(b) != "CONFIRMED" for b in buyers),   # 주문은 있는데 확정되지 않음
        "orphan_reservations": len(set(held) - buyers),                           # 주문 없이 재고만 잡고 있음
        "stock_mismatch": stock - left - len(held),
        "redis_missing": left - int(gate) if gate else 0,                         # 재고가 있는데 품절로 거절될 수량
    }


def settle(pid, stock):
    """어긋난 값이 모두 0이 될 때까지, 최대 WAIT초 기다린다."""
    start = time.time()
    while True:
        s = state(pid, stock)
        ok = not any(s[k] for k in ("unconfirmed_orders", "orphan_reservations", "stock_mismatch", "redis_missing"))
        if ok or time.time() - start > WAIT:
            return {**s, "consistent": ok, "recovered_in_s": round(time.time() - start, 1) if ok else None}
        time.sleep(1)


def kafka_down():
    """Kafka가 꺼진 채로 판매하고, 주문 서버까지 죽었다 살아난다."""
    pid = create_product(1000)
    dc("stop", "-t", "5", "kafka")
    result = finish(sale(pid, 3000))
    dc("kill", "order-api")
    dc("start", "kafka", "order-api")
    wait_kafka()
    wait_up("order-api", 8083)
    return pid, 1000, result


def crash(service, port):
    pid = create_product(100000)
    proc = sale(pid, 20000)
    wait_orders(pid, 3000)
    dc("kill", service)
    time.sleep(2)
    dc("start", service)
    result = finish(proc)
    wait_up(service, port)
    return pid, 100000, result


def order_crash():
    """주문이 몰리는 중에 주문 서버를 강제 종료한다."""
    return crash("order-api", 8083)


def product_crash():
    """주문이 몰리는 중에 상품 서버를 강제 종료한다."""
    return crash("product-api", 8082)


def dead_letters():
    out = dc("exec", "-T", "kafka", "kafka-run-class", "kafka.tools.GetOffsetShell", "--broker-list", "kafka:9092",
             "--topic", "order-created.DLT", check=False)
    return sum(int(l.split(":")[2]) for l in out.splitlines() if l.startswith("order-created.DLT:"))


def bad_message():
    """읽을 수 없는 메시지를 모든 파티션에 넣은 뒤 판매한다."""
    pid = create_product(1000)
    for partition in range(3):
        dc("exec", "-T", "kafka", "kafka-console-producer", "--bootstrap-server", "kafka:9092", "--topic", "order-created",
           "--producer-property", "partitioner.class=org.apache.kafka.clients.producer.RoundRobinPartitioner",
           stdin="not json\n" * 4)
    result = finish(sale(pid, 3000))
    return pid, 1000, {**result, "dead_letters": dead_letters()}


SCENARIOS = {"kafka-down": kafka_down, "order-crash": order_crash, "product-crash": product_crash, "bad-message": bad_message}

if __name__ == "__main__":
    label, names = sys.argv[1], sys.argv[2:] or list(SCENARIOS)
    for name in names:
        pid, stock, k6 = SCENARIOS[name]()
        result = {"scenario": name, "version": label, "product": pid, "stock": stock, **k6, **settle(pid, stock)}
        (HERE / "results" / f"s3-{label}-{name}.json").write_text(json.dumps(result, indent=2, ensure_ascii=False))
        print(json.dumps(result, ensure_ascii=False), flush=True)
