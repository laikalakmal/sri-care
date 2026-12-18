#!/usr/bin/env python3
"""Pay a new demo bill while alerts are queued, then verify their delivery."""

import argparse
import json
from pathlib import Path
import subprocess
import sys
import time
import urllib.parse

from smoke import request
from smoke_phase2_helpers import PORTAL, browser, csrf, get, sign_in, write

ROOT = Path(__file__).resolve().parent.parent
COMPOSE = ("docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml")
QUEUE = "sri-care.notifications"


def compose(*parameters):
    return subprocess.check_output([*COMPOSE, *parameters], cwd=ROOT, text=True, timeout=45)


def wait_until(check, description, seconds=45):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        value = check()
        if value:
            return value
        time.sleep(1)
    raise AssertionError(description)


def ready_messages():
    output = compose("exec", "-T", "rabbitmq", "rabbitmqctl", "-q", "list_queues", "name", "messages_ready")
    for line in output.splitlines():
        columns = line.split()
        if len(columns) == 2 and columns[0] == QUEUE:
            return int(columns[1])
    raise AssertionError(f"RabbitMQ did not report the {QUEUE} queue")


def issue_batch(month, count):
    result = subprocess.check_output(
        [sys.executable, "scripts/run-bill-batch.py", month, "--count", str(count)],
        cwd=ROOT, text=True, timeout=30,
    )
    return json.loads(result)["created"]


def pay_bill(client, month):
    bill = next(bill for bill in json.loads(get(client, "/api/bills")) if bill["period"] == month)
    assert bill["status"] == "UNPAID", bill
    bill_path = "/api/bills/" + bill["billId"]
    payment = json.loads(write(client, bill_path + "/payments", {}, csrf(client)))
    checkout_url = payment["checkoutUrl"]
    assert checkout_url.startswith(PORTAL + "/checkout/"), payment
    body = urllib.parse.urlencode({"outcome": "SUCCEEDED", "cardType": "CREDIT"}).encode()
    request(client, checkout_url, body,
            {"Content-Type": "application/x-www-form-urlencoded", "Origin": PORTAL})
    payment_path = "/api/payments/" + payment["paymentId"]
    wait_until(lambda: json.loads(get(client, payment_path))["status"] == "SUCCEEDED",
               "Payment was not confirmed while notifications were stopped")
    assert json.loads(get(client, payment_path))["cardType"] == "CREDIT"
    assert json.loads(get(client, bill_path))["status"] == "PAID"


def bill_alerts(client, month):
    prefix = f"Your bill for {month} is due on "
    return [alert for alert in json.loads(get(client, "/api/alerts")) if alert["message"].startswith(prefix)]


def delivered_channels(client, month, channels):
    alerts = bill_alerts(client, month)
    rows = {(alert["channel"], alert["status"]) for alert in alerts}
    return len(alerts) == len(channels) and rows == {(channel, "SENT") for channel in channels}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("month", help="Unused demo billing month in YYYY-MM format")
    parser.add_argument("--count", type=int, choices=range(2, 101), default=50, metavar="2-100")
    args = parser.parse_args()

    primary, _ = browser()
    secondary, _ = browser()
    sign_in(primary, "CUST-001", csrf(primary))
    sign_in(secondary, "CUST-002", csrf(secondary))
    assert all(bill["period"] != args.month for bill in json.loads(get(primary, "/api/bills"))), (
        "Choose a fresh demo billing month."
    )

    compose("stop", "notifications")
    try:
        before = ready_messages()
        assert issue_batch(args.month, args.count) == args.count
        assert issue_batch(args.month, args.count) == 0, "The same month created duplicate bills"
        target = before + args.count
        wait_until(lambda: ready_messages() >= target, "The bill batch did not reach RabbitMQ")
        pay_bill(primary, args.month)
        assert ready_messages() >= target, "The alert backlog disappeared while notifications were stopped"
        print(f"All {args.count} bill events queued, and checkout confirmed while notifications were stopped.")
    finally:
        compose("up", "--no-deps", "--no-build", "-d", "--wait", "--wait-timeout", "30", "notifications")

    wait_until(lambda: delivered_channels(primary, args.month, {"EMAIL", "SMS", "PUSH"}),
               "Expected three bill delivery records for CUST-001")
    wait_until(lambda: delivered_channels(secondary, args.month, {"EMAIL", "SMS"}),
               "Expected two bill delivery records for CUST-002")
    primary_ids = {alert["eventId"] for alert in bill_alerts(primary, args.month)}
    secondary_ids = {alert["eventId"] for alert in bill_alerts(secondary, args.month)}
    assert len(primary_ids) == len(secondary_ids) == 1 and primary_ids.isdisjoint(secondary_ids)
    wait_until(lambda: ready_messages() == 0, "The notification backlog did not drain")
    print("The alert backlog drained and both customers saw only their own bill deliveries.")


if __name__ == "__main__":
    main()
