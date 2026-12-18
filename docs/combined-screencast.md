# Sri-Care final screencast

Target **9 minutes 20 seconds**, leaving 40 seconds before the 10-minute limit. Both members narrate. Use the [solution report](sri-care-solution.md) diagrams to explain the design. Keep each live interaction brief and use the visible results to explain the underlying patterns.

## Presenter timeline

| Time | Speaker | Show and explain |
|---|---|---|
| 0:00–0:40 | Member 1 | Start on the conceptual diagram. Explain the subscriber workflows, the shared API for the portal and future mobile clients, and the external boundaries for checkout and provisioning. |
| 0:40–2:15 | Member 1 | Trace an HTTP request through Spring Cloud Gateway and service-owned databases (seven PostgreSQL DBs), then trace a service event through RabbitMQ. Compare the modular monolith and ESB-led alternatives. Explain why the chosen boundaries allow checkout to continue when alerts back up and service requests to recover after a provider outage. |
| 2:15–3:05 | Member 1 | Register synthetic subscriber `CUST-003` (`+94000000003`) using the demo SMS inbox. Mention 5-minute code expiry, BCrypt password hashing, HttpOnly session cookies, CSRF tokens, and JWT customer scoping. Sign out, then sign in as `CUST-001`. |
| 3:05–4:25 | Member 1 | Under **Services**, activate/check international roaming and set a ring-in tone. Stop `provisioning-mock` and click **Add 1 GB**. Show the pending request and unchanged confirmed total. Restart `provisioning-mock` and click **Retry top-up**. Show the total increase by exactly 1 GB and explain how the reused `operationId` prevents duplicate allocation. |
| 4:25–5:25 | Member 2 | Stop `notifications`, issue 50 bills for a fresh month (`2027-02`), and show 50 Ready messages in RabbitMQ. Explain that Billing commits each bill with a `billing_outbox` event and continues serving interactive requests while alerts wait. |
| 5:25–6:50 | Member 2 | With `notifications` still stopped, pay the seeded December 2026 bill using **Test credit card** (`Paid`). On the new `2027-02` bill, decline **Test debit card** (`Unpaid`), then retry with **Test debit card** (`Paid`). Explain HMAC-SHA256 callback verification and `callback_receipt` idempotency. |
| 6:50–7:55 | Member 2 | Trigger an overdue disconnection alert (`trigger-alerts.py overdue --as-of 2027-03-01`) and a service issue alert (`trigger-alerts.py service-issue`), then restart `notifications`. Watch the RabbitMQ Ready count fall to zero. In **Alerts**, show the top-up, bill-issued, overdue disconnection, and service issue alerts across Email, SMS, and Push. Explain `basicAck` after DB commit and `(event_id, channel)` deduplication. |
| 7:55–8:50 | Member 2 | Open **Chat**, ask a question (e.g., about billing or roaming) to show the persisted `seq`-ordered conversation and automatic **Sri Tel Agent** reply, then send a live operator reply with `chat-agent-reply.py` and watch it appear automatically via incremental `?afterSeq=` polling. |
| 8:50–9:20 | Member 2 | Return to the diagrams. Recap security boundaries, design trade-offs (deployment vs. operational complexity), and production extensions (native iOS/Android clients and multi-instance WebSocket chat). |

## Pre-recording end-to-end verification

Run the full automated checks on a fresh rehearsal project first (`$env:COMPOSE_PROJECT_NAME = 'sri-care-rehearsal'`), then tear it down before launching the clean recording stack:

```powershell
$env:COMPOSE_PROJECT_NAME = 'sri-care-rehearsal'
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --build -d --wait

py -3 scripts/smoke-phase2.py
py -3 scripts/smoke-phase3.py --exercise-restart
py -3 scripts/smoke-telco.py --exercise-outage
py -3 scripts/smoke-billing-alerts.py 2027-05
py -3 scripts/smoke-card-payments.py
py -3 scripts/trigger-alerts.py overdue --as-of 2027-06-01
py -3 scripts/trigger-alerts.py service-issue --customer CUST-001 --service international-roaming
py -3 scripts/chat-agent-reply.py --customer CUST-001 "Smoke test live agent reply."

docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml down -v
```

*(Note: `smoke-card-payments.py` requires `CUST-001` to have at least two unpaid bills, which `smoke-billing-alerts.py` or `run-bill-batch.py` creates.)*

## Set up the recording

1. Launch a clean stack with a fresh project name so `CUST-003` is unregistered and the demo billing month (`2027-02`) has no existing bills:
   ```powershell
   $env:COMPOSE_PROJECT_NAME = 'sri-care-recording'
   docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --build -d --wait
   ```
2. Keep all commands in the same terminal session with `COMPOSE_PROJECT_NAME` set.
3. Open these tabs before pressing record:
   - [conceptual.png](figures/conceptual.png) and [implementation.png](figures/implementation.png)
   - [Sri-Care portal](http://localhost:8081)
   - [RabbitMQ dashboard](http://localhost:15672) (`sricare` / `local-rabbit`), opened on the `sri-care.notifications` queue showing the **Ready** counter.
4. Keep a second terminal window/split ready for the PowerShell commands below (`provisioning-mock` stop/start, `notifications` stop/start, `run-bill-batch.py`, `trigger-alerts.py`, and `chat-agent-reply.py`).
5. Rehearse once with both microphones to verify audio balance and presenter handoff.

### Recording commands cheat sheet

**Member 1 — Provisioning outage & retry:**
```powershell
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml stop provisioning-mock
# Click "Add 1 GB" in Services -> show Pending state
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --no-deps --no-build -d --wait provisioning-mock
# Click "Retry top-up" in Services -> show confirmed +1 GB
```

**Member 2 — Alert backlog, payments, overdue/service alerts, and live chat:**
```powershell
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml stop notifications
py -3 scripts/run-bill-batch.py 2027-02 --count 50
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml exec rabbitmq rabbitmqctl list_queues name messages_ready
# In portal: pay 2026-12 bill (Test credit card -> Approve), decline 2027-02 bill (Test debit card -> Decline), retry 2027-02 (Test debit card -> Approve)

py -3 scripts/trigger-alerts.py overdue --as-of 2027-03-01
py -3 scripts/trigger-alerts.py service-issue --customer CUST-001 --service international-roaming

docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --no-deps --no-build -d --wait notifications
# Refresh RabbitMQ (Ready -> 0) and open Alerts tab in portal

# In Chat tab: send a customer message, then run:
py -3 scripts/chat-agent-reply.py --customer CUST-001 "I have confirmed your payment and roaming status."
```

## Before submission

- Enter both group members’ names and index numbers in [sri-care-solution.md](sri-care-solution.md), rebuild [sri-care-solution.pdf](../output/pdf/sri-care-solution.pdf), and reopen the PDF to verify.
- Play the exported screencast from start to finish: confirm both voices are clear, diagrams/UI are legible, and runtime is **under 10 minutes**.
- Compress the source code (excluding `node_modules/`, `target/`, `.git/` if desired, or the clean repository archive), email the PDF report, compressed source, and screencast to `crc@ucsc.cmb.ac.lk`, and upload the screencast to the VLE.
