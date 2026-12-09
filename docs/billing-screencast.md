# Billing and notifications screencast

Use this segment after the account and roaming demonstration in the [combined screencast](combined-screencast.md). Plan for about four minutes of member narration. The combined demonstration must stay under ten minutes and include both members.

| Time | What to show | Narration |
|---|---|---|
| 0:00–0:45 | Implementation diagram and portal | “The web portal and future mobile clients use the same REST endpoints. Billing owns bills and payment records. It publishes new bill events to RabbitMQ so alert delivery can run independently.” |
| 0:45–1:40 | Seeded bill history, paused worker, and a fresh monthly bill run | “The customer can view this month’s bill and past bills. We’ve paused the notification worker to simulate slow delivery. The bill run issues bills and queues the events. The ready-message count shows the waiting alerts.” |
| 1:40–3:05 | Mock checkout, callback confirmation, and paid status | “I can still pay this bill while alerts are queued. Billing uses the stored bill amount and opens a mock checkout. The provider confirms the outcome through a signed callback. The portal reads that recorded outcome and shows this bill as paid.” |
| 3:05–3:50 | Resume worker, show queue drain and persisted results | “When the worker resumes, it turns each event into channel jobs. The queue drains and the demo records email, SMS, and push results. Retried events use the same identifier so the worker can avoid duplicate jobs.” |

## Before recording

- Follow the [README](../README.md) on a clean run. Use different monthly periods for the smoke check and final recording.
- Confirm `CUST-001` can open the past paid bill and a current unpaid bill. Set up the browser tabs for the portal and RabbitMQ.
- Run `scripts/smoke-phase2.py` against the integrated demo. During rehearsal, also exercise the worker pause and restart, broker restart, and one failing delivery channel.
- Record your own narration and combine it with your teammate’s account and Telco demonstration. Include both members’ index numbers in the team PDF and check the final screencast duration against Section 4 of the brief.
