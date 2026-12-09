#!/usr/bin/env python3
"""Publish a synthetic service event to the local RabbitMQ demo."""
import argparse
import base64
import json
import os
import urllib.request
import uuid
from datetime import datetime, timezone

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--status", choices=["ACTIVATED", "DEACTIVATED", "SERVICE_ISSUE", "DISCONNECTION_SCHEDULED"],
                    default="SERVICE_ISSUE")
parser.add_argument("--event-id", type=uuid.UUID, default=None, help="Reuse an ID to check delivery deduplication")
args = parser.parse_args()
event_id = str(args.event_id or uuid.uuid4())
event = {
    "eventId": event_id,
    "type": "ServiceStatusChanged",
    "version": 1,
    "occurredAt": datetime.now(timezone.utc).isoformat(),
    "customerId": "CUST-001",
    "data": {"serviceId": "international-roaming", "status": args.status},
}
message = {
    "properties": {"delivery_mode": 2, "content_type": "application/json"},
    "routing_key": "telco.service-status-changed.v1",
    "payload": json.dumps(event),
    "payload_encoding": "string",
}
credentials = f"sricare:{os.environ.get('SRI_RABBIT_PASSWORD', 'local-rabbit')}"
authorization = "Basic " + base64.b64encode(credentials.encode()).decode()
rabbit_ui = os.environ.get("SRI_RABBIT_MANAGEMENT_URL", "http://localhost:15672").rstrip("/")
request = urllib.request.Request(
    rabbit_ui + "/api/exchanges/%2F/sri-care.events/publish",
    data=json.dumps(message).encode(),
    headers={"Content-Type": "application/json", "Authorization": authorization},
)
with urllib.request.urlopen(request, timeout=10) as response:
    if not json.load(response).get("routed"):
        raise SystemExit("The fixture could not be routed. Check that the notification queue exists.")
print(event_id)
