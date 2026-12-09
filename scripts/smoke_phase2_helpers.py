"""Shared HTTP helpers for the integrated portal smoke checks."""

import http.cookiejar
import json
import os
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
