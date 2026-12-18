---
title: "Sri-Care"
subtitle: "CSC 4222 Service Oriented Computing · Assignment 4"
papersize: a4
geometry: "margin=22mm"
header-includes:
  - \usepackage{float}
  - \floatplacement{figure}{H}
fontsize: 11pt
colorlinks: true
linkcolor: teal
urlcolor: teal
---

**Solution report**

| Group member | Index number |
|---|---|
| Member 1 | ____________________ |
| Member 2 | ____________________ |

## 1. Introduction

Sri-Care gives existing Sri Tel subscribers a shared self-service portal. Subscribers can register with a verification code, sign in, recover or change passwords, view bills, and pay with a simulated credit or debit card. In Services, they can manage roaming, personalize a ring-in tone, and apply a 1 GB data top-up. The Alerts page shows customer-specific results from simulated email, SMS, and push delivery for billing, service changes, overdue disconnection warnings, and service issues, and the Chat page connects customers to customer-care support. The prototype uses synthetic subscriber data and local mocks for card checkout and telecom provisioning.

## 2. Architecture

### Conceptual architecture

![Service capabilities and external boundaries. Dotted arrows carry events.](figures/conceptual.png){width=100%}

The web portal uses shared service contracts at the gateway. Future iOS and Android clients can use the same business APIs. Accounts verifies identity, Billing owns the financial state, Telco owns the confirmed service state, and Chat stores customer-care conversations. The card provider and network provisioner sit outside those business capabilities. Notifications receive events asynchronously and expose delivery records through the gateway, so monthly alerts can queue while the portal continues serving customers.

\newpage

### Implementation architecture

![Integrated Compose deployment. Solid arrows show HTTP interactions and dotted arrows show message flow.](figures/implementation.png){width=100%}

Spring Cloud Gateway serves the React portal and routes HTTP requests. Accounts, Telco, and the provisioning mock run as separate Java 21 Spring Boot applications. Billing, the checkout mock, Notifications, and Chat run as separate roles from a shared Spring Boot image. PostgreSQL hosts seven service-owned databases with separate logins and Flyway migrations. Notifications consumes from its queue, stores simulated delivery results, and serves the authenticated Alerts API, while Chat persists customer-care messages and serves the authenticated Chat API. Docker Compose runs the prototype on one machine and uses service names for internal routing.

### Alternatives considered

**Three-tier modular monolith.** Accounts, Billing, and Telco would run as modules in the same process behind a portal API. A separate notification worker could still absorb monthly alert bursts. This would reduce local deployment effort and simplify in-process calls. It would couple the deployment and scaling of the business capabilities.

> Portal → Shared application (Accounts, Billing, Telco) → Service providers

**ESB-led SOA.** An enterprise service bus could mediate provider formats, route requests, and orchestrate calls between services. This would be useful if Sri Tel had several providers with different protocols or a need for centralized orchestration. For this prototype both providers expose REST, so such a design adds an integration runtime and concentrates change in the bus.

> Portal API → ESB (routing, orchestration, translation) → Services and providers

**Selected design.** The gateway provides one entry point for clients. Separate service databases preserve ownership, provider adapters contain external contracts, and the broker lets alert delivery operate independently of interactive traffic. This combination addresses two failures seen in the demo. A provisioning outage leaves roaming pending, and an alert backlog leaves checkout usable. The design adds operational work around service discovery, timeouts, broker recovery, and partial updates.

\newpage

## 3. Integration patterns and behaviour

| Pattern | What it does in Sri-Care |
|---|---|
| Three-tier architecture and API Gateway | Isolating presentation, business rules, and persistence gives web and mobile clients a common contract. The gateway resolves browser sessions and centralizes routing. |
| Synchronous request–response and adapters | Bill reads, checkout creation, and roaming requests need an immediate customer response. Adapters contain provider-specific fields and timeouts. |
| Correlation identifiers and idempotency | Merchant order and Telco operation IDs identify retries across requests. Replaying a callback or provisioning request can reuse the recorded result. |
| Publish/Subscribe and transactional outbox | Billing and Telco commit state and events locally. Publishing from the outbox lets alerts wait during broker downtime and separates peak delivery traffic from portal requests. |
| Durable queue and idempotent consumer | Notifications commits jobs before acknowledgement so it can recover work after a restart. A unique event ID and channel key prevents duplicate jobs after redelivery. |

**Account and billing flow.** The gateway resolves the browser session with Accounts and forwards a short-lived customer token. Billing validates the token and scopes bill and payment lookups to its subject. A customer selects a bill and chooses a preset credit or debit card on the hosted mock checkout. Billing records the signed callback receipt and updates the payment and bill in one transaction. Approval marks the bill paid. A decline leaves it unpaid and allows a new attempt. The return page reads the provider-confirmed outcome and card type from Billing. PayHere is the proposed live provider. Its hosted form keeps card entry at the provider, and its callback would require the provider’s verification scheme. [PayHere Checkout API](https://support.payhere.lk/api-%26-mobile-sdk/checkout-api)

**Roaming flow.** Telco reserves one pending operation for the customer and service. It calls the provisioning mock outside the database transaction, using the same operation ID after a timeout. The provider persists an operation receipt so a replay can return its original result. Telco updates the confirmed state and adds an event to its outbox in one transaction. Repeating an already confirmed desired state returns the current state without creating an event.

**Data top-up flow.** The subscriber can add a fixed 1 GB pack in Services. Telco reserves one pending top-up per subscriber and reuses the operation ID when the portal retries. The provisioning mock records one allocation for that subscriber and operation ID. Telco adds the pack to the confirmed total and records the confirmation event in the same transaction. Each new confirmed top-up adds another pack to the simulated allowance.

**Notification flow.** Billing and Telco publish to `sri-care.events` using different routing keys. Relays require publisher confirmation and check for unroutable messages. Notifications acknowledges a message after saving its jobs. Each simulated channel gets up to three delivery attempts. Customers can read their recent delivery results in Alerts. Billing also runs an automated overdue-bill monitor (`OverdueBillingMonitor`) that locks unpaid overdue bills, enqueues `DISCONNECTION_SCHEDULED` events into `billing_outbox`, and marks each bill notified once; operators can also trigger overdue checks (`POST /internal/admin/overdue-check`) or Telco service-issue and disconnection alerts (`POST /internal/admin/service-alerts`) via `scripts/trigger-alerts.py`, in addition to synthetic fixtures through the exchange. [RabbitMQ confirmations and acknowledgements](https://www.rabbitmq.com/docs/confirms)

\newpage

## 4. Information security

| Boundary | Information security considerations |
|---|---|
| Registration and recovery | Accounts checks eligibility against subscriber fixtures. Codes expire after five minutes and have purpose, attempt, and resend checks. The challenge stores a keyed digest. A separate demo inbox is scoped to the issuing browser. |
| Browser account access | Accounts stores BCrypt password hashes and a digest of each opaque session ID. The session cookie uses HttpOnly and SameSite. Browser writes require a CSRF token. Sign-in rotates the session. Sign-out revokes it, and password changes or resets revoke all browser sessions for that customer. |
| Gateway and services | The gateway validates and forwards signed customer tokens. Billing, Telco, Notifications, and Chat validate the signature and claims and scope reads or writes to the authenticated customer. The Alerts and Chat APIs return only that customer’s records. |
| Checkout, provisioning, and internal admin | Billing derives the amount from the bill and checks callback signature, age, order, amount, and currency. Provisioning and Telco's internal service-alert endpoint require `X-Sri-Provisioning-Key`. Billing's bill-run and overdue-check endpoints and Chat's agent reply endpoint require `X-Sri-Secret`. Provider sessions and callbacks retain replay identifiers. |
| Infrastructure | Service databases use individual credentials. The Compose demo binds management and portal ports to loopback. A shared deployment would require TLS, managed key rotation, individual broker credentials, and redaction of credentials and verification codes from logs. |

## 5. Customer-care chat

The prototype implements a persistent Chat service (`SRI_ROLE=chat`) with its own `chat` PostgreSQL database. A signed-in customer opens the **Chat** tab, sends messages via `POST /api/chat/messages` (with CSRF and JWT validation at the gateway), and polls `GET /api/chat/messages?afterSeq=` every 2.5 seconds to receive incremental updates without re-fetching earlier messages. Every message is persisted with a monotonic `seq`, `customer_id`, `sender` (`CUSTOMER` or `AGENT`), `body` (trimmed, up to 1,000 characters), and `sent_at` timestamp. In demo mode, customer messages trigger topic-aware **Sri Tel Agent** auto-replies; live operators can also inject custom replies via `POST /internal/agent/reply` (`scripts/chat-agent-reply.py`).

**Production extension.** To scale beyond prototype polling to full real-time messaging, expose a WSS route through the gateway to the Chat service. Check the user and conversation membership on every message, store the sequence number before acknowledging, and let reconnecting clients fetch messages after their last received sequence number. Use encrypted transport, a browser origin allowlist, session expiry checks, and message limits, with a shared event channel across Chat instances to relay updates to active WebSocket connections. [OWASP WebSocket security guidance](https://cheatsheetseries.owasp.org/cheatsheets/WebSocket_Security_Cheat_Sheet.html)

### Assumptions and prototype limits

The integrated demo binds the portal to loopback on port 8081 and uses synthetic accounts, test credentials, and simulated delivery. The provisioning mock handles roaming, ring-in tones, and a fixed data top-up pack. The Chat prototype uses incremental REST polling, keyword-matched demo replies, and an operator CLI script rather than WebSockets and an agent web console. Native mobile apps and multi-instance WebSocket chat fan-out remain proposed production extensions. A shared deployment would require HTTPS, managed credentials and signing keys, and capacity testing. The single-machine Compose setup demonstrates workload isolation and local recovery.

\newpage

## 6. Integration verification

On 13 December 2026 the integrated demo was built from a clean clone at commit `42259a0` using a dedicated Compose project and fresh volumes. All nine long-running services reported healthy, database initialization succeeded, and Flyway applied the expected migrations in all six service databases.

| Scenario | Observed result |
|---|---|
| Registration and account recovery | Concurrent registration created one account. Expired and consumed codes were rejected. Recovery continued after an Accounts restart. Password change and reset revoked existing browser sessions. |
| Billing, checkout, and access control | The gateway rejected unauthenticated requests and invalid CSRF tokens. A second customer could not read the first customer’s bills, payment attempts, or alerts. Chrome confirmed hosted mock checkout, the paid result, and sign-out. |
| Roaming and provisioning outage | The portal showed the last confirmed state while the operation was pending. Retrying after the mock restarted reused the operation ID. Repeating a confirmed state produced no new event. |
| Billing with an alert backlog | With Notifications stopped, a 50-bill batch queued 50 events. A mock payment completed during the pause. After the worker resumed, the queue drained and PostgreSQL recorded 149 simulated deliveries for the batch. |
| Broker recovery and Alerts | A confirmed roaming change remained in the outbox during a RabbitMQ outage and appeared in Alerts after recovery. Synthetic service issue and disconnection events also reached the inbox. |

On 18 December 2026, a separate check through the running gateway and PostgreSQL verified credit and debit approvals on different bills. A declined debit payment left its bill unpaid, and a new attempt paid it. The checkout mock retried its signed callback successfully after Billing restarted. The schema upgrade preserved existing payment records and pending checkout sessions.

The data top-up integration check ran through Gateway, Telco, the provisioning mock, PostgreSQL, and RabbitMQ. Retrying after an outage and replaying the same operation concurrently produced one allocation and one confirmation event. A new operation added another 1 GB, and each confirmed top-up appeared once per configured alert channel.

On 18 December 2026, unit tests and container image builds also verified the automated overdue-bill disconnection alert formatting (`WireTest`: 6 tests), Telco's internal service-alert endpoint authentication and validation (`ServiceAlertEndpointsTest`: 2 tests alongside `ProvisioningClientTest`: 3 tests), the Chat endpoint validation, auto-replies, and agent authorization (`ChatEndpointsTest`: 3 tests alongside `AlertEndpointsTest`: 1 test), and the updated Vite React portal bundle compiled into the Gateway image (`CustomerTokenTest`: 2 tests).

The [repository README](../README.md) contains the Compose commands and repeatable smoke checks. The [combined screencast plan](combined-screencast.md) assigns both presenters and sequences the demonstration.

**Course references.** Assignment 4 sections 4–6. Lecture 03 covers tiers and Pub/Sub. Lecture 04 covers adapters. Lecture 06 covers ESB and correlation. Lectures 07 and 08 cover microservices and event integration. Lecture 09 covers transaction management. Lecture 10 covers availability and partial failure.
