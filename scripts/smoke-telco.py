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
import uuid

from smoke_phase2_helpers import PORTAL, browser, csrf, get, sign_in

ROAMING = "international-roaming"
RING_IN_TONE = "ring-in-tone"
DATA_TOP_UPS = "/api/services/data-top-ups"
ALERTS = "/api/alerts"
ROOT = Path(__file__).resolve().parent.parent
COMPOSE = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml"]


def compose(*parameters, timeout=45):
    return subprocess.check_output([*COMPOSE, *parameters], text=True, cwd=ROOT, timeout=timeout).strip()


def state(client, service_id=ROAMING):
    return next(item for item in json.loads(get(client, "/api/services"))
                if item["serviceId"] == service_id)


def put(client, path, body=None, expected=200, with_csrf=True):
    headers = {"Content-Type": "application/json"}
    if with_csrf:
        headers["X-CSRF-Token"] = csrf(client)
    req = urllib.request.Request(PORTAL + path, method="PUT", headers=headers,
                                 data=json.dumps(body).encode() if body is not None else None)
    try:
        with client.open(req, timeout=12) as reply:
            assert reply.status == expected, reply.status
            return json.load(reply)
    except urllib.error.HTTPError as response:
        if response.code != expected:
            raise
        return response.read()


def change(client, active, expected=200, with_csrf=True, *, service_id=ROAMING, tone_id=None):
    body = {"active": active}
    if tone_id is not None:
        body["toneId"] = tone_id
    return put(client, f"/api/services/{service_id}", body, expected, with_csrf)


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


def exercise_ring_in_tone(primary, secondary, exercise_outage):
    other_before = state(secondary, RING_IN_TONE)
    first, second, *_ = state(primary, RING_IN_TONE)["tones"]
    change(primary, False, service_id=RING_IN_TONE)
    change(primary, True, expected=400, service_id=RING_IN_TONE, tone_id="unknown")
    change(primary, True, expected=403, with_csrf=False, service_id=RING_IN_TONE, tone_id=first["id"])
    activated = change(primary, True, service_id=RING_IN_TONE, tone_id=first["id"])
    assert activated["active"] and activated["toneId"] == first["id"]
    expect_alert(primary, secondary, activated["eventId"], f"Ring-in tone set to {first['name']}")

    if exercise_outage:
        compose("stop", "provisioning-mock")
        try:
            pending = change(primary, True, expected=202, service_id=RING_IN_TONE, tone_id=second["id"])
            assert pending["status"] == "PENDING" and pending["toneId"] == first["id"]
            assert pending["requestedToneId"] == second["id"]
            assert state(primary, RING_IN_TONE)["operationId"] == pending["operationId"]
            again = change(primary, True, expected=202, service_id=RING_IN_TONE, tone_id=second["id"])
            assert again["operationId"] == pending["operationId"]
            change(primary, True, expected=409, service_id=RING_IN_TONE, tone_id=first["id"])
        finally:
            compose("up", "--no-deps", "--no-build", "-d", "--wait", "--wait-timeout", "30", "provisioning-mock")

    updated = change(primary, True, service_id=RING_IN_TONE, tone_id=second["id"])
    assert updated["status"] == "ACTIVE" and state(primary, RING_IN_TONE)["toneId"] == second["id"]
    if exercise_outage:
        assert updated["eventId"] == pending["operationId"]
    expect_alert(primary, secondary, updated["eventId"], f"Ring-in tone set to {second['name']}")
    assert change(primary, True, service_id=RING_IN_TONE, tone_id=second["id"])["eventId"] is None
    assert state(secondary, RING_IN_TONE) == other_before

    removed = change(primary, False, service_id=RING_IN_TONE)
    assert removed["status"] == "INACTIVE" and state(primary, RING_IN_TONE)["toneId"] is None
    expect_alert(primary, secondary, removed["eventId"], "Ring-in tone removed")


def exercise_data_top_up(primary, secondary, exercise_outage):
    before = json.loads(get(primary, DATA_TOP_UPS))
    other_before = json.loads(get(secondary, DATA_TOP_UPS))
    assert before["packDataMb"] == 1000
    assert before["pendingOperationId"] is None, "Finish the pending top-up before running this check."
    operation_id = str(uuid.uuid4())
    path = f"{DATA_TOP_UPS}/{operation_id}"
    put(primary, path, expected=403, with_csrf=False)

    if exercise_outage:
        compose("stop", "provisioning-mock")
        try:
            pending = put(primary, path, expected=202)
            assert pending["status"] == "PENDING" and pending["eventId"] is None
            assert pending["summary"]["pendingOperationId"] == operation_id
            assert pending["summary"]["addedDataMb"] == before["addedDataMb"]
            assert put(primary, path, expected=202) == pending
            put(primary, f"{DATA_TOP_UPS}/{uuid.uuid4()}", expected=409)
        finally:
            compose("up", "--no-deps", "--no-build", "-d", "--wait", "--wait-timeout", "30", "provisioning-mock")

    applied = put(primary, path)
    assert applied["status"] == "APPLIED" and applied["operationId"] == operation_id
    assert applied["summary"]["addedDataMb"] == before["addedDataMb"] + 1000
    assert put(primary, path) == applied
    expect_alert(primary, secondary, applied["eventId"], "1 GB data top-up applied")

    another = put(primary, f"{DATA_TOP_UPS}/{uuid.uuid4()}")
    assert another["status"] == "APPLIED" and another["eventId"] != applied["eventId"]
    assert another["summary"]["addedDataMb"] == before["addedDataMb"] + 2000
    assert json.loads(get(primary, DATA_TOP_UPS)) == another["summary"]
    assert json.loads(get(secondary, DATA_TOP_UPS)) == other_before
    expect_alert(primary, secondary, another["eventId"], "1 GB data top-up applied")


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
    exercise_ring_in_tone(primary, secondary, args.exercise_outage)
    exercise_data_top_up(primary, secondary, args.exercise_outage)
    print("Roaming, ring-in tones, data top-ups, simulated delivery, and customer isolation passed.")


if __name__ == "__main__":
    main()
