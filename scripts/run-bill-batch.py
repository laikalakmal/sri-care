#!/usr/bin/env python3
"""Trigger a synthetic bill batch through Billing's private Compose endpoint."""
import argparse
import json
import re
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("month", help="Billing month in YYYY-MM format")
parser.add_argument("--count", type=int, default=50)
args = parser.parse_args()

if not re.fullmatch(r"[0-9]{4}-(0[1-9]|1[0-2])", args.month):
    parser.error("use a month in YYYY-MM format")
if not 1 <= args.count <= 100:
    parser.error("count must be between 1 and 100")

request = r"""
set -eu
body=$1
exec 3<>/dev/tcp/127.0.0.1/8080
printf 'POST /internal/demo/bill-runs HTTP/1.0\r\nHost: localhost\r\nContent-Type: application/json\r\nX-Sri-Secret: %s\r\nContent-Length: %s\r\n\r\n%s' "$SRI_SHARED_SECRET" "${#body}" "$body" >&3
cat <&3
"""
compose = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.phase1.yaml", "-f", "compose.phase2.yaml"]
response = subprocess.check_output(
    [*compose, "exec", "-T", "billing", "bash", "-c", request, "bill-batch",
     json.dumps({"period": args.month, "count": args.count}, ensure_ascii=True)], timeout=20,
)
headers, _, body = response.partition(b"\r\n\r\n")
status = headers.split(b"\r\n", 1)[0].split()
if len(status) < 2 or status[1] != b"200":
    raise SystemExit("Billing rejected the batch: " + headers.split(b"\r\n", 1)[0].decode(errors="replace"))

print(json.dumps(json.loads(body), indent=2))
