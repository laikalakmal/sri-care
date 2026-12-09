# Sri-Care

Sri-Care is a customer self-service portal for a fictional telecom provider. It was built for the CSC 4222 Service Oriented Computing group assignment.

Customers can register, sign in, manage their passwords, view bills, pay through a mock checkout, and manage international roaming. A background worker simulates email, SMS, and push alerts.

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

## How it fits together

```mermaid
flowchart LR
    UI["React portal"] --> GW["API Gateway"]
    GW --> A["Accounts"]
    GW --> B["Billing"]
    GW --> P["Mock checkout"]
    GW --> T["Telco"]
    T --> V["Provisioning mock"]
    B -->|"Create checkout session"| P
    P -->|"Signed payment callback"| B
    B -->|"Bill-issued events"| Q["RabbitMQ"]
    T -->|"Service status events"| Q
    Q --> N["Notification worker"]
```

One PostgreSQL instance hosts separate databases for Accounts, Billing, checkout, notifications, Telco, and the provisioning mock. The Gateway checks the customer session with Accounts before forwarding protected requests. Alert delivery runs in the background.

## Stop the demo

Run the following from the repository root. Your registrations, password changes, and payments remain in the local Docker volumes.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml down
```

For implementation details, see the [Accounts and Gateway plan](docs/accounts-telco-gateway-plan.md) and the [Billing and Notifications overview](docs/billing-report-section.md).
