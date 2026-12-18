#!/usr/bin/env python3
"""Trigger overdue disconnection checks in Billing or service alerts in Telco via internal Compose endpoints."""
import argparse
import json
import subprocess

COMPOSE = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml"]

HTTP_POST = r"""
set -eu
path=$1
header_name=$2
header_value=$3
body=$4
exec 3<>/dev/tcp/127.0.0.1/8080
printf 'POST %s HTTP/1.0\r\nHost: localhost\r\nContent-Type: application/json\r\n%s: %s\r\nContent-Length: %s\r\n\r\n%s' \
  "$path" "$header_name" "$header_value" "${#body}" "$body" >&3
cat <&3
"""


def call_service(service, path, header_name, secret_env_var, payload):
    script = f'secret="${{{secret_env_var}}}"; ' + HTTP_POST.replace('"$header_value"', '"$secret"')
    response = subprocess.check_output(
        [*COMPOSE, "exec", "-T", service, "bash", "-c", script, "trigger-alerts",
         path, header_name, "", json.dumps(payload, ensure_ascii=True)],
        timeout=20,
    )
    headers, _, body = response.partition(b"\r\n\r\n")
    status_line = headers.split(b"\r\n", 1)[0].decode(errors="replace")
    parts = status_line.split()
    if len(parts) < 2 or not parts[1].startswith("2"):
        raise SystemExit(f"{service} rejected the request: {status_line} {body.decode(errors='replace')}")
    print(json.dumps(json.loads(body), indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)

    overdue = sub.add_parser("overdue", help="Run Billing's overdue-bill disconnection check immediately")
    overdue.add_argument("--as-of", default=None, help="Override reference date in YYYY-MM-DD format (e.g. 2026-12-25)")

    for name, status in (("service-issue", "SERVICE_ISSUE"), ("disconnection", "DISCONNECTION_SCHEDULED")):
        cmd = sub.add_parser(name, help=f"Queue a {status} alert via Telco's internal admin endpoint")
        cmd.add_argument("--customer", default="CUST-001", help="Customer ID (default: CUST-001)")
        cmd.add_argument("--service", default="international-roaming", help="Service ID (default: international-roaming)")
        cmd.set_defaults(status=status)

    args = parser.parse_args()
    if args.command == "overdue":
        payload = {"asOf": args.as_of} if args.as_of else {}
        call_service("billing", "/internal/admin/overdue-check", "X-Sri-Secret", "SRI_SHARED_SECRET", payload)
    else:
        payload = {"customerId": args.customer, "serviceId": args.service, "status": args.status}
        call_service("telco", "/internal/admin/service-alerts", "X-Sri-Provisioning-Key", "SRI_PROVISIONING_KEY", payload)


if __name__ == "__main__":
    main()
