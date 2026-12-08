#!/usr/bin/env python3
"""Verify Accounts and Billing through a running Phase 2 Compose stack."""

import http.cookiejar
import json
import os
import time
import urllib.parse
import urllib.request

from smoke import request

PORTAL = os.environ.get("SRI_PHASE2_PORTAL_URL", "http://localhost:8081").rstrip("/")
PASSWORD = os.environ.get("SRI_DEMO_PASSWORD", "SriCareDemo-2026")


def browser():
    jar = http.cookiejar.CookieJar()
    client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    return client, jar


def get(client, path, expected=200, headers=None):
    return request(client, PORTAL + path, headers=headers, expected=expected)


def write(client, path, body, token=None, expected=200):
    headers = {"Content-Type": "application/json", "Origin": PORTAL}
    if token:
        headers["X-CSRF-Token"] = token
    return request(client, PORTAL + path, json.dumps(body).encode(), headers, expected)


def csrf(client):
    return json.loads(get(client, "/api/auth/csrf"))["csrfToken"]


def sign_in(client, customer_id, token, expected=200, password=PASSWORD):
    return write(client, "/api/auth/login", {"identifier": customer_id, "password": password}, token, expected)


def main():
    primary, jar = browser()
    get(primary, "/api/bills", expected=401)
    get(primary, "/api/bills", expected=401, headers={"Authorization": "Bearer invalid"})
    get(primary, "/api/services", expected=401)
    get(primary, "/internal/jwks", expected=404)
    get(primary, "/bills/return?paymentId=example")

    anonymous_csrf = csrf(primary)
    anonymous_cookie = next(cookie.value for cookie in jar if cookie.name == "sri_session")
    sign_in(primary, "CUST-001", None, expected=403)
    sign_in(primary, "CUST-001", anonymous_csrf, expected=401, password="incorrect")
    sign_in(primary, "CUST-003", anonymous_csrf, expected=401)
    assert json.loads(sign_in(primary, "CUST-001", anonymous_csrf))["customerId"] == "CUST-001"
    session = next(cookie for cookie in jar if cookie.name == "sri_session")
    assert session.value != anonymous_cookie and session.path == "/api" and session.has_nonstandard_attr("HttpOnly")
    assert json.loads(get(primary, "/api/auth/me"))["customerId"] == "CUST-001"

    bill = next(item for item in json.loads(get(primary, "/api/bills")) if item["status"] == "UNPAID")
    bill_path = "/api/bills/" + bill["billId"]
    write(primary, bill_path + "/payments", {}, expected=403)
    write(primary, bill_path + "/payments", {}, anonymous_csrf, expected=403)
    assert json.loads(get(primary, bill_path))["status"] == "UNPAID"

    secondary, _ = browser()
    sign_in(secondary, "CUST-002", csrf(secondary))
    get(secondary, bill_path, expected=404)

    token = csrf(primary)
    payment = json.loads(write(primary, bill_path + "/payments", {}, token))
    payment_path = "/api/payments/" + payment["paymentId"]
    get(secondary, payment_path, expected=404)
    checkout = payment["checkoutUrl"]
    assert checkout.startswith(PORTAL + "/checkout/")
    with primary.open(checkout, timeout=10) as response:
        assert response.headers["Referrer-Policy"] == "same-origin"
        assert b"Approve payment" in response.read()
    checkout_form = urllib.parse.urlencode({"outcome": "CANCELLED"}).encode()
    request(primary, checkout, checkout_form,
            {"Content-Type": "application/x-www-form-urlencoded", "Origin": "https://example.invalid"}, expected=403)
    request(primary, checkout, checkout_form,
            {"Content-Type": "application/x-www-form-urlencoded", "Origin": PORTAL})
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        if json.loads(get(primary, payment_path))["status"] == "CANCELLED":
            break
        time.sleep(0.5)
    else:
        raise AssertionError("Checkout cancellation was not confirmed")

    assert json.loads(get(primary, "/api/auth/me"))["customerId"] == "CUST-001"
    write(primary, "/api/auth/logout", {}, expected=403)
    write(primary, "/api/auth/logout", {}, token, expected=204)
    get(primary, "/api/auth/me", expected=401)
    get(urllib.request.build_opener(), "/api/auth/me", expected=401,
        headers={"Cookie": "sri_session=" + session.value})
    print("Phase 2 sign-in, customer isolation, CSRF, checkout return, and session revocation passed.")


if __name__ == "__main__":
    main()
