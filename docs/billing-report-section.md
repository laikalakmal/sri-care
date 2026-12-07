# Sri-Care billing, payments, and notifications

## Implementation architecture

The portal and future mobile clients use the same customer-facing REST routes. The gateway passes a signed customer identity to Billing. Billing uses that identity to select the customer’s bill history and authorize payments. The demo overlay supplies a loopback portal and synthetic accounts. The team’s integrated topology uses the Accounts service and the shared API gateway.

```mermaid
flowchart TD
    UI["Web portal and future mobile apps"] --> G["API gateway"]
    G -->|"Authenticated bill and payment REST"| B["Billing and Payments"]
    B -->|"Bills, payments, receipts and outbox"| D[("Billing database")]
    B -->|"Open mock session"| P["Card gateway mock"]
    UI -->|"Hosted mock checkout"| P
    P -->|"Signed payment callback"| B
    P --> C[("Checkout database")]
    B -->|"Bill-issued events"| R["RabbitMQ"]
    T["Telco Services"] -->|"Service-status events"| R
    R -->|"Notification jobs"| N["Notification worker"]
    N --> ND[("Delivery database")]
```

Billing, the card mock, and Notifications run as separate Compose services from a common Spring Boot image with a role selected at runtime. One PostgreSQL instance houses separate databases and credentials for the three owners. The notification worker records independent simulated outcomes for email, SMS, and push. A customer uses the same REST contracts for interactive operations while the worker handles bulk delivery independently.

## Integration patterns and rationale

| Pattern | Application in Sri-Care |
|---|---|
| Three-tier view and service boundaries | Clients render the experience, business services own behaviour, and service-specific databases hold state. This gives mobile and web clients a common service API. |
| API Gateway and synchronous request–response | Use the gateway for a common client entry point. Bill reads and checkout creation return promptly because customers need immediate feedback. |
| Adapter and Correlation Identifier | The mock adapter maps a bill payment to the provider session API. The payment ID doubles as the merchant order reference and links the later callback to its original attempt. |
| Pub/Sub and worker isolation | Billing and Telco publish on the same topic exchange. The notification worker consumes their events independently of customer requests. Its separate deployment allows delivery capacity to be adjusted during monthly billing peaks. |
| Local transactions and transactional outbox | A billed customer and its event are recorded in one Billing database transaction. The relay retries publishing independently. The worker persists a unique job per event and channel before acknowledging the broker delivery. |

Use Lecture 03 slides 22–24 and 37–42 for tiers and Pub/Sub, Lecture 04 slides 24–25 for the adapter, Lecture 06 slide 23 for correlation, Lecture 07 slides 23–26 and 30–41 for gateways and communication styles, and Lecture 08 slides 6–14 and Lecture 09 slides 7–12 for event consistency and local transactions.

## Payment consistency and security

Billing derives the payable amount from the stored bill. A locked bill record and a unique pending-payment index allow repeated requests to reuse one pending order. Calls to the mock have timeouts and happen outside the database transaction. The provider records a terminal outcome and retries its signed callback using the same event ID. Billing checks the timestamp, signature, merchant order, amount, currency, and known provider reference. The callback receipt and a successful payment and bill update commit together. A repeated receipt is safe to acknowledge.

JWT validation at Billing checks the signature, issuer, audience, expiry, and subject. Bill and payment reads enforce ownership. The prototype uses explicit synthetic customer data and keeps the callback on the internal network. Production deployment requires HTTPS, managed secrets, and the provider’s specified verification scheme. The proposed provider is PayHere. Its hosted checkout and form-encoded callback map to the mock’s session and JSON callback contracts. The local simulation models these steps without transmitting card details. [PayHere Checkout API](https://support.payhere.lk/api-%26-mobile-sdk/checkout-api)

## Best-effort delivery and partial failure

Billing persists its pending events while the message broker is unavailable. When the broker returns, the relay attempts the publish again. A publish that is delivered twice may be consumed twice, so the worker uses an event ID and channel key to deduplicate jobs. Transient simulated delivery errors use a finite attempt budget and failed deliveries remain visible for review. Billing and the card mock use bounded timeouts, and customer read operations stay independent of the publisher. The single-host Compose setup illustrates workload isolation. A high-availability deployment would require redundant infrastructure and recovery procedures. [RabbitMQ confirms and acknowledgements](https://www.rabbitmq.com/docs/confirms)

## Alternative architecture for the team report

A three-tier modular monolith could retain Accounts, Billing, and Telco as in-process modules and deploy the notification worker separately. It would still handle monthly alert bursts asynchronously and simplify local testing and deployment. The selected architecture gives Billing and Telco explicit service and ownership boundaries, which supports independent changes and deployment. It introduces additional network and operational work. Combine this comparison with the teammate’s ESB-led SOA alternative and conceptual architecture in the final report.
