# Sri-Care final screencast

Target **9 minutes 30 seconds**, with 30 seconds before the 10-minute limit. Both members narrate. Use the [solution report](sri-care-solution.md) diagrams to explain the design. Keep each live interaction brief and use the visible results to explain the underlying patterns.

## Presenter timeline

| Time | Speaker | Show and explain |
|---|---|---|
| 0:00–0:40 | Member 1 | Start on the conceptual diagram. Explain the subscriber workflows, the shared API for the portal and future mobile clients, and the boundaries for checkout and provisioning. |
| 0:40–2:30 | Member 1 | Trace an HTTP request through the gateway and service database, then trace a service event through RabbitMQ. Compare the modular monolith and ESB-led alternatives. Explain why the chosen boundaries allow checkout to continue when alerts back up and service requests to recover after a provider outage. |
| 2:30–3:20 | Member 1 | Register synthetic subscriber CUST-003 using the demo SMS inbox. Mention code expiry, password hashing, the browser session, and how services enforce customer ownership. Sign out, then sign in as CUST-001. |
| 3:20–4:40 | Member 1 | Under **Services**, point out roaming and activate a ring-in tone. Stop the provisioning mock and request **Add 1 GB**. Show the pending request and the confirmed total. Restart the mock and select **Retry top-up**. Show the total increase by exactly 1 GB and explain how the operation ID prevents a duplicate allocation. |
| 4:40–5:45 | Member 2 | Stop Notifications, issue 50 bills for a fresh month, and show 50 Ready messages in RabbitMQ. Explain that Billing commits each bill with an outbox event and continues serving requests while messages wait. |
| 5:45–7:25 | Member 2 | With Notifications stopped, approve the seeded unpaid bill using **Test credit card** and show the confirmed method and **Paid** status. On the new bill, decline **Test debit card**, show **Unpaid**, then retry with the debit card and show **Paid**. Explain how Billing verifies the signed callback and records its receipt so a repeat delivery has no additional effect. |
| 7:25–8:25 | Member 2 | Restart Notifications and show the Ready count fall to zero. In **Alerts**, show the data top-up confirmation and match a bill-issued alert to the demo month. Show the simulated Email, SMS, and Push records for CUST-001. Explain why the worker saves jobs before acknowledging and deduplicates by event ID and channel. |
| 8:25–9:30 | Member 2 | Return to the diagrams. Recap the design trade-off between separate deployments and their operational cost. Identify simulated provider delivery and the proposed mobile clients and customer-care chat. Trace how chat would authorize a participant and resume a conversation on reconnect. |

## Set up the recording

1. Use the [README](../README.md#run-locally) to start the integrated stack. Run the smoke checks during rehearsal. Use a fresh Compose project for the recording so CUST-003 is unregistered and the demo billing month has no existing bills. Stop the rehearsal stack before launching the recording stack to free ports 8081 and 15672.
2. Keep all Compose commands in the same terminal session with the same project name. Open the two diagrams, the [Sri-Care portal](http://localhost:8081), and the [RabbitMQ dashboard](http://localhost:15672) in separate tabs. In RabbitMQ, open the `sri-care.notifications` queue and locate the **Ready** counter. Wait for any earlier demo messages to drain.
3. Rehearse registration with the synthetic phone number `+94000000003`. Use the sign-in details from the README for CUST-001. Record synthetic accounts and demo credentials only. Check both microphones and leave time for the presenter handoff.
4. Choose one unused month and keep it visible in the terminal, Billing, and Alerts. The commands below use February 2027 as an example. On Windows, use `py -3` in place of `python3`.

### Provisioning outage

Stop the mock before requesting the data top-up. Once the pending state is visible, restart the mock, wait for it to become healthy, and select **Retry top-up** in the portal. Let the resulting alert drain before starting the billing backlog demonstration.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml stop provisioning-mock
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --no-deps --no-build -d --wait provisioning-mock
```

### Billing backlog and recovery

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml stop notifications
python3 scripts/run-bill-batch.py 2027-02 --count 50
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml exec rabbitmq rabbitmqctl list_queues name messages_ready
```

Leave the seeded December 2026 bill unpaid before recording so CUST-001 has two unpaid bills after the batch. Run the credit-card approval and debit-card decline and retry before restarting Notifications. Refresh RabbitMQ and the Alerts page after Notifications is healthy.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --no-deps --no-build -d --wait notifications
```

The clean-checkout run recorded 149 simulated deliveries for the 50 bill events. CUST-002 had two eligible channels and the other 49 fixtures had three each. Use the 50-message queue and CUST-001’s three delivery records for the demo.

## Before submission

- Enter both group members’ index numbers in the solution report PDF and reopen the saved PDF to confirm both values.
- Play the exported screencast from start to finish. Check that both members are audible, the architecture diagrams and status changes are readable, and the final runtime is under 10 minutes.
- Compress the source code. Email the solution report PDF, compressed source, and screencast to `crc@ucsc.cmb.ac.lk`. Upload the screencast to the VLE as well.
