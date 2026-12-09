#!/usr/bin/env python3
"""Verify Telco provisioning, customer isolation, and persisted alert delivery."""
import argparse
import json
from pathlib import Path
import subprocess
import sys
import time
import urllib.error
import urllib.request

from smoke_phase2_helpers import PORTAL, browser, csrf, get, sign_in

SERVICE = "/api/services/international-roaming"
ALERTS = "/api/alerts"
ROOT = Path(__file__).resolve().parent.parent
COMPOSE = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml"]


def compose(*parameters, timeout=45):
    return subprocess.check_output([*COMPOSE, *parameters], text=True, cwd=ROOT, timeout=timeout).strip()


def state(client):
    return next(item for item in json.loads(get(client, "/api/services"))
                if item["serviceId"] == "international-roaming")


def change(client, active, expected=200, with_csrf=True):
    headers = {"Content-Type": "application/json"}
    if with_csrf:
        headers["X-CSRF-Token"] = csrf(client)
    req = urllib.request.Request(PORTAL + SERVICE, method="PUT", headers=headers,
                                 data=json.dumps({"active": active}).encode())
    try:
        with client.open(req, timeout=12) as reply:
            assert reply.status == expected, reply.status
            return json.load(reply)
    except urllib.error.HTTPError as response:
        if response.code != expected:
            raise
        return response.read()


def expect_alert(primary, secondary, event_id, message):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        records = json.loads(get(primary, ALERTS))
        deliveries = [item for item in records if item["eventId"] == event_id]
        rows = {(item["channel"], item["status"], item["message"]) for item in deliveries}
        expected = {(channel, "SENT", message) for channel in ("EMAIL", "SMS", "PUSH")}
        if rows == expected:
            assert len(deliveries) == 3 and all(item["receivedAt"] for item in deliveries)
            assert all(item["eventId"] != event_id for item in json.loads(get(secondary, ALERTS)))
            return
        time.sleep(1)
    raise AssertionError(f"Expected all three channel deliveries for {event_id}, got {deliveries!r}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--exercise-outage", action="store_true",
                        help="Stop and restart the provisioning mock during the test")
    args = parser.parse_args()
    anonymous, _ = browser()
    get(anonymous, "/api/services", expected=401)
    get(anonymous, ALERTS, expected=401)
    get(anonymous, "/internal/subscribers/CUST-001/services/international-roaming", expected=404)
    primary, _ = browser()
    secondary, _ = browser()
    sign_in(primary, "CUST-001", csrf(primary))
    sign_in(secondary, "CUST-002", csrf(secondary))

    other_before = state(secondary)
    change(primary, False)
    change(primary, True, expected=403, with_csrf=False)
    assert state(primary)["status"] == "INACTIVE"

    if args.exercise_outage:
        compose("stop", "provisioning-mock")
        try:
            pending = change(primary, True, expected=202)
            assert pending["status"] == "PENDING" and pending["active"] is False
            assert state(primary)["operationId"] == pending["operationId"]
            again = change(primary, True, expected=202)
            assert again["operationId"] == pending["operationId"]
            change(primary, False, expected=409)
        finally:
            compose("up", "--no-deps", "--no-build", "-d", "--wait", "--wait-timeout", "30", "provisioning-mock")

    active = change(primary, True)
    assert active["status"] == "ACTIVE" and state(primary)["active"] is True
    if args.exercise_outage:
        assert active["eventId"] == pending["operationId"]
    expect_alert(primary, secondary, active["eventId"], "international-roaming is active")
    assert change(primary, True)["eventId"] is None
    assert state(secondary) == other_before

    inactive = change(primary, False)
    assert inactive["status"] == "INACTIVE" and state(primary)["active"] is False
    for status, message in (("SERVICE_ISSUE", "Service issue for international-roaming"),
                            ("DISCONNECTION_SCHEDULED", "Disconnection scheduled for international-roaming")):
        fixture = subprocess.check_output(
            [sys.executable, "scripts/publish-telco-fixture.py", "--status", status],
            cwd=ROOT, text=True, timeout=15,
        ).strip()
        expect_alert(primary, secondary, fixture, message)
    print("Provisioning, simulated delivery, and customer isolation in the Alerts API passed.")


if __name__ == "__main__":
    main()
