#!/usr/bin/env python3
"""Verify roaming through the integrated portal on an isolated demo stack."""

import argparse
import http.cookiejar
import json
import os
import urllib.request

from smoke import request

PORTAL = os.environ.get("SRI_PHASE2_PORTAL_URL", "http://localhost:8081").rstrip("/")
PASSWORD = os.environ.get("SRI_DEMO_PASSWORD", "SriCareDemo-2026")
ROAMING = "/api/services/international-roaming"


def browser():
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def csrf(client):
    return json.loads(request(client, PORTAL + "/api/auth/csrf"))["csrfToken"]


def sign_in(customer):
    client = browser()
    request(client, PORTAL + "/api/auth/login", json.dumps({"identifier": customer, "password": PASSWORD}).encode(),
            {"Content-Type": "application/json", "X-CSRF-Token": csrf(client)})
    return client


def state(client):
    return next(item for item in json.loads(request(client, PORTAL + "/api/services"))
                if item["serviceId"] == "international-roaming")


def update(client, active, expected=200, with_csrf=True):
    headers = {"Content-Type": "application/json"}
    if with_csrf:
        headers["X-CSRF-Token"] = csrf(client)
    req = urllib.request.Request(PORTAL + ROAMING, data=json.dumps({"active": active}).encode(),
                                 method="PUT", headers=headers)
    try:
        with client.open(req, timeout=10) as response:
            assert response.status == expected
            return json.load(response)
    except urllib.error.HTTPError as error:
        if error.code != expected:
            raise
        return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("normal", "reject", "timeout-after-apply"), default="normal")
    args = parser.parse_args()

    anonymous = browser()
    request(anonymous, PORTAL + "/api/services", expected=401)
    request(anonymous, PORTAL + "/internal/subscribers/CUST-001/services/international-roaming", expected=404)
    first = sign_in("CUST-001")
    second = sign_in("CUST-002")
    assert state(first)["active"] is False and state(second)["active"] is False
    update(first, True, 403, with_csrf=False)
    assert state(first)["active"] is False

    if args.mode == "reject":
        update(first, True, 503)
        assert state(first)["active"] is False and state(first)["pendingActive"] is None
    else:
        if args.mode == "timeout-after-apply":
            pending = update(first, True, 202)
            assert pending["active"] is False and pending["pendingActive"] is True
            update(first, False, 409)
        assert update(first, True)["active"] is True
        assert state(first)["pendingActive"] is None and state(second)["active"] is False
        assert update(first, True)["active"] is True

        if args.mode == "timeout-after-apply":
            pending = update(first, False, 202)
            assert pending["active"] is True and pending["pendingActive"] is False
        assert update(first, False)["active"] is False
        assert state(first)["pendingActive"] is None

    print(f"Roaming {args.mode} check passed with customer isolation and CSRF protection.")


if __name__ == "__main__":
    main()
