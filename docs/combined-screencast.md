# Sri-Care screencast

Target **8 minutes 15 seconds**. Both members narrate. Have the two architecture figures, portal, and RabbitMQ queue ready before starting. Use the integrated stack at [localhost:8081](http://localhost:8081).

| Time | Speaker | Screen and narration |
|---|---|---|
| 0:00–0:50 | Member 1 | Show the conceptual architecture. Introduce the subscriber experience and point out the common API for web and future mobile clients. |
| 0:50–1:55 | Member 1 | Show the implementation diagram. Explain the gateway, session validation, service databases, and mocked REST providers. Briefly compare the modular monolith and ESB-led designs. |
| 1:55–2:55 | Member 1 | Register a fresh synthetic subscriber using the demo SMS inbox or show the account workflow if that fixture was used in rehearsal. Mention code expiry, session protection, and the proposed chat flow. |
| 2:55–4:05 | Member 1 | Sign in as the seeded billing customer who is travelling tomorrow. Request roaming with the provisioning mock stopped. Show Pending and the last confirmed state. Restart the mock, retry, and show Active. Refresh Alerts to see the simulated deliveries for roaming. |
| 4:05–5:00 | Member 2 | Pause Notifications, issue a fresh bill batch, and show Ready messages in RabbitMQ. Explain how Billing’s outbox keeps bill creation independent of delivery. |
| 5:00–6:35 | Member 2 | Show a past paid bill and the newly generated unpaid bill. Open the new bill, decline the mock payment, and show that the bill remains unpaid. Retry and approve while Notifications is still stopped. Show Paid and explain that the provider’s signed callback confirms payment. |
| 6:35–7:35 | Member 2 | Restart Notifications. Show the queue falling, then open Alerts and refresh. Point out the new bill alert and its simulated Email, SMS, and Push deliveries. Explain the event ID and channel deduplication key. |
| 7:35–8:15 | Member 2 | Summarize the trade-off between simpler single-process deployment and independent service boundaries. Mention the mocked providers and future mobile clients. |

## Rehearse

1. Start the integrated stack and run the three smoke scripts from the [README](../README.md). Use a disposable project volume for the account self-service script, which registers and changes credentials for the designated fixture.
2. Keep a fresh billing month available for recording. Open the Customers portal and RabbitMQ dashboard in separate tabs.
3. Pause the worker before issuing the bill batch. Wait until the Ready count increases and leave the worker stopped until the payment is confirmed.
4. Restart the worker and show the queue draining. Check the roaming and bill delivery records in Alerts. Use an alert from the fresh billing month so the audience can match it to the bill.
