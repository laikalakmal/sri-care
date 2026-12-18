# Sri-Care

Sri-Care is a customer self-service portal for a fictional telecom provider. It was built for the CSC 4222 Service Oriented Computing group assignment.

Customers can register, sign in, manage their passwords, view bills, and pay through a hosted mock checkout with test credit and debit cards. Customers can manage roaming, personalize their ring-in tone, and add a 1 GB data pack through a provisioning mock. A background worker simulates email, SMS, and push alerts for billing and service changes.

## Run locally

1. Start Docker Desktop or a Docker Engine with Compose v2.
2. Open a terminal in the repository folder and run this single command. Docker Compose loads all three files together as one application.

   ```sh
   docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml up --build -d --wait
   ```

   The first build can take a few minutes while Docker downloads images and dependencies.

3. Open [Sri-Care](http://localhost:8081), choose **Account**, and sign in with customer ID `CUST-001` and password `SriCareDemo-2026`.

The demo uses synthetic accounts, simulated verification messages, and mock payments.

## Try the demo

- **View and pay a bill.** Open **Billing**, select an unpaid bill, and choose **Pay bill**. Pick **Test credit card** or **Test debit card** at the hosted mock checkout. Approve to see the bill marked **Paid** with the confirmed method. Decline to see the bill stay **Unpaid**, then return to the bill to try again.
- **Register a new account.** From sign-in, choose **Create an account** and enter `+94000000003`. Send a code, open the **demo SMS inbox** on the same page, and use the code to set a password. Sign in as `CUST-003`. This subscriber is unregistered on a fresh database.
- **Manage your password.** Use **Forgot your password?** from sign-in to recover it with a verification code. To change it while signed in, open **Account**. Both actions sign out existing browser sessions.
- **Manage roaming.** Open **Services**, then activate or deactivate international roaming. If the provisioning mock is unavailable, the page shows the last confirmed state and a retry action.
- **Personalize the ring-in tone.** Under **Services**, choose a tone to activate it, choose another to change it, or use **Remove tone** to restore the default. The portal displays the confirmed tone and sends a simulated alert after provisioning confirms each change.
- **Top up data.** Under **Services**, select **Add 1 GB**. The confirmed total increases by 1 GB, and **Alerts** shows the simulated confirmation. If the provider is down, **Retry top-up** resumes the pending request. Each new confirmed top-up adds a further 1 GB. The pack uses simulated data and carries no charge.
- **See alerts.** Open **Alerts** and select **Refresh alerts** after activating roaming or generating a bill batch. The tab shows recent simulated Email, SMS, and Push delivery records for the signed-in customer.

## Stop the demo

Run this from the repository folder. Docker keeps your demo data in its volumes.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml down
```

<details>
<summary>Optional smoke tests and presentation checks</summary>

### Verify the integrated demo

```sh
python3 scripts/smoke-phase2.py
python3 scripts/smoke-card-payments.py
python3 scripts/smoke-phase3.py --exercise-restart
python3 scripts/smoke-telco.py --exercise-outage
python3 scripts/smoke-billing-alerts.py 2027-05
```

On Windows, use `py -3` in place of `python3`.

- The billing check needs an unpaid bill for `CUST-001`.
- The card payment check uses two unpaid bills for `CUST-001`. On a fresh stack, generate one more with `python3 scripts/run-bill-batch.py 2027-01 --count 1`. Use unused demo periods if the seeded bill has already been paid.
- The account check needs a fresh demo volume because it registers `CUST-003` and changes its password. It restarts Accounts after issuing the recovery code to verify that recovery can continue.
- The Telco check exercises roaming, ring-in tone changes, repeatable data top-ups, customer isolation, and alerts. With the outage flag, it restarts the provisioning mock and verifies that pending requests recover without applying the same top-up twice.
- The billing alerts check pauses notifications, approves a mock payment while alerts are queued, then resumes delivery. Use an unused demo billing month.

To show the monthly queue backlog during the presentation, use a month that has no existing demo bills.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml stop notifications
python3 scripts/run-bill-batch.py 2027-02 --count 50
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml exec rabbitmq rabbitmqctl list_queues name messages_ready
```

Watch **Ready** in the `sri-care.notifications` queue using the [RabbitMQ dashboard](http://localhost:15672) or the command above. Pay the new bill in the portal while the worker is stopped. Restart the worker, then open **Alerts** and refresh to see the bill alert. The query below is optional and shows the delivery totals across customers.

```sh
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml start notifications
docker compose -f compose.yaml -f compose.phase1.yaml -f compose.phase2.yaml exec postgres \
  psql -U postgres -d notifications -c 'select event_type, channel, status, count(*) from delivery group by 1,2,3 order by 1,2,3;'
```

</details>

<details>
<summary>Returning users with data from the earlier Phase 4 branch</summary>

Stop your earlier stack first to free ports `8081` and `15672`. The merged app uses different Telco and provisioning migrations. In PowerShell, set a new project name to keep the old volumes intact.

```powershell
$env:COMPOSE_PROJECT_NAME = 'sri-care-merged'
```

Use the same [startup command](#run-locally) in that PowerShell session. Keep using that session for testing and shutdown, or set the same project name again if you open a new terminal.

</details>

## How it fits together

![Sri-Care implementation architecture](docs/figures/implementation.png)

One PostgreSQL instance hosts six service databases. The gateway checks browser sessions with Accounts and forwards a signed customer token to Billing or Telco. Billing keeps its payment confirmation separate from alert delivery. Telco records its confirmed state and an alert event in one database transaction. RabbitMQ transports bill and service events to the same worker.

See the [solution documentation](docs/sri-care-solution.md) for the conceptual design, alternatives, integration patterns, security, and proposed chat. Use the [combined screencast](docs/combined-screencast.md) to rehearse both members' segments.
