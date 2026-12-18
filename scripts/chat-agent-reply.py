#!/usr/bin/env python3
"""Send a live Customer Care Agent reply to a customer's Sri-Care chat conversation."""
import argparse
import json
import subprocess

COMPOSE = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml"]

REQUEST = r"""
set -eu
body=$1
exec 3<>/dev/tcp/127.0.0.1/8080
printf 'POST /internal/agent/reply HTTP/1.0\r\nHost: localhost\r\nContent-Type: application/json\r\nX-Sri-Secret: %s\r\nContent-Length: %s\r\n\r\n%s' \
  "$SRI_SHARED_SECRET" "${#body}" "$body" >&3
cat <&3
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--customer", default="CUST-001", help="Target customer ID (default: CUST-001)")
    parser.add_argument("message", help="Agent reply message text")
    args = parser.parse_args()

    payload = json.dumps({"customerId": args.customer, "body": args.message}, ensure_ascii=True)
    response = subprocess.check_output(
        [*COMPOSE, "exec", "-T", "chat", "bash", "-c", REQUEST, "chat-agent-reply", payload],
        timeout=20,
    )
    headers, _, body = response.partition(b"\r\n\r\n")
    status_line = headers.split(b"\r\n", 1)[0].decode(errors="replace")
    parts = status_line.split()
    if len(parts) < 2 or not parts[1].startswith("2"):
        raise SystemExit(f"Chat rejected the reply: {status_line} {body.decode(errors='replace')}")
    print(json.dumps(json.loads(body), indent=2))


if __name__ == "__main__":
    main()
