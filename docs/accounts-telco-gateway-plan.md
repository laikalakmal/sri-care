# Sri-Care teammate implementation plan

- **Assignment** · CSC 4222 Service Oriented Computing, Assignment 4
- **Your part** · Accounts, Telco Services, API Gateway, and the React app shell
- **First milestone** · Sign in as a shared demo customer and open a seeded bill through the gateway

## What you’ll deliver

An existing Sri Tel subscriber can register without staff assistance, sign in, recover or change their password, and activate or deactivate a service such as international roaming. The React portal provides one authenticated entry point for those features and Laika’s billing pages. Service changes use a mocked vendor REST API and produce events that Laika’s notification worker can deliver.

| You own | Laika owns | You verify together |
|---|---|---|
| Accounts and mock verification SMS, Telco Services and provisioning mock, API Gateway and React shell | Billing and Payments, mock card checkout, notification worker, billing screens, and the root Docker Compose setup | One sign-in and bill lookup through the gateway, successful service-event delivery, and a clean startup |
| Conceptual diagram, security considerations, chat design, ESB-led SOA alternative, and your narration | Implementation diagram, integration-pattern rationale, modular-monolith alternative, and billing/notifications narration | Final architecture rationale, solution PDF, source archive, and narrated screencast |

The Phase 1 Maven modules are `services/accounts`, `services/telco`, `services/gateway`, and `services/provisioning-mock`. The portal shares the existing React project. The verification SMS mock can be a small adapter and isolated demo inbox inside Accounts.

## Agree on these handoffs first

### Phase 1 baseline for review

The Compose scaffold starts Accounts, Telco, the provisioning mock, and Gateway as separate Java 21 applications. The new Maven reactor pins Spring Boot 4.0.10 and Spring Cloud 2025.1.5. Billing's independent build integrates over HTTP and RabbitMQ. [Spring release compatibility](https://spring.io/blog/2026/11/20/spring-cloud-2025-1-5-has-been-released/)

Use the following baseline for Phase 2 after both contributors confirm it.

| Boundary | Contract |
|---|---|
| Identity | Accounts signs RS256 JWTs with the immutable customer ID in `sub`, issuer `urn:sri-care:accounts`, and audience `sri-care-api`. Use an internal JWKS at `http://accounts:8080/internal/jwks`. Gateway, Billing, and Telco validate signature, issuer, audience, expiry, and subject before using a token. |
| Browser session | Accounts owns the server-side session. The same-origin portal uses an opaque `HttpOnly; SameSite=Lax` session cookie under `/api`, with `Secure` over HTTPS. The Gateway checks the session through an internal Accounts endpoint and forwards a short-lived signed access token. Logout invalidates the session and clears the cookie. |
| CSRF | The portal fetches a CSRF token from `GET /api/auth/csrf` and sends it in `X-CSRF-Token` on browser writes, including login. The Gateway checks it against the server-issued token for the browser's pre-login context or authenticated session. Replace the pre-login token when a session is established. The bootstrap response is same-origin and uses `Cache-Control: no-store`. |
| Fixtures | `CUST-001` and `CUST-002` are existing accounts aligned with Billing's data. `CUST-003` is an eligible, unregistered subscriber. The Phase 1 migrations establish the database boundaries. Accounts seeds the synthetic identities in Phase 2. |
| Routing | Preserve `/api/auth` for Accounts, `/api/bills` and `/api/payments` for Billing, and `/api/services` for Telco, including nested routes. Use `401` for missing or expired authentication, `403` for a rejected CSRF check, and a safe JSON `message` on business errors. Keep provider callbacks, JWKS, and provisioning endpoints internal. |
| React | The shell and the billing components share the same frontend. Keep `request(path, options?)` returning parsed JSON or throwing an error. Preserve the bill and payment return paths and query parameters across sign-in. Phase 1 serves the Account, Services, and Billing landing pages. |
| Events | Publish `ServiceStatusChanged` v1 on `sri-care.events` with routing key `telco.service-status-changed.v1`. Use the envelope below and retain the event ID across retries. The existing notification worker owns the queue and bindings. |
| Persistence | Accounts, Telco, and the provisioning mock each own a database and login on the shared PostgreSQL instance. The Phase 1 database initializer supports a fresh or existing volume. Each service applies its own Flyway migrations before reporting ready. |

The milestone for the first integrated run is a successful Accounts sign-in as `CUST-001` followed by a seeded bill lookup through the shared Gateway. The Phase 1 overlay serves the portal shell and health endpoint. The Phase 2 overlay enables account and protected API routing.

### Phase 2 implementation notes

- Accounts stores the digest of each opaque browser session ID and its CSRF token in PostgreSQL. A successful login consumes the pre-login session and issues a new session and CSRF token. Logout revokes the session. Accounts issues an RS256 access token for a verified session when the Gateway calls the private resolution endpoint.
- The Gateway validates tokens before forwarding their bearer identity to Billing or Telco. Browser cookies and CSRF headers stay out of business-service requests. The Telco route uses the same protection and serves the roaming API.
- The integrated mock checkout uses the portal origin. Gateway publishes only its hosted checkout route. Checkout-session creation and the payment callback use the private service network. The standalone billing demonstration uses its own gateway and provider port.
- The demo uses one Accounts instance with a startup-generated signing key and a unique key ID. The configured session cookie is secure by default and the loopback overlay explicitly permits HTTP. A shared deployment would use HTTPS, a managed signing key with rotation, and private service credentials.

Use the original checklist below to review the baseline with Laika in Week 1. The [Billing, Payments, and Notifications plan](billing-payments-notifications-plan.md) has the companion billing endpoints and event definitions.

| Handoff | Agreement to confirm | What you give Laika |
|---|---|---|
| **Identity** | Use a signed JWT with the immutable `customerId` in its `sub` claim. Proposed issuer `urn:sri-care:accounts`, audience `sri-care-api`, and RS256 signing. Agree on how to load verification keys, such as Accounts exposing an internal JWKS endpoint at `/internal/jwks`. Validate signature, expiry, issuer, and audience at the gateway and in each protected service. | Claim names and values, Compose JWKS address or local public-key setup, and a test-token generator or working demo login. Test keys and tokens use synthetic fixtures. |
| **Customer fixtures** | Choose two stable, login-capable customer IDs. Use a third, unregistered subscriber to show self-service registration without consuming a customer that has seeded bills. Suggested IDs are `CUST-001`, `CUST-002`, and `CUST-003`. | Fixture IDs, synthetic subscriber details, and a repeatable way to obtain the demo credentials. |
| **Gateway routes** | Keep collection and nested routes under `/api/auth`, `/api/bills`, `/api/payments`, and `/api/services`. Preserve the path unless both owners agree on a rewrite. Keep provider callbacks, mocks’ internal APIs, and demo controls on the internal Compose network. | Routing table, gateway base URL, and a sample authenticated request through the gateway. |
| **React** | You own layout, login state, routing, and a shared authenticated request helper. Mount the billing feature at `/bills`, including details and the checkout return page. Agree on how the helper sends credentials and handles `401` so login can resume the original route. | Helper interface, mount point, and a sample protected page. Laika can build the billing pages against sample responses before integration. |
| **RabbitMQ** | Publish to durable topic exchange `sri-care.events` with routing key `telco.service-status-changed.v1`. Keep the same event ID when retrying. Laika owns the notification queue and its bindings. | One sample activation event and one simulated service issue or disconnection event. |
| **Compose** | Agree on service names, internal ports, health endpoints, DB schemas and variables, and RabbitMQ connection variables. Publish only the ports needed for the demo. | Dockerfiles, startup order and health details, environment variable names with placeholder examples, and migration instructions. Laika applies root Compose changes. |

[Spring Security JWT resource server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html)

### Account API

| Request | Behaviour |
|---|---|
| `POST /api/auth/register/start` | Accept a phone number, normalize it, and create a registration challenge when the subscriber is eligible. Return a generic `202` response with an opaque request reference. |
| `POST /api/auth/register/complete` | Check the request reference, verification code, and new password. Consume the code and create the account in one transaction. Keep the original subscriber’s customer ID. |
| `POST /api/auth/login` | Verify the password, then establish an authenticated session. Use a generic error for invalid credentials. |
| `GET /api/auth/me` | Return the signed-in customer’s ID and basic display details. The React shell uses it to restore login state. |
| `POST /api/auth/password/reset/start` | Return a generic `202` response and issue a reset challenge through the registered SMS channel for eligible accounts. |
| `POST /api/auth/password/reset/complete` | Verify and consume the reset challenge, update the password hash, and return the user to sign-in. |
| `POST /api/auth/password/change` | Require authentication and the current password before updating the password. |
| `POST /api/auth/logout` | End the browser session and return the shell to sign-in. |

**Browser handoff to decide in Week 1.** A proposed same-origin setup keeps the demo session in an HttpOnly, SameSite=Lax cookie scoped to `/api`. Use HTTPS and the Secure flag in deployment. Give the shared request helper a CSRF token for state-changing browser requests. At the gateway, validate the browser credential and forward the verified JWT as a bearer token, so Billing and Telco use the same authorization contract as other clients. Clear the cookie on sign-out and use a short access-token lifetime. Include the checkout return in the Week 2 routing test so Laika can rely on the login persisting across navigation. [OWASP session management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html) · [OWASP CSRF prevention](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html)

For registration and reset, use short-lived, one-time challenges with a purpose, attempt limit, and resend limit. Generate codes with a cryptographically secure random generator and store a keyed digest. Use generic initiation responses for eligible and ineligible numbers. Deliver the code through the isolated demo inbox, with account codes and passwords excluded from ordinary logs and API responses. Use Spring Security’s password encoder for stored credentials. [OWASP password recovery guidance](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html)

### Telco and provisioning API

| Request | Behaviour |
|---|---|
| `GET /api/services` | Return the available demo services and the signed-in customer’s confirmed status. Use international roaming for the complete flow. |
| `PUT /api/services/{serviceId}` | Accept the desired state, for example `{"active":true}`. Use the caller's verified customer ID and return the confirmed result or a recoverable pending status. |
| `GET /internal/subscribers/{customerId}/services/{serviceId}` | Provisioning mock returns the vendor-side state. Telco uses it to reconcile an uncertain operation. |
| `PUT /internal/subscribers/{customerId}/services/{serviceId}` | Provisioning mock accepts the desired state and an operation ID. Repeating the same operation ID returns the same outcome. |

Keep one pending operation per customer and service. Send the same operation ID when retrying after a timeout. Persist the confirmed state and pending event in a single Telco transaction once provisioning succeeds. Publish the event asynchronously with the same event ID across retries. During an uncertain operation, show a pending state and allow a retry or status check using the same operation. A confirmed no-op produces no additional status-change event. Use an adapter to keep the vendor response format out of the customer API.

The integrated Compose setup exposes international roaming under **Services**. Both Telco and the provisioning mock treat a customer with no stored roaming state as inactive. Telco uses the verified JWT subject to identify the customer. A pending change can be resumed from the same page even after a refresh.

Run `python3 scripts/smoke-telco.py --exercise-outage` against an isolated demo stack to stop and restart the provisioning mock and check that a retry reuses the saved operation ID.

### Event example for Laika

Publish on `sri-care.events` using `telco.service-status-changed.v1` after a confirmed service change.

```json
{
  "eventId": "11111111-1111-4111-8111-111111111111",
  "type": "ServiceStatusChanged",
  "version": 1,
  "occurredAt": "2026-12-07T04:00:00Z",
  "customerId": "CUST-001",
  "data": {
    "serviceId": "international-roaming",
    "status": "ACTIVATED"
  }
}
```

Use `DEACTIVATED` for the reverse flow. Use a fixture with `SERVICE_ISSUE` or `DISCONNECTION_SCHEDULED` to demonstrate that those alerts travel through the shared notification path. Keep account verification codes on their own sender so monthly alerts and verification can be tested independently.

## Six-week implementation checklist

Check a task once its verification passes. Record the test output or demo evidence in the progress log. If a handoff is pending, continue with the shared fixture and write down the owner and outstanding check. Adjust the pace to the group’s actual deadline.

### Week 1 · Contracts and module setup

- [ ] **TEAM-01 · Agree on the handoffs.** Confirm identity claims, the two billing customer IDs and separate registration fixture, routes, event shape, and browser session approach. **Verify** Laika can use the public key or demo login and identify the same IDs and routes. Pairs with Laika’s **SET-01**.
- [ ] **TEAM-02 · Scaffold the backend modules and frontend shell.** Make Accounts, Gateway, Telco, and the provisioning mock start independently. Add readiness checks, environment placeholders, and the initial React navigation. **Verify** each app starts from the documented command and the shell renders the intended routes.
- [ ] **TEAM-03 · Hand off startup details.** Provide Dockerfiles and agree on Compose service names and ports with Laika. Document any health check or migration order. **Verify** both members can connect a module to the shared database on their own machines.

### Week 2 · First login and bill lookup

- [x] **ACC-01 · Seed subscribers and existing accounts.** Migrate the subscriber and account data, enforcing unique phone numbers and one account per subscriber. Seed the two sign-in customers and the unregistered subscriber. **Verify** the agreed customer IDs match Laika’s bill fixtures.
- [x] **ACC-02 · Implement login and identity.** Add password verification, signed tokens, login state, and logout. Provide the local verification key or JWKS route. **Verify** a valid token identifies the expected subject, and expired tokens and tokens for another audience are rejected.
- [x] **GW-01 · Configure gateway forwarding.** Set the route prefixes for Accounts, Billing, Payments, and Telco. Preserve intended paths and validate credentials on protected routes. **Verify** the bills collection and nested paths reach Billing, unauthorized requests return `401`, and the internal payment callback and provisioning endpoints stay private.
- [x] **UI-01 · Connect the shell.** Build login, protected routes, logout, and the authenticated request helper. Mount Laika’s screens under `/bills` when available. **Verify** a signed-in demo user can open a seeded bill through the gateway, reload the bill page, and navigate back from a mock checkout route. Pairs with Laika’s **BIL-04**.

### Week 3 · Registration and password flows

- [x] **ACC-03 · Build registration challenges and the demo sender.** Check the subscriber registry and deliver codes to the mock inbox. Use expiry, resend and attempt limits, and a challenge purpose. **Verify** a valid existing subscriber can get a code and the initiation response has the same shape for an ineligible number.
- [x] **ACC-04 · Complete registration.** Accept the valid code and password, then atomically consume the challenge and create the account. Connect the registration pages. **Verify** the new account signs in with its original customer ID, and a reused code or concurrent duplicate submission cannot create a second account.
- [x] **ACC-05 · Implement password recovery and change.** Add the reset pages and signed-in password change form. Require the current password for a signed-in change and a verified challenge for recovery. Define the effect on the current session and token lifetime. **Verify** the old password fails after each update, the new one works, and a consumed or expired reset code is rejected.

### Week 4 · Telco action and event delivery

- [x] **TEL-01 · Build the provisioning mock and Telco adapter.** Seed roaming state per customer. Support read, desired-state update, and repeat operations with the same ID. Add demo scenarios for failure and timeout. **Verify** repeated updates with one operation ID produce one change.
- [x] **TEL-02 · Build the Telco API and state handling.** Own state by customer ID and service ID. Reserve one pending operation at a time and call the provider outside the database transaction. Confirm or reconcile the operation before showing the final state. **Verify** a timeout shows pending or a recoverable error, a later retry resolves correctly, and the second customer’s state is independent.
- [x] **TEL-03 · Connect the service management screen.** Show the current state and offer activate or deactivate. Show pending, success, and recoverable errors. **Verify** roaming can be activated, refreshed, and deactivated through the gateway.
- [x] **TEL-04 · Publish service events.** Store a pending event with the confirmed state, then publish in the background to the agreed exchange. Mark each event published after broker confirmation and routing checks, and reuse the ID on retries. Add a fixture for a service issue or disconnection warning. **Verify** Laika’s worker accepts both the activation and the fixture event. Pairs with Laika’s **INT-02**.

### Week 5 · Full system integration

- [ ] **TEAM-04 · Bring up all services with Laika.** Run the shared Compose setup from a fresh checkout and check that service settings, seeded data, and browser credentials agree. **Verify** both members can run sign-in, bill lookup, mock checkout, service activation, and notifications using the same instructions.
- [x] **TEAM-05 · Exercise the acceptance scenarios.** Record the expected and observed outcomes below. Cover security-sensitive state changes with repeatable checks. **Verify** account recovery and provisioning continue to behave predictably across a restart and the shared worker receives the expected Telco event.
- [ ] **TEAM-06 · Rehearse the complete demo.** Run Laika’s bill and notification demo using the README. Have Laika run registration and roaming. **Verify** both members can drive the demo and know which logs or screens to inspect when a dependency is unavailable.

### Week 6 · Report, screencast, and submission

- [ ] **REP-01 · Draw the conceptual architecture.** Show web and future iOS/Android clients, a common gateway, business capabilities, external provider boundaries, persistence, and asynchronous notifications. Add the proposed customer-care chat path. **Verify** the concepts match Laika’s implementation diagram and the brief.
- [ ] **REP-02 · Write the ESB-led SOA alternative.** Sketch an ESB between the portal and services. Explain where it would route requests, orchestrate steps, or translate provider formats. Explain the trade-offs for Sri-Care’s two REST providers and the independently scaling alert worker. **Verify** the report includes this alternative, Laika’s modular-monolith alternative, and a joint rationale for the chosen architecture.
- [ ] **REP-03 · Write the security considerations.** Cover subscriber verification, password recovery, secure password storage, token validation, ownership checks, browser session protection, and secrets and logs. Incorporate Laika’s payment and callback controls. **Verify** every described control can be demonstrated or is identified as a deployment recommendation.
- [ ] **REP-04 · Describe the proposed chat design.** Document customer and agent roles, an authenticated WebSocket route through the gateway, authorization per conversation, stored messages, timestamps, and reconnect with history. Explain origin checks, encrypted transport, session expiry, and handling multiple instances if needed. Chat implementation is optional under the brief. **Verify** the design shows how a conversation can resume after a disconnect. [OWASP WebSocket security guidance](https://cheatsheetseries.owasp.org/cheatsheets/WebSocket_Security_Cheat_Sheet.html)
- [ ] **REP-05 · Record and combine the deliverables.** Narrate about four minutes. Show the architecture, register using the demo SMS inbox, sign in, and activate or deactivate roaming. Combine your segment with Laika’s. **Verify** both contributors speak, the complete video is under ten minutes, the PDF has both index numbers, and the compressed source contains runnable instructions and synthetic fixtures. Check the email and VLE submission routes in the brief together.

## Acceptance scenarios

| ID | Exercise | Expected outcome |
|---|---|---|
| T01 | Register the seeded but unregistered subscriber using the delivered code. | One account is created under its existing customer ID and can sign in. |
| T02 | Try an unknown number, an expired code, and a replayed code. | Initiation uses the generic response. Expired and replayed codes are rejected. |
| T03 | Recover a password using the SMS inbox. | The new password can sign in, the old password is rejected, and the code is consumed. |
| T04 | Change a password from an authenticated account. | Correct current credentials allow the change. Wrong credentials are rejected. |
| T05 | Open the billing page through the gateway and revisit it via the checkout return route. | Billing sees the same customer ID. The gateway rejects a missing or invalid credential on a protected request. |
| T06 | Set roaming active, repeat the desired state, then deactivate. | The UI matches the confirmed vendor state. The repeated no-op creates no extra event. |
| T07 | Delay or stop the provisioning mock during activation. | The UI shows a recoverable pending or error state. A retry uses the same operation ID and reconciles the final state. |
| T08 | Switch to the second demo customer. | Service state is scoped to that customer. The billing handoff preserves the second customer’s identity too. |
| T09 | Publish activation and simulated service issue or disconnection events. | Laika’s worker accepts the agreed envelope and records delivery outcomes. |
| T10 | Start from a fresh checkout and load the shared demo. | Accounts, gateway, billing, provisioning, and notifications work together using the documented startup commands. |
| T11 | Submit a state-changing browser request with the session cookie and a missing or invalid CSRF token. | The gateway rejects the request and preserves the stored account, billing, or service state. |

### Phase 5 verification on 13 December 2026

The documented Compose startup command passed from a fresh local clone of `main` at `42259a0`, with a uniquely named Compose project and fresh volumes. Nine long-running services reported healthy, the database initializer exited successfully, and Flyway applied the expected migrations in all six service databases.

| Scenarios | Observed result |
|---|---|
| T01, T02 | Two concurrent registration submissions produced one account for `CUST-003`. An unknown phone received the generic response. Expired and consumed codes were rejected, and a different browser could not read the demo SMS code. |
| T03, T04 | A pending recovery challenge and an existing session survived an Accounts restart. Recovery and password change rejected the previous password and revoked existing sessions. The signed-in change rejected incorrect current credentials. |
| T05, T08, T11 | The integrated billing and checkout smoke test passed. A second customer could not read the first customer’s bill, payment, or alerts. Protected routes rejected anonymous requests and state-changing requests with missing or stale CSRF tokens. |
| T06, T07 | Activation and deactivation passed through the Gateway. The provisioning-outage test preserved the pending operation ID across a retry, rejected a conflicting operation, and suppressed an event on a confirmed no-op. |
| T09 | Roaming, service issue, and disconnection events produced customer-scoped deliveries. A confirmed roaming change made during a RabbitMQ outage reached the Alerts API after RabbitMQ restarted. |
| T10 | Chrome returned to **Alerts** after sign-in, displayed the three bill deliveries for the customer, retained roaming state after refresh, confirmed a mock checkout, and signed out. |

The billing backlog test queued 50 bill events while Notifications was stopped. Checkout confirmed during the pause. After recovery the queue drained and PostgreSQL held 149 simulated delivery records for those 50 events, including three channels for `CUST-001` and two for `CUST-002`.

The second team member’s clean run and the joint demo rehearsal remain open under **TEAM-04** and **TEAM-06**.

## Lecture and brief references for your report

| Source | Where to use it |
|---|---|
| Assignment brief, sections 4–6 | Source bundle, solution PDF, narrated screencast, shared mobile and web logic, self-registration, and the optional chat implementation with a documented design. |
| Lecture 03, slides 22–24 and 28–32 | Three-tier conceptual architecture and SOA. |
| Lecture 04, slides 24–25, and Lecture 06, slides 6–12 and 34 | Vendor adapter and comparison with ESB-led integration. |
| Lecture 07, slides 23–26 and 30–41 | Gateway, synchronous REST, asynchronous messaging, and partial failures. |
| Lecture 08, slides 6–14 | Service events, eventual consistency, and reliable handoff to the broker. |

## Progress log

| Date | Status | Evidence or next action |
|---|---|---|
| 7 Dec 2026 | Plan ready. Shared contract pending agreement. | Start with **TEAM-01** and exchange the identity, fixture, routing, and event examples with Laika. Then scaffold the modules and complete the shared sign-in and bill lookup. |
| 8 Dec 2026 | Phase 1 scaffold verified locally. Contract review with Laika is pending. | Maven and both frontend builds passed. All four services became healthy on a fresh Compose run and on a rebuild with the existing database volume. Verified the three Flyway migrations, database role isolation, Chrome navigation, and the standalone billing smoke test. |
| 8 Dec 2026 | Phase 2 sign-in and Billing handoff verified locally. | Gateway token tests and the Phase 2 smoke check passed. In Chrome, `CUST-001` signed in, reloaded a seeded bill, approved the mock checkout, returned to a paid bill, and signed out. |
| 8 Dec 2026 | Phase 3 account self-service verified locally. | Chrome registration, recovery, and password changes passed. The Phase 3 smoke check covered duplicate submissions, code isolation, the attempt limit, and session revocation. An expired code was rejected, and the Phase 2 billing smoke check still passed. |
| 8 Dec 2026 | Telco implementation and combined materials prepared. | The new service sources compiled against the locally cached Java libraries. Two provisioning HTTP tests passed. The live checks are pending because Docker socket access is blocked in this session and the pinned Maven parent is absent from the cache. See the README for the integrated checks and the combined screencast. |
| 13 Dec 2026 | Phase 5 local integration verified. | Fresh checkout, database migrations, account recovery after restart, provisioning recovery, checkout during an alert backlog, RabbitMQ recovery, and Chrome workflows passed. |

In each working session, check off verified tasks, record the relevant test or demo result, and name the next task. Flag any change to a customer ID, route, token claim, or event field in both plans before integrating it.
