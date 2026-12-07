#!/usr/bin/env python3
"""Exercise the real HTTP demo through the running Compose stack."""
import http.cookiejar
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request

PORTAL = os.environ.get("SRI_PORTAL_URL", "http://localhost:8080")
SECRET = os.environ.get("SRI_SHARED_SECRET", "local-callback-secret-change-outside-demo")


def request(client, path, payload=None, headers=None, expected=200):
    url = path if path.startswith(("http://", "https://")) else PORTAL + path
    req = urllib.request.Request(url, data=payload, headers=headers or {})
    try:
        with client.open(req, timeout=10) as response:
            assert response.status == expected, (response.status, url)
            return response.read()
    except urllib.error.HTTPError as error:
        if error.code != expected:
            raise
        return error.read()


def sign_in(customer):
    client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    request(client, "/demo/login", urllib.parse.urlencode({"customer": customer}).encode(),
            {"Content-Type": "application/x-www-form-urlencoded", "Origin": PORTAL})
    return client


def read(client, path):
    return json.loads(request(client, path))


def start_payment(client, bill_id):
    return json.loads(request(client, f"/api/bills/{bill_id}/payments", b"", {"Origin": PORTAL}))


def finish(client, payment, outcome):
    checkout_url = payment["checkoutUrl"]
    assert checkout_url, payment
    request(client, checkout_url, urllib.parse.urlencode({"outcome": outcome}).encode(),
            {"Content-Type": "application/x-www-form-urlencoded"})
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        observed = read(client, "/api/payments/" + payment["paymentId"])
        if observed["status"] == outcome:
            return
        time.sleep(0.5)
    raise AssertionError(f"Expected {outcome} after polling: {observed}")


def main():
    anon = urllib.request.build_opener()
    request(anon, "/api/bills", expected=401)
    primary = sign_in("CUST-001")
    secondary = sign_in("CUST-002")
    history = read(primary, "/api/bills")
    assert any(bill["period"] == "2026-11" and bill["status"] == "PAID" for bill in history)
    headers = {"X-Sri-Secret": SECRET, "Content-Type": "application/json"}
    period = os.environ.get("SRI_SMOKE_PERIOD", "2027-01")
    data = json.dumps({"period": period, "count": 2}).encode()
    request(anon, "/demo/bill-runs", data, headers)
    assert json.loads(request(anon, "/demo/bill-runs", data, headers))["created"] == 0
    bill = next(item for item in read(primary, "/api/bills") if item["period"] == period)
    assert bill["status"] == "UNPAID", "Use a fresh SRI_SMOKE_PERIOD for a new smoke run"
    bill_id = bill["billId"]
    request(secondary, "/api/bills/" + bill_id, expected=404)
    for outcome in ("FAILED", "CANCELLED", "SUCCEEDED"):
        payment = start_payment(primary, bill_id)
        assert start_payment(primary, bill_id)["paymentId"] == payment["paymentId"]
        request(secondary, "/api/payments/" + payment["paymentId"], expected=404)
        finish(primary, payment, outcome)
    assert read(primary, "/api/bills/" + bill_id)["status"] == "PAID"
    request(primary, f"/api/bills/{bill_id}/payments", b"", expected=409)
    print("Billing, access control, repeated bill run, checkout idempotency, and all three payment outcomes passed.")


if __name__ == "__main__":
    main()
