#!/usr/bin/env python3
"""k6 시나리오를 돌리고, 끝난 뒤 DB에서 주문 수와 재고를 직접 세어 한 줄로 요약한다.

  python3 loadtest/run.py flash-sale OUT=sale-1 ORDERS=30000 BUYERS=25000 VUS=500 STOCK=1000
  python3 loadtest/run.py order-rate OUT=rate-300 RATE=300 DURATION=30s
"""
import json, pathlib, subprocess, sys, time

HERE = pathlib.Path(__file__).parent
COMPOSE = ["docker", "compose", "-f", str(HERE / "docker-compose.yml")]


def run(*args):
    return subprocess.run([*COMPOSE, *args], capture_output=True, text=True)


def sql(service, db, query):
    out = run("exec", "-T", service, "mysql", "-uroot", "-prootpassword", "-N", "-e", query, db)
    if out.returncode:
        sys.exit(out.stderr)
    return int(out.stdout.strip() or 0)


def lag():
    """컨슈머가 아직 처리하지 않은 메시지 수. 읽지 못하면 None."""
    out = run("exec", "-T", "kafka", "kafka-consumer-groups", "--bootstrap-server", "kafka:9092",
              "--describe", "--group", "product-group").stdout
    rows = [l.split() for l in out.splitlines() if " order-created " in l]
    if not rows:
        return None
    # 커밋 기록이 없는 파티션(CURRENT-OFFSET이 '-')은 끝 오프셋 전체가 밀린 것으로 본다
    return sum(int(r[5]) if r[5].isdigit() else int(r[4]) for r in rows)


scenario, params = sys.argv[1], dict(a.split("=", 1) for a in sys.argv[2:])
out_name = params.setdefault("OUT", scenario)
env = [x for k, v in params.items() for x in ("-e", f"{k}={v}")]
k6 = run("run", "--rm", "k6", "run", "--quiet", *env, f"/scripts/{scenario}.js")
ended = time.time()
if k6.returncode:
    sys.exit(k6.stdout + k6.stderr)

lag_at_end = lag()
while (now := lag()) != 0:
    if time.time() - ended > 300:
        sys.exit(f"5분 안에 컨슈머가 끝나지 않음 (lag={now})")
    time.sleep(1)
drain = time.time() - ended

path = HERE / "results" / f"{out_name}.json"
data = json.loads(path.read_text())
pid, m = data["productId"], data["metrics"]


def count(name):
    return int(m.get(name, {}).get("values", {}).get("count", 0))


def ms(name):
    v = m.get(name, {}).get("values")
    return v and {"p50": round(v["med"], 1), "p95": round(v["p(95)"], 1), "p99": round(v["p(99)"], 1)}


orders = f"from `order` where product_id={pid}"
reserved = f"from stock_reservation where product_id={pid}"
result = {
    "scenario": scenario, "params": params, "product": pid,
    "accepted": count("orders_accepted"), "sold_out": count("orders_sold_out"),
    "duplicate": count("orders_duplicate"), "error": count("orders_error"), "dropped": count("dropped_iterations"),
    "requests_per_s": round(m["iterations"]["values"]["rate"], 1),
    "accepted_ms": ms("accepted_ms"), "rejected_ms": ms("rejected_ms"),
    "orders_in_db": sql("order-db", "orderdb", f"select count(*) {orders}"),
    "buyers_in_db": sql("order-db", "orderdb", f"select count(distinct user_id) {orders}"),
    "stock_left": sql("product-db", "productdb", f"select stock from products where id={pid}"),
    "reservations": sql("product-db", "productdb", f"select count(*) {reserved}"),
    "unconfirmed": sql("product-db", "productdb", f"select count(*) {reserved} and status='RESERVED'"),
    "lag_at_end": lag_at_end, "drain_s": round(drain, 1),
}
path.write_text(json.dumps({"result": result, "k6": m}, indent=2, ensure_ascii=False))
print(json.dumps(result, ensure_ascii=False))
