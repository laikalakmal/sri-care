#!/usr/bin/env python3
"""Exercise account self-service on a fresh, isolated demo volume."""

import argparse
import concurrent.futures
import http.cookiejar
import json
import os
from pathlib import Path
import subprocess
import urllib.error
import urllib.request

from smoke import request

PORTAL = os.environ.get("SRI_PHASE2_PORTAL_URL", "http://localhost:8081").rstrip("/")
PASSWORD = "Phase3Demo-First!"
CHANGED = "Phase3Demo-Second!"
RECOVERED = "Phase3Demo-Third!"
ROOT = Path(__file__).resolve().parent.parent


def client():
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def get(browser, path, expected=200):
    return request(browser, PORTAL + path, expected=expected)


def post(browser, path, body, expected=200):
    csrf = json.loads(get(browser, "/api/auth/csrf"))["csrfToken"]
    return request(browser, PORTAL + "/api/auth" + path, json.dumps(body).encode(),
                   {"Content-Type": "application/json", "X-CSRF-Token": csrf}, expected)


def begin(browser, purpose, number):
    return json.loads(post(browser, purpose + "/start", {"phoneNumber": number}, 202))


def code(browser, challenge):
    return json.loads(get(browser, "/api/demo/sms/" + challenge["requestId"]))["code"]


def payload(challenge, sms, password):
    return {"requestId": challenge["requestId"], "code": sms, "password": password}


def login(browser, password, expected=200):
    return post(browser, "/login", {"identifier": "CUST-003", "password": password}, expected)


def race_registration(browser, challenge, sms):
    body = json.dumps(payload(challenge, sms, PASSWORD)).encode()
    csrf = json.loads(get(browser, "/api/auth/csrf"))["csrfToken"]

    def submit():
        req = urllib.request.Request(PORTAL + "/api/auth/register/complete", data=body,
                                     headers={"Content-Type": "application/json", "X-CSRF-Token": csrf})
        try:
            with browser.open(req, timeout=10) as result:
                return result.status
        except urllib.error.HTTPError as error:
            return error.code

    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        assert sorted(pool.map(lambda _: submit(), range(2))) == [204, 400]


def restart_accounts():
    compose = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml"]
    subprocess.run([*compose, "restart", "--no-deps", "accounts"], cwd=ROOT, check=True, timeout=45)
    subprocess.run([*compose, "up", "--no-deps", "--no-build", "-d", "--wait", "--wait-timeout", "40", "accounts"],
                   cwd=ROOT, check=True, timeout=55)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--exercise-restart", action="store_true",
                        help="Restart Accounts after issuing a recovery code")
    args = parser.parse_args()
    register = "/register"
    recover = "/password/reset"
    first = client()
    other = client()
    unknown = begin(other, register, "+94000000999")
    get(other, "/api/demo/sms/" + unknown["requestId"], 404)
    challenge = begin(first, register, "000 000 0003")
    assert challenge.keys() == unknown.keys() and challenge["message"] == unknown["message"]
    assert begin(first, register, "+94000000003") == challenge
    sms = code(first, challenge)
    get(other, "/api/demo/sms/" + challenge["requestId"], 404)
    post(first, recover + "/complete", payload(challenge, sms, PASSWORD), 400)
    race_registration(first, challenge, sms)
    phone_login = {"identifier": "000 000 0003", "password": PASSWORD}
    assert json.loads(post(first, "/login", phone_login))["customerId"] == "CUST-003"
    login(other, PASSWORD)

    post(first, "/password/change", {"currentPassword": "wrong", "password": CHANGED}, 400)
    post(first, "/password/change", {"currentPassword": PASSWORD, "password": CHANGED}, 204)
    get(first, "/api/auth/me", 401)
    get(other, "/api/auth/me", 401)
    login(first, PASSWORD, 401)
    login(first, CHANGED)

    recovery_client = client()
    recovery = begin(recovery_client, recover, "+94000000003")
    sms = code(recovery_client, recovery)
    if args.exercise_restart:
        restart_accounts()
        assert code(recovery_client, recovery) == sms
        assert json.loads(get(first, "/api/auth/me"))["customerId"] == "CUST-003"
        print("Recovery challenge and browser session survived the Accounts restart.")
    request_data = payload(recovery, sms, RECOVERED)
    post(recovery_client, recover + "/complete", request_data, 204)
    post(recovery_client, recover + "/complete", request_data, 400)
    get(first, "/api/auth/me", 401)
    login(other, CHANGED, 401)
    login(other, RECOVERED)

    limit_client = client()
    attempt = begin(limit_client, recover, "+94000000002")
    current_code = code(limit_client, attempt)
    wrong = "000000" if current_code != "000000" else "000001"
    for _ in range(5):
        post(limit_client, recover + "/complete", payload(attempt, wrong, RECOVERED), 400)
    post(limit_client, recover + "/complete", payload(attempt, current_code, RECOVERED), 400)
    get(limit_client, "/api/demo/sms/" + attempt["requestId"], 404)
    print("Registration race, inbox isolation, password change, recovery, session revocation and attempt limit passed.")


if __name__ == "__main__":
    main()
