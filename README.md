# Sri-Care

Sri-Care is a customer self-service portal for a fictional telecom provider. It was built for the CSC 4222 Service Oriented Computing group assignment.

Customers can register, sign in, manage their passwords, view bills, and pay through a mock checkout. Customers can also activate or deactivate international roaming through a provisioning mock. A background worker simulates email, SMS, and push alerts for billing and service changes.

## Run locally

Start Docker Desktop or a Docker Engine with Compose v2. Run this from the repository root. The first build downloads images and dependencies.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --build -d --wait
```

Open [Sri-Care](http://localhost:8081). The demo uses synthetic accounts, simulated verification messages, and mock payments.

## Try the demo

- **View and pay a bill.** Sign in as `CUST-001` with `SriCareDemo-2026`. Open **Billing**, select an unpaid bill, and choose **Pay bill**. Approve, decline, or cancel in the mock checkout. The portal displays the confirmed result.
- **Register a new account.** From sign-in, choose **Create an account** and enter `+94000000003`. Send a code, open the **demo SMS inbox** on the same page, and use the code to set a password. Sign in as `CUST-003`. This subscriber is unregistered on a fresh database.
- **Manage your password.** Use **Forgot your password?** from sign-in to recover it with a verification code. To change it while signed in, open **Account**. Both actions sign out existing browser sessions.
- **Manage roaming.** Sign in, open **Services**, and activate or deactivate international roaming. The page shows the confirmed state and offers a retry if a change is pending.

- **Manage roaming.** Open **Services**, then activate or deactivate international roaming. If the provisioning mock is unavailable, the page shows the last confirmed state and a retry action.

## Verify the integrated demo

```sh
python3 scripts/smoke-phase2.py
python3 scripts/smoke-phase3.py
python3 scripts/smoke-telco.py --exercise-outage
```

Run the account registration check on a fresh demo volume. It registers `CUST-003` and changes its password. The billing check needs an unpaid bill for `CUST-001`. The Telco check stops and restarts the provisioning mock, exercises a retry, and reads the alert records in PostgreSQL.

To show the monthly queue backlog during the presentation, use a month that has no existing demo bills.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml stop notifications
python3 scripts/run-bill-batch.py 2027-02 --count 50
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml exec rabbitmq rabbitmqctl list_queues name messages_ready
```

Watch **Ready** in the `sri-care.notifications` queue using the [RabbitMQ dashboard](http://localhost:15672) or the command above. Pay a bill in the portal, then restart the worker and check the recorded deliveries.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml start notifications
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml exec postgres \
  psql -U postgres -d notifications -c 'select event_type, channel, status, count(*) from delivery group by 1,2,3 order by 1,2,3;'
```

## How it fits together

![Sri-Care implementation architecture](docs/figures/implementation.png)

One PostgreSQL instance hosts six service databases. The gateway checks browser sessions with Accounts and forwards a signed customer token to Billing or Telco. Billing keeps its payment confirmation separate from alert delivery. Telco records its confirmed state and an alert event in one database transaction. RabbitMQ transports bill and service events to the same worker.

## Stop the demo

Run the following from the repository root. Your registrations, password changes, and payments remain in the local Docker volumes.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml down
```

See the [solution documentation](docs/sri-care-solution.md) for the conceptual design, alternatives, integration patterns, security, and proposed chat. Use the [combined screencast](docs/combined-screencast.md) to rehearse both members' segments.
