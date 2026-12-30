import time
import json
import hashlib
import hmac
import requests

COINDCX_API_KEY = "ba7d3ad2846f03582c9024ad8407e82ac5b0c870e607f0fd"
COINDCX_API_SECRET = "de10c863eadc8c0ddc0d96da527cf4afc3db3efbf100ea228029f9887bff53ac"
PROXY_URL = "http://35.208.231.235:8000"
USER_AGENT = "RichieRich-Python/1.0"
TARGET_PAIR = "B-BTC_USDT"
MARGIN_CURRENCIES = ["INR", "USDT"]  # Checks both INR and USDT wallets


def signed_post(path: str, payload: dict):
    body = json.dumps(payload, separators=(",", ":"))
    sig = hmac.new(
        COINDCX_API_SECRET.strip().encode("utf-8"),
        body.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()
    headers = {
        "Content-Type": "application/json",
        "User-Agent": USER_AGENT,
        "X-AUTH-APIKEY": COINDCX_API_KEY.strip(),
        "X-AUTH-SIGNATURE": sig,
    }
    resp = requests.post(f"{PROXY_URL}{path}", data=body, headers=headers, timeout=15)
    resp.raise_for_status()
    return resp.json()


def has_open_position(pair: str | None = TARGET_PAIR) -> bool:
    payload = {
        "timestamp": int(time.time() * 1000),
        "page": "1",
        "size": "50",
        "margin_currency_short_name": MARGIN_CURRENCIES,
    }
    positions = signed_post("/exchange/v1/derivatives/futures/positions", payload)
    items = positions if isinstance(positions, list) else positions.get("data", [])

    for pos in items:
        if pair and pos.get("pair") != pair:
            continue
        size = abs(float(pos.get("active_pos") or pos.get("size") or pos.get("quantity") or 0))
        if size > 0:
            return True
    return False


def get_open_orders(pair: str | None = TARGET_PAIR) -> list[dict]:
    payload = {
        "timestamp": int(time.time() * 1000),
        "status": "open,partially_filled,initial",
        "page": "1",
        "size": "50",
        "margin_currency_short_name": MARGIN_CURRENCIES,
    }
    if pair:
        payload["pair"] = pair

    orders = signed_post("/exchange/v1/derivatives/futures/orders", payload)
    return orders if isinstance(orders, list) else orders.get("data", [])


def cancel_order(order_id: str) -> dict:
    payload = {"timestamp": int(time.time() * 1000), "id": order_id}
    return signed_post("/exchange/v1/derivatives/futures/orders/cancel", payload)


def cancel_open_orders_if_no_position(pair: str | None = TARGET_PAIR) -> None:
    if has_open_position(pair):
        print(f"[!] Open position detected for {pair or 'all pairs'}. Skipping order cancellation.")
        return

    open_orders = get_open_orders(pair)
    if not open_orders:
        print("[*] No open positions and no open orders found.")
        return

    for order in open_orders:
        order_id = order.get("id") or order.get("order_id")
        status = order.get("status")
        price = order.get("price")
        print(f"[*] Found order {order_id} | Status: {status} | Price: {price}")
        if order_id:
            res = cancel_order(order_id)
            print(f"[+] Cancelled order {order_id}: {res}")


if __name__ == "__main__":
    cancel_open_orders_if_no_position()