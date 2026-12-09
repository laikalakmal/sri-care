# Sri-Care implementation plan and progress tracker

- **Owner** · Laika
- **Assignment** · CSC 4222 Service Oriented Computing, Assignment 4
- **Current milestone** · Run the Compose demo and verify the team handoffs
- **Last reviewed** · 7 December 2026

## What your part delivers

A customer can open current and past bills through the shared API gateway, pay an outstanding bill in a simulated card checkout, and see the outcome in the portal. A simulated monthly bill run generates alerts. The alerts can queue up while customers continue to view and pay bills. Resuming the notification worker processes the backlog.

| You own | Your teammate owns | Shared decisions |
|---|---|---|
| Billing and Payments, mock payment gateway, notification worker, billing pages, and Docker Compose | Accounts, Telco Services, API gateway, React shell and login, provisioning mock, and SMS verification-code sender | Customer identity, API routing, event format, demo fixtures, clean-start verification |
| Implementation diagram, integration patterns, modular-monolith alternative, and your screencast segment | Conceptual diagram, security and chat sections, ESB-led SOA alternative, and their screencast segment | Final architecture rationale, solution PDF, source archive, and narrated screencast |

### Prototype decisions

- Use Java and Spring Boot for Billing, the notification worker, and the payment mock. Use React for the billing pages, PostgreSQL with Flyway migrations, RabbitMQ for alerts, and Docker Compose for the demo. Pin compatible versions with your teammate during setup.
- Use one Compose PostgreSQL instance with a database and credentials per service that persists data. Billing owns bills, payment attempts, and pending events. The worker owns delivery records. The mock owns checkout sessions. Services exchange data through APIs and events.
- Use LKR and full-balance payments. Seed two login-capable demo customers, with a current unpaid bill and a past paid bill for the primary customer and a separate bill for the second. Use synthetic customer data and fixture-based notification destinations or channel labels.
- Choose PayHere as the proposed external card provider. The local mock models hosted checkout and a later callback using the project's JSON contract. Document the mapping to PayHere's actual form-based checkout and notification format. [PayHere Checkout API](https://support.payhere.lk/api-%26-mobile-sdk/checkout-api)
- Use a small monthly billing batch for development and roughly 50 customers for the screencast. Seed synthetic customers for the larger batch and trigger it through a Compose-only demo command. Generate one bill per customer per period.

## Integration contract

These are proposed defaults. Confirm them with your teammate at the first checkpoint and record changes here before connecting the implementations. Use matching fixtures so both members can develop in parallel.

The [Accounts, Telco, and Gateway plan](accounts-telco-gateway-plan.md) contains the matching handoffs and your teammate’s implementation checklist.

| Surface | Proposed agreement | Ownership |
|---|---|---|
| Identity | Accounts issues a signed token with the immutable customer ID in its subject. Agree on the issuer, audience, verification key, and two predetermined customer IDs. | Teammate owns token issuance and gives you a dev token or working test login. You verify credentials and record ownership in Billing. |
| HTTP | Route both the collection and nested paths under `/api/bills` and `/api/payments` through the gateway. | Teammate owns gateway routes and authenticated React request helper. You own billing contracts and handlers. |
| React | The shared shell owns navigation and authentication. Billing pages mount under `/bills`. After checkout, return to the bill page and query Billing for payment status. | Teammate mounts your feature. You own the billing screens. |
| Payment mock | Billing opens a checkout session over the Compose network. The mock returns a browser-accessible checkout URL and sends the subsequent callback to a Compose-only Billing endpoint. | You own both ends and configure browser-facing and service-facing URLs separately. |
| RabbitMQ | Durable topic exchange `sri-care.events`. A durable notification queue subscribes to the two routing keys below. | You own topology, Billing publisher, and delivery. Teammate publishes the agreed Telco event. |
| Compose | Agree on service names, readiness endpoints, published ports, and environment variable names. | You own Compose. Teammate provides Accounts, Gateway, and Telco startup requirements. |

### Customer-facing HTTP

| Request | Successful result | Important cases |
|---|---|---|
| `GET /api/bills` | `200` with the caller's bills, newest first | An empty history returns an empty list. |
| `GET /api/bills/{billId}` | `200` with period, issue date, due date, amount, currency, and status | Unknown or another customer's bill returns `404`. |
| `POST /api/bills/{billId}/payments` | Create or resume an attempt. Return `paymentId`, status, and the checkout URL when available. | Repeat requests reuse a pending attempt. An already-paid bill returns `409`. A temporary gateway error leaves a resumable attempt. |
| `GET /api/payments/{paymentId}` | `200` with status and bill ID | Unknown or another customer's payment returns `404`. This endpoint supplies the result shown after checkout. |

Use the same JSON error shape across these routes and `401` for missing or invalid authentication. Billing finds the amount from the stored bill. Use fixed-scale decimal storage and decimal strings in JSON. Use a bounded provider timeout and leave a visible pending state if confirmation takes longer than the frontend polling window.

### Internal payment handoff

| Direction | Proposed endpoint and contract |
|---|---|
| Billing → mock | `POST /internal/checkout-sessions` accepts the merchant order reference, amount, currency. Configure the return origin in the mock environment. Return a provider payment reference and browser checkout URL. A repeated request for the same order and amount returns the original session. |
| Browser → mock | `GET /checkout/{sessionId}` opens hosted checkout. Approve, decline, and cancel record a simulated outcome and redirect back to the bill page. |
| Mock → Billing | `POST /internal/payment-callbacks/mock` sends the provider event ID, merchant order reference, provider payment reference, outcome, amount, and currency. Sign the timestamp and raw payload with HMAC-SHA256. Retrying uses the same event ID with a fresh timestamp and signature. |

Apply consistent locking when creating an attempt and accepting a callback. Lock the bill before its attempt so the already-paid check and state updates cannot race. If the provider callback arrives before the checkout-session response has been stored, the later session response only fills in checkout metadata. A valid repeat callback gets a successful acknowledgement. Map invalid signatures and mismatched data to explicit rejection responses without exposing secrets.

### Notification messages

Use a common envelope with `eventId` (UUID), `type`, `version`, `occurredAt` (UTC), `customerId`, and a `data` object. Republish with the same event ID.

| Routing key | Type | Data |
|---|---|---|
| `billing.bill-issued.v1` | `BillIssued` | `billId`, `billingPeriod`, `dueDate` |
| `telco.service-status-changed.v1` | `ServiceStatusChanged` | `serviceId` and `status`, such as `ACTIVATED`, `DEACTIVATED`, `SERVICE_ISSUE`, or `DISCONNECTION_SCHEDULED` |

Use fixtures to simulate service issues or disconnection warnings if the provisioning flow only exposes service toggles. Keep templates, demo destinations, and channel preferences in the worker. Persist a delivery result per selected channel. The Accounts verification-code path uses its separate mock sender.

## Implementation and verification checklist

Check a task after its verification passes. Record the test result, command, or artifact path in the progress log and identify the next task. Keep blocked tasks unchecked and record the dependency and its owner. The six-week sequence follows the brief. Fit the milestones to the group's actual deadline.

### Week 1 · Contracts and local startup

- [ ] **SET-01 · Agree on the contract.** Walk through identity, routes, events, and startup with your teammate. Capture one sample signed-in journey and an event fixture per producer. **Verify** both members can identify the same IDs, routes, and event shape.
- [ ] **SET-02 · Create the modules.** Use the common Spring Boot build in `backend` with distinct Billing, Notifications, and mock checkout roles, plus the billing feature area in the shared frontend. Add a health endpoint and local configuration for each backend module. **Verify** all three modules build and boot independently.
- [ ] **SET-03 · Bring up infrastructure.** Add Compose definitions for PostgreSQL and RabbitMQ with its demo management UI. Add named volumes, readiness checks, a sample environment file with placeholders, and Git ignore rules for local secret files. **Verify** clean startup, database access using service DB users, and broker connectivity from the worker.

Review changes in feature-sized branches. Land agreed fixtures and interface changes early so both members can build against them. Coordinate shared Compose and React routing edits with the assigned owner.

### Week 2 · Billing and first team integration

- [ ] **BIL-01 · Define and seed bills.** Migrate a bill table with bill ID, customer ID, billing period, issue and due dates, amount, currency, and `UNPAID` or `PAID` status. Enforce one bill per customer and period. **Verify** the migrations apply to an empty database and the fixtures use agreed IDs.
- [ ] **BIL-02 · Implement bill reads.** Verify the signed token, derive the customer from its subject, and scope the list and detail queries by that ID. **Verify** the authenticated customer sees their own bills and a second customer's ID returns `404`.
- [ ] **BIL-03 · Build bill screens.** Add bill history and details with loading, empty, error, unpaid, and paid states. Show amount in LKR, billing period, due date, and the pay action. **Verify** the screens work against fixtures first and through the gateway afterward.
- [ ] **BIL-04 · Run the first team integration.** Sign in through Accounts, open the bill page, and retrieve a seeded bill through the gateway. **Verify** both members can run this journey using the same fixtures.

### Week 3 · Payment and mock checkout

- [ ] **PAY-01 · Persist attempts.** Add a payment attempt with bill ID, amount/currency snapshot, provider reference, checkout URL, timestamps, and status. Enforce at most one pending attempt per bill. Use the payment ID as the unique merchant order reference. **Verify** concurrent checkout requests for one bill resolve to the same attempt.
- [ ] **PAY-02 · Implement the mock and outbound adapter.** Create sessions idempotently by merchant order reference. Give the browser synthetic approve, decline, and cancel controls. Persist one final outcome per mock session so the same callback can be retried. Call the mock outside the database transaction with a timeout. **Verify** retrying session creation returns the same session and a browser-accessible URL.
- [ ] **PAY-03 · Verify and apply the callback.** Authenticate the raw mock callback and its timestamp with a shared secret. Check the order reference, amount, currency, and provider reference when known. Save a unique provider event ID and apply status changes under a database lock. On approval, update the attempt and bill in one transaction. **Verify** invalid callbacks leave data unchanged, repeat callbacks apply once, and late conflicting events preserve the final status.
- [ ] **PAY-04 · Complete checkout and recovery in the UI.** Open the mock checkout and return to the bill page. Read status from Billing. Show pending for uncertain outcomes and let the customer try again after confirmed decline or cancellation. Retry uncertain session creation using the same order reference. **Verify** all three mock outcomes display correctly and a timeout leaves a resumable attempt.
- [ ] **PAY-05 · Review payment security and consistency.** Exercise ownership, already-paid requests, bad callbacks, duplicate results, and outages. Use environment-provided secrets, a Compose-only callback, and non-sensitive logs. **Verify** the acceptance scenarios A02–A08.

#### Payment state rules

| Current status | Next status | Trigger |
|---|---|---|
| No attempt | `PENDING` | An authorized customer starts paying an unpaid bill. |
| `PENDING` | `PENDING` | The provider result is unknown. Retry or resume the existing session. |
| `PENDING` | `SUCCEEDED` | Verified approval commits the attempt and bill changes together. |
| `PENDING` | `FAILED` or `CANCELLED` | A verified final decline or cancellation leaves the bill unpaid and allows a fresh attempt. |
| Any terminal status | Same terminal status | A repeat callback is idempotent. Record a conflicting outcome for review and retain the committed state. |

### Week 4 · Monthly billing and notifications

- [ ] **NOT-01 · Generate bills and events.** Add a demo-only bill runner. Write each new bill and its `BillIssued` outbox row in the same database transaction. Use the unique customer-period constraint to make reruns safe. **Verify** a rerun for the same period creates zero extra bills or events. [Transactional outbox pattern](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html)
- [ ] **NOT-02 · Publish the outbox to RabbitMQ.** Poll pending rows in bounded batches. Use persistent messages, publisher confirms, and checks for unroutable messages. Mark a row published after a successful routed publish. Keep failures pending for a later retry. **Verify** bills remain available when RabbitMQ is down, and the outbox publishes after broker recovery. [RabbitMQ publisher confirms and consumer acknowledgements](https://www.rabbitmq.com/docs/confirms)
- [ ] **NOT-03 · Persist notification jobs.** Validate each event and create one job per selected channel under a unique `(eventId, channel)` key. Acknowledge the broker message after the job transaction commits. Send permanently invalid messages to a dead-letter queue. **Verify** replay creates one job for each selected channel.
- [ ] **NOT-04 · Deliver and retry.** Implement simulated email, SMS, and push adapters. Persist delivery status (`PENDING`, `SENT`, or `FAILED`), attempt count, and next attempt time. Start with one worker instance and bounded batches. Set three total delivery attempts for transient errors. **Verify** a healthy channel delivers while a failing channel stops at the retry limit.
- [ ] **NOT-05 · Show the backlog and recovery.** Stop the worker, generate about 50 bills, and inspect the RabbitMQ queue. Open and pay a bill while delivery is paused. Resume the worker and inspect the drained queue and channel outcomes. **Verify** the whole scenario is repeatable from a clean start.

For troubleshooting and demo evidence, retain the outbox event ID, routing key, published time, and retry information. Record the callback ID and received time with the linked payment attempt. Record delivery status, attempts, and a non-sensitive error category. Use the database or broker management console to display these outcomes.

### Week 5 · Team integration and failure checks

- [ ] **INT-01 · Complete shared Compose startup.** Wire in Accounts, Gateway, Telco, the provisioning mock, and the portal. Update the repo README with the clean-start command, demo login, bill-run command, and worker pause and resume commands. **Verify** a fresh checkout starts with those instructions.
- [ ] **INT-02 · Verify teammate events.** Consume the activation event and simulate an issue or scheduled disconnection event. **Verify** each produces the expected notification results using the agreed envelope.
- [ ] **INT-03 · Run the acceptance scenarios.** Keep replay, rerun, ownership, and duplicate delivery cases repeatable. Record manual demo commands for broker and worker recovery. **Verify** every scenario below has an observed result and evidence.
- [ ] **INT-04 · Rehearse each other's flows.** Your teammate runs your demo from the README and you run their account and provisioning flows. **Verify** initial setup and all main scenarios work as one prototype.

### Week 6 · Report, screencast, and handover

- [x] **SUB-01 · Draw the implementation architecture.** Show the shared REST entry point for the web and future apps, gateway, services, data ownership, mocks, and RabbitMQ. Label requests, the payment callback, and asynchronous events. **Verify** the diagram matches Compose and the report explains how it relates to the conceptual diagram and proposed chat design.
- [x] **SUB-02 · Write the integration rationale.** Explain synchronous request–response for bill reads, the shared gateway, Publish/Subscribe for notifications, the payment adapter, the callback correlation ID, and the local transaction with outbox. Compare your modular-monolith alternative with the final design and review the teammate's ESB-led SOA alternative. **Verify** the report ties each pattern and trade-off to this scenario.
- [x] **SUB-03 · Supply security and recovery details.** Document ownership enforcement, token validation, callback authenticity and integrity, the checkout boundary, secret handling, retries, and log hygiene. Explain synthetic data, the mock-to-provider mapping, and the redundancy a production deployment would need beyond a single Compose host. **Verify** documented controls match the implemented flow.
- [ ] **SUB-04 · Record your screencast segment.** Follow the sequence below and narrate your portion. Combine it with the teammate's segment. **Verify** both members speak and the full video is under ten minutes, with legible screens and audio.
- [ ] **SUB-05 · Review the submission bundle.** Check the solution PDF, both members' index numbers, compressed source code, and final screencast. Ensure the archive contains run instructions, migrations, mocks, and synthetic fixtures. Inspect the archive for secrets. **Verify** both members can open the deliverables and have checked the email and VLE requirements in the brief.

## Acceptance scenarios

| ID | Exercise | Expected result |
|---|---|---|
| A01 | Start from a clean checkout, log in, and navigate to bills. | The gateway serves the current and past bills for that customer. |
| A02 | Request another customer's bill or payment. | Returns `404` with no record details. Missing authentication returns `401`. |
| A03 | Approve a mock payment and return to the browser. | The attempt succeeds once, the bill becomes paid, and the portal displays the stored result. |
| A04 | Decline or cancel, then start a new checkout. | The bill stays unpaid and another attempt becomes available. |
| A05 | Start the same checkout twice or interrupt session creation. | One pending attempt and mock session are reused. |
| A06 | Replay a verified callback and then deliver a conflicting one. | A single payment is applied and the final status is preserved. |
| A07 | Send an invalid signature or a mismatched amount or currency. | The callback is rejected and bill and payment state stay as they were. |
| A08 | Simulate a slow or unavailable mock gateway. | The response returns within the configured limits. Bill history remains available and checkout can resume. |
| A09 | Run monthly billing twice for the same period. | One new bill and one event per customer for that period. |
| A10 | Stop RabbitMQ, run billing, and restart RabbitMQ. | New bills remain available and pending events publish after broker recovery. |
| A11 | Stop only the worker, generate a fresh period, and pay a bill. | The queue grows, payment succeeds, and resuming the worker drains the queue. |
| A12 | Replay an event and simulate a failed delivery channel. | Jobs are deduplicated. Healthy channels deliver and the failing channel reaches its retry limit. |
| A13 | Activate a service and trigger a simulated issue or disconnection alert. | The corresponding Telco events produce worker delivery records. |

## Screencast sequence

| Time | Show |
|---|---|
| 45 seconds | Gateway, Billing, payment provider adapter, RabbitMQ, and worker. Explain the roles of REST and messaging. |
| 60 seconds | Bill history, pause the worker, run monthly billing, and show the queue growing. |
| 75 seconds | Pay an unpaid bill with the worker paused. Show the confirmed payment and updated bill. |
| 45 seconds | Resume the worker. Show the queue draining and one delivery outcome. |

## Lecture and brief references

| Source | Use in the report |
|---|---|
| Assignment brief, sections 4–6 | Submission materials, conceptual and implementation designs, two alternatives, security, best-effort alerts, mocks, and chat design. |
| Lecture 03, slides 22–24 and 37–42 | Three-tier conceptual view and Publish/Subscribe. |
| Lecture 04, slides 24–25, and Lecture 06, slide 23 | External API adapter and the merchant order ID as the callback correlation identifier. |
| Lecture 06, slides 6–12 and 34 | ESB-led mediation and orchestration for mixed-interface integrations. |
| Lecture 07, slides 23–26 and 30–41 | API gateway, mixed synchronous and asynchronous communication, and partial failures. |
| Lecture 08, slides 6–14 and 23–24 | Events, database-to-broker consistency, duplicate events, and container deployment. |
| Lecture 09, slides 7–12, and Lecture 10, slides 7–12 | Atomic payment and bill updates and isolation from a slow or unavailable component. |

## Progress log

| Date | Status | Evidence or next action |
|---|---|---|
| 7 Dec 2026 | Plan ready. Repository baseline checked. | `main` contains the initial README commit `236a3c6`. Start with **SET-01**. Confirm the token, fixture, and gateway contract with your teammate. Prepare the module layout and infrastructure for **SET-02** and **SET-03** as implementation starts. |

At the end of each working session, update the checkboxes, record which checks ran, and name the next task. For a teammate dependency, use the agreed fixtures to keep local work moving and record what still needs integration. The final log entry should link the verified run instructions and name the submission artifacts.

### Implementation evidence

| Items | Evidence and remaining verification |
|---|---|
| SET-01, BIL-04, INT-01, INT-02, INT-04 | The standalone demo follows the proposed identity claims, customer IDs, gateway paths, and Telco event envelope. Confirm these with your teammate and rerun the flows with their Accounts, Gateway, and Telco services. |
| SET-02, SET-03, BIL-01–03, PAY-01–05, NOT-01–05 | Implemented in the local checkout. Maven’s offline profile compiles the cached Java slice and runs the callback and event-contract tests. The merged Compose configuration, demo gateway syntax, and smoke-script syntax pass. The Docker daemon denies this session access, and the RabbitMQ and React build dependencies are unavailable in its offline caches. Full builds, database migrations on startup, broker tests, and the browser demo remain to be verified. |
| INT-03 | The HTTP smoke script checks A01–A05 and A09 against a running standalone demo. The README has manual steps for broker recovery and backlog checks. Record observed results for all acceptance scenarios once the appropriate stack is running. |
| SUB-01–03 | [Billing report section](billing-report-section.md) includes the implementation diagram, integration rationale, alternative, and the billing/security material for the team report. The diagram distinguishes the implemented standalone slice and the team integration points. |
| SUB-04–05 | [Screencast segment and rehearsal checks](billing-screencast.md) are ready. Live recording, both voices, the combined report, and final submission preparation depend on a working integrated run. |

**Next check:** On a machine with Docker access, start both Compose files using the README. Run the HTTP smoke script, then pause and resume Notifications during a new bill run. Record the results here before checking off the associated tasks.

### Integrated portal update

The combined stack now exposes the Billing and Telco flows through the Gateway at port 8081. The Billing Maven tests passed. The runtime checks against the merged stack could not start in this session because Docker socket access is blocked. The integrated demo and its three smoke scripts are documented in the README. The [combined solution document](sri-care-solution.md) and [screencast](combined-screencast.md) include both contributors' flows.
