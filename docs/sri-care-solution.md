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

**Solution documentation draft**

| Group member | Index number |
|---|---|
| Member 1 | ____________________ |
| Member 2 | ____________________ |

## 1. Introduction

Sri-Care gives existing Sri Tel subscribers a shared self-service portal. A subscriber can register through a verification code, sign in, recover or change a password, view bills, make a simulated card payment, and activate or deactivate international roaming. Background workers simulate bill and service alerts on email, SMS, and push channels. The prototype uses synthetic subscriber data and mocks the two external providers required by the brief.

## 2. Architecture

### Conceptual architecture

![Service capabilities and external boundaries. The dashed edge shows the proposed customer-care chat.](figures/conceptual.png){width=86%}

Web and future mobile clients use the same service contracts at the gateway. Accounts verifies identity, Billing owns the financial state, and Telco owns the confirmed subscription state. The card provider and network provisioner sit outside those business capabilities. Notifications run on a separate event path so monthly bill alerts can be queued while a customer continues to use the portal.

\newpage

### Implementation architecture

![Integrated Compose deployment. Dashed lines indicate database ownership.](figures/implementation.png){width=92%}

The React portal and public HTTP routes sit at Spring Cloud Gateway. Accounts, Telco, and the provisioning mock run as separate Spring Boot services. Billing, the checkout mock, and the notification worker run in separate containers using a common build. PostgreSQL hosts six databases with separate logins for Accounts, Telco, the provisioning mock, Billing, checkout, and notification delivery. The notification worker owns the bindings and delivery records. Docker Compose starts the prototype on one machine.

### Alternatives considered

**Three-tier modular monolith.** Accounts, Billing, and Telco would run as modules in the same process behind a portal API. A separate notification worker could still absorb monthly alert bursts. This would reduce local deployment effort and simplify in-process calls. It would couple the deployment and scaling of the business capabilities.

**ESB-led SOA.** An enterprise service bus could mediate provider formats, route requests, and orchestrate calls between services. This would be useful if Sri Tel had several providers with different protocols or a need for centralized orchestration. For this prototype both providers expose REST, so such a design adds an integration runtime and concentrates change in the bus.

**Selected design.** The gateway provides one client boundary. Separate service databases preserve ownership, adapters contain provider contracts, and the broker lets delivery capacity and failures vary independently of interactive traffic. The trade-off is extra operational complexity, including service discovery, timeouts, broker operation, and recovering partial updates.

\newpage

## 3. Integration patterns and behaviour

| Pattern | What it does in Sri-Care |
|---|---|
| Three-tier architecture and API Gateway | React renders the experience. The gateway forwards requests to the business services. The services own their persisted state. |
| Synchronous request–response and adapters | Bill reads, checkout creation, and roaming requests use REST. The Telco adapter maps the desired state and operation ID to the vendor contract. |
| Correlation identifiers and idempotency | The merchant order ID identifies a payment attempt. A Telco operation ID identifies a provisioning receipt and the resulting event. Both providers can recognize a replay. |
| Publish/Subscribe and transactional outbox | Billing and Telco commit state and events locally. Relays publish to the shared topic exchange and retain unsent events for retry. |
| Competing workers and deduplication | A worker commits jobs before acknowledging a message. The event ID and channel form the delivery key, so redelivery does not create extra jobs. |

**Account and billing flow.** The gateway validates the browser session with Accounts and sends a short-lived customer token to Billing. The Billing service validates the token and uses its subject to scope every bill and payment lookup. The customer selects a bill and opens hosted mock checkout. Billing treats the signed provider callback as the source of payment confirmation and applies it once. The payment page reads the confirmed status from Billing. PayHere Checkout is the proposed real card provider. The prototype represents its hosted page and callback with a local simulation. [PayHere Checkout API](https://support.payhere.lk/api-%26-mobile-sdk/checkout-api)

**Roaming flow.** Telco reserves one pending operation for the customer and service. It calls the provisioning mock outside the database transaction, using the same operation ID after a timeout. The provider persists an operation receipt so a replay can return its original result. Telco updates the confirmed state and adds an event to its outbox in one transaction. Repeating an already confirmed desired state returns the current state without creating an event.

**Notification flow.** Billing and Telco publish to `sri-care.events` using different routing keys. Relays use publisher confirmations and detect unroutable messages. The worker acknowledges a message after persisting its jobs. Channel failures use a finite retry budget and delivery results remain inspectable. The service issue and disconnection scenarios use synthetic events on the same route. [RabbitMQ confirmations and acknowledgements](https://www.rabbitmq.com/docs/confirms)

**Course references.** Assignment 4 sections 4–6. Lecture 03 covers tiers and Pub/Sub. Lecture 04 covers adapters. Lecture 06 covers ESB and correlation. Lectures 07 and 08 cover microservices and event integration. Lecture 09 covers transaction management. Lecture 10 covers availability and partial failure.

\newpage

## 4. Information security

| Boundary | Implemented control |
|---|---|
| Registration and recovery | Accounts verifies eligibility against a subscriber fixture. Verification codes have a purpose, expiry, attempt and resend limits, and a stored keyed digest. The demo inbox is scoped to the issuing browser. |
| Browser account access | Accounts uses a stored session digest and an HttpOnly, SameSite cookie. Browser writes require a CSRF token. Sign-in rotates the session and logout revokes it. Password reset and change revoke existing sessions. |
| Gateway and services | The gateway validates signed customer tokens and forwards the verified bearer identity. Billing and Telco validate issuer, audience, expiry, subject, and signing key, and scope state to the authenticated customer. |
| Checkout and provisioning | Billing derives the amount from the bill and checks callback signature, age, order, amount, and currency. Provisioning uses an internal endpoint and service credential. Provider sessions and callbacks retain replay identifiers. |
| Infrastructure | Service databases use individual credentials. The Compose demo binds management and portal ports to loopback. TLS, managed key rotation, and individual broker credentials belong in a shared deployment. |

## 5. Proposed customer-care chat

Expose a WSS route through the gateway to a future Chat service. A signed-in customer opens a conversation and a customer-care agent with the appropriate role accepts it. Check the user and conversation membership on every message. Store the conversation ID, sender, timestamp, and sequence number in the Chat database before acknowledging a message. On reconnect, the client requests messages after its last received sequence number. Use encrypted transport, a browser origin allowlist, session expiry checks, and message limits. When Chat runs on multiple instances, a shared event channel can relay updates to instances holding the conversation’s active connections. This is an architectural design for the optional functionality. [OWASP WebSocket security guidance](https://cheatsheetseries.owasp.org/cheatsheets/WebSocket_Security_Cheat_Sheet.html)

## 6. Demonstration and assumptions

The demo uses an existing synthetic subscriber, a mock verification inbox, a simulated card provider, a simulated roaming provider, and simulated deliveries. The integrated demo runs on port 8081. The baseline smoke checks cover account and checkout through the gateway. The Telco smoke check exercises activation, deactivation, a repeated no-op, customer isolation, provisioning recovery, and persisted alert delivery. The monthly workload demonstration pauses Notifications, generates new bills, completes a payment, and resumes Notifications to show the queue draining.

Live integration evidence is recorded separately after running the full Compose stack. See the README for exact commands and the repository’s presentation script for narration.
