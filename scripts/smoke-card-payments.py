#!/usr/bin/env python3
"""Verify synthetic credit and debit card payments through the integrated portal."""

import json
import time
import urllib.parse

from smoke import request
from smoke_phase2_helpers import PORTAL, browser, csrf, get, sign_in, write


def start_payment(client, bill):
    path = f"/api/bills/{bill['billId']}/payments"
    payment = json.loads(write(client, path, {}, csrf(client)))
    assert payment["status"] == "PENDING" and payment["cardType"] is None, payment
    assert payment["checkoutUrl"].startswith(PORTAL + "/checkout/"), payment
    return payment


def submit_checkout(client, payment, outcome, card_type, expected=200):
    data = urllib.parse.urlencode({"outcome": outcome, "cardType": card_type}).encode()
    return request(client, payment["checkoutUrl"], data, {
        "Content-Type": "application/x-www-form-urlencoded", "Origin": PORTAL,
    }, expected=expected)


def await_confirmation(client, payment, outcome, card_type):
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        result = json.loads(get(client, f"/api/payments/{payment['paymentId']}"))
        if result["status"] != "PENDING":
            assert (result["status"], result["cardType"]) == (outcome, card_type), result
            return
        time.sleep(0.5)
    raise AssertionError(f"Payment {payment['paymentId']} did not confirm {outcome}")


def bill_status(client, bill):
    return json.loads(get(client, f"/api/bills/{bill['billId']}"))["status"]


def main():
    primary, _ = browser()
    secondary, _ = browser()
    sign_in(primary, "CUST-001", csrf(primary))
    sign_in(secondary, "CUST-002", csrf(secondary))
    unpaid = [bill for bill in json.loads(get(primary, "/api/bills")) if bill["status"] == "UNPAID"]
    assert len(unpaid) >= 2, "Generate demo bills until CUST-001 has two unpaid billing periods."
    credit_bill, debit_bill = unpaid[:2]

    credit = start_payment(primary, credit_bill)
    get(secondary, f"/api/payments/{credit['paymentId']}", expected=404)
    checkout = request(primary, credit["checkoutUrl"])
    assert b"Test credit card" in checkout and b"Test debit card" in checkout
    submit_checkout(primary, credit, "SUCCEEDED", "UNKNOWN", expected=400)
    assert bill_status(primary, credit_bill) == "UNPAID"
    submit_checkout(primary, credit, "SUCCEEDED", "CREDIT")
    await_confirmation(primary, credit, "SUCCEEDED", "CREDIT")
    assert bill_status(primary, credit_bill) == "PAID"

    declined = start_payment(primary, debit_bill)
    submit_checkout(primary, declined, "FAILED", "DEBIT")
    await_confirmation(primary, declined, "FAILED", "DEBIT")
    assert bill_status(primary, debit_bill) == "UNPAID"

    debit = start_payment(primary, debit_bill)
    assert debit["paymentId"] != declined["paymentId"]
    submit_checkout(primary, debit, "SUCCEEDED", "DEBIT")
    await_confirmation(primary, debit, "SUCCEEDED", "DEBIT")
    assert bill_status(primary, debit_bill) == "PAID"

    submit_checkout(primary, debit, "FAILED", "CREDIT")
    await_confirmation(primary, debit, "SUCCEEDED", "DEBIT")
    await_confirmation(primary, declined, "FAILED", "DEBIT")
    assert bill_status(primary, debit_bill) == "PAID"
    print("Credit and debit approvals, debit decline and retry, checkout replay, and payment isolation passed.")


if __name__ == "__main__":
    main()
