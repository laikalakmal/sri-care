# Sri-Care

Sri-Care is a service-oriented customer self-care prototype for CSC 4222. The billing slice includes bill history, simulated card checkout, monthly billing events, and background delivery to simulated email, SMS, and push channels.

## Run the Phase 2 integrated portal

Run this from the repository root.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --build -d --wait
```

Open `http://localhost:8081`. Sign in from Account or Billing as `CUST-001` with the synthetic password `SriCareDemo-2026`. The demo also seeds `CUST-002` with the same demo password and reserves `CUST-003` for the registration phase. The demo seed is applied once to each account on a fresh database. The Phase 2 overlay is for loopback use and enables local demo credentials and HTTP cookies.

Open an unpaid bill, choose **Pay bill**, and select an outcome on the hosted mock checkout. Gateway exposes the mock's browser checkout route under `/checkout/{id}`. The mock itself, the callback, and Accounts JWKS stay on the internal network. The browser returns to the same origin and reads the confirmed result using the existing billing page. Open Account to sign out.

```sh
python3 scripts/smoke-phase2.py
```

The smoke check needs a seeded unpaid bill for `CUST-001` and uses cancellation to leave the bill unpaid. If you used a custom portal URL or demo password when initializing the stack, set the same `SRI_PHASE2_PORTAL_URL` or `SRI_DEMO_PASSWORD` for the smoke check. Use the Phase 2 overlay by itself with the base and Phase 1 files when running this check.

## Try Phase 3 account self-service

Use the same integrated Compose command above. From sign-in, choose **Create an account** and enter the synthetic number `+94000000003`. Open the demo SMS inbox on that page, enter its code, and choose a password. Sign in as `CUST-003`. From **Account**, you can change your password. From sign-in, use **Forgot your password?** to repeat verification for password recovery.

Verification codes expire after five minutes. A phone number and purpose allow up to three sends per 15-minute window and five guesses per code. Resending after the 30-second cooldown replaces the previous code. A password change or reset revokes all browser sessions. Previously issued service tokens expire within 30 seconds.

The SMS inbox serves only the browser session that requested the code and is enabled by the local demo profile. It simulates delivery using synthetic subscriber data. Use `python3 scripts/smoke-phase3.py` against a fresh isolated demo volume because it registers `CUST-003` and updates its password.

## Run the Phase 1 service scaffold

Run this from the repository root.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml up --build -d --wait accounts telco provisioning-mock gateway
```

Open the portal at `http://localhost:8081` and navigate to Account, Services, and Billing. Each page can also be opened directly. Check readiness at `/actuator/health/readiness` and run `docker compose -f compose.yaml -f compose.phase1.yaml ps -a`. The four application containers should be healthy, and `phase1-db-init` should have exited successfully. Accounts, Telco, and the provisioning mock listen on port 8080 on the Compose network and wait for PostgreSQL and Flyway before becoming ready.

The targeted command starts the Phase 1 apps and their database dependencies. Add the Phase 2 overlay to enable real sign-in and billing API routing. See the [contract baseline](docs/accounts-telco-gateway-plan.md#phase-1-baseline-for-review) for the identity and event handoffs.

To build the four Java modules outside Docker, run `mvn -B -f services/pom.xml verify` with Java 21 and Maven 3.9.

## Run the billing demo

Use Docker with Compose v2 and access to Docker Hub, Maven Central, and npm for the first build. Run these from the repository root.

```sh
docker compose -f compose.yaml -f compose.demo.yaml up --build -d --wait
```

Open [Sri-Care](http://localhost:8080/bills) and choose the synthetic account **CUST-001**. Open an unpaid bill, select **Pay bill**, and choose a mock outcome. The return page reads the server-confirmed result. The checkout runs at [localhost:8091](http://localhost:8091). The demo account chooser and locally scoped secrets are for a single-user loopback demonstration.

Run the HTTP smoke check after a clean start. Use a fresh period for each completed run.

```sh
SRI_SMOKE_PERIOD=2027-01 python3 scripts/smoke.py
```

The smoke check covers login, bill and payment ownership, repeated monthly billing, repeated start-payment, declining, cancelling, approval, and duplicate payment prevention. If you change the demo shared secret, provide the same value to the smoke process.

## Show that alerts can wait

Run this script sequence and use the browser to pay an unpaid bill before restarting the worker. Choose a fresh period for each backlog demonstration.

```sh
docker compose -f compose.yaml -f compose.demo.yaml stop notifications
curl -fsS http://localhost:8080/demo/bill-runs \
  -H 'Content-Type: application/json' \
  -H 'X-Sri-Secret: local-callback-secret-change-outside-demo' \
  --data '{"period":"2027-02","count":50}'
docker compose -f compose.yaml -f compose.demo.yaml exec rabbitmq rabbitmqctl list_queues name messages_ready
# Open the portal and pay an unpaid bill here.
docker compose -f compose.yaml -f compose.demo.yaml start notifications
docker compose -f compose.yaml -f compose.demo.yaml exec rabbitmq rabbitmqctl list_queues name messages_ready
docker compose -f compose.yaml -f compose.demo.yaml exec postgres psql -U postgres -d notifications \
  -c 'select channel,status,count(*) from delivery group by channel,status order by channel,status;'
```

Wait for the monthly events to publish before reading the first queue count. Wait for the worker to process the backlog before reading the final counts. The RabbitMQ management page is [localhost:15672](http://localhost:15672), with local demo credentials in [.env.example](.env.example).

To demonstrate transient channel failures, start with `SRI_FAILED_CHANNEL=SMS`. The worker retries SMS up to three total attempts and records the outcome. Email and push continue independently. To verify outbox recovery, stop only RabbitMQ, run a fresh bill period, open the new bill, then restart RabbitMQ and inspect the outbox and delivery data. Allow the scheduler a few seconds after restart.

### Verify the Telco notification contract locally

Publish a synthetic service event twice with the same identifier.

```sh
python3 scripts/publish-telco-fixture.py --event-id 11111111-1111-4111-8111-111111111111
python3 scripts/publish-telco-fixture.py --event-id 11111111-1111-4111-8111-111111111111
docker compose -f compose.yaml -f compose.demo.yaml exec postgres psql -U postgres -d notifications \
  -c "select channel,status,attempts from delivery where event_id = '11111111-1111-4111-8111-111111111111' order by channel;"
```

Expect one delivery row per configured channel after the worker processes both messages.

## Connect the team’s stack

- **Gateway**. Forward `/api/bills`, `/api/bills/**`, `/api/payments`, and `/api/payments/**` to `http://billing:8080`. Pass the verified JWT as a bearer token. Billing also validates issuer, audience, expiry, and signature and scopes queries by the token’s subject.
- **Accounts**. Point `SRI_JWKS_URL` at the internal Accounts JWKS endpoint. Use `urn:sri-care:accounts` and `sri-care-api` or update both teams’ configuration together. Use `CUST-001` and `CUST-002` for the seeded bill ownership check.
- **React**. Mount the exports in [BillingPages.jsx](frontend/src/billing/BillingPages.jsx) at `/bills`, `/bills/:billId`, and `/bills/return`. Pass the authenticated `request(path, options?)` helper returning parsed JSON or throwing an error. Supply the last two components with the route’s bill ID and the return page’s query parameter `paymentId`.
- **Telco**. Publish `ServiceStatusChanged` v1 to exchange `sri-care.events` with key `telco.service-status-changed.v1`, preserving the event ID across retries. See the event fixture in the [teammate plan](docs/accounts-telco-gateway-plan.md).
- **Compose**. Start from [compose.yaml](compose.yaml) for integration. Keep the provider callback internal and configure a browser-reachable mock checkout URL and return origin. The demo overlay exposes the mock and uses its own local gateway and synthetic accounts. PostgreSQL initializes separate databases for Billing, Checkout, and Notifications, with individual service users. Initialization runs on a fresh volume.

## Repository guide

- [Billing implementation tracker](docs/billing-payments-notifications-plan.md)
- [Accounts, Telco and Gateway tracker](docs/accounts-telco-gateway-plan.md)
- [Billing report section](docs/billing-report-section.md)
- [Billing screencast script and checks](docs/billing-screencast.md)

Offline Java checks for cached dependencies run with `mvn -o -f backend/pom.xml -Poffline clean test`. Use the regular Maven build or the Compose demo for the RabbitMQ transport and live integrations.
