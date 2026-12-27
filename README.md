# Meridian · Enterprise Order Management System

**[Run locally](#run-locally) · [Four-minute demo](#four-minute-demo) · [Architecture](#architecture) · [Test results](#test-results) · [API reference](docs/api.md)**

Meridian coordinates web, store and phone orders across three warehouses. When two buyers request the last unit, the database decides who gets it. When a payment succeeds but its reply disappears, the operator can follow the retry through to a single recorded charge.

An independent engineering case study by [Harshad Agrawal](https://github.com/Harshad2321). The retailer, customers and orders are fictional. Payments and shipping are simulated.

![Meridian dispatch board with 20 orders awaiting dispatch, an attention queue, recent orders and warehouse stock](docs/overview.png)

## Read the dispatch board

The **Overview** screen puts the next warehouse decision first. **Open queue** shows paid and partially shipped orders that still need dispatch. **Needs attention** links directly to payment and shipping exceptions, stock positions with fewer than ten units available, and open returns.

| Operator question | Where to look |
| --- | --- |
| What can we ship now? | **Fulfillment** → open an order and compare allocated, shipped and remaining units. |
| Can we promise another unit? | **Inventory** → compare on-hand, reserved and available quantities by SKU and site. |
| Did the gateway charge the buyer? | **More → Payments** → compare the provider receipt with the outcome applied to the order. |
| Why is a package stalled? | **Shipments** → open the order and follow its tracking events in the timeline. |
| Did a return restore stock and trigger a refund? | **Returns** → inspect the disposition and payment events, then check **More → Stock reconciliation**. |

On smaller screens, open the menu to access the same workspaces. Select a screenshot below for a full-size view.

<details>
<summary><strong>Inventory across warehouses</strong></summary>

![Inventory by SKU and warehouse with available quantities, status and adjustment controls](docs/inventory.png)

</details>

<details>
<summary><strong>Sign-in and mobile dispatch board</strong></summary>

![Meridian sign-in screen with the illustrated freight truck](docs/login.png)

<img src="docs/mobile.png" width="320" alt="Mobile dispatch board with compact order rows and warehouse balances">

</details>

## Run locally

Install Git and Docker with Linux containers and Docker Compose v2 or later. The first build downloads dependencies. Java, Maven and Node run inside the build containers.

```bash
git clone https://github.com/Harshad2321/enterprise-order-management-system.git
cd enterprise-order-management-system
```

### Windows PowerShell

```powershell
./setup.ps1
```

The script generates three independent secrets in an ignored `.env` file if one does not already exist, enables demo data and waits for both services to become healthy.

<details>
<summary><strong>macOS and Linux</strong></summary>

Run from the repository root with Bash and OpenSSL installed.

```bash
if [ ! -f .env ]; then
  umask 077
  for name in ADMIN_PASSWORD MIGRATION_PASSWORD DB_PASSWORD; do
    echo "$name=$(openssl rand -hex 24)"
  done > .env
  printf 'DEMO=true\nPORT=8187\n' >> .env
fi
docker compose up --build -d --wait
```

</details>

<details>
<summary><strong>Manual configuration on any platform</strong></summary>

Copy [`.env.example`](.env.example) to `.env`. Set three distinct random passwords of 24–64 alphanumeric characters. Change the example port from `8080` to `8187` to use the links below. Leave `DEMO=true` for the sample dataset.

```bash
docker compose up --build -d --wait
```

</details>

### Sign in

Open **[Meridian](http://127.0.0.1:8187)** and use `admin@meridian.example` with the `ADMIN_PASSWORD` value from your local `.env`. For a customer account, choose **Register as a customer**. The synthetic buyers cannot sign in.

A fresh demo starts with **96 orders, 12 products and 3 warehouses**. Set `DEMO=false` before the first startup for an administrator-only installation. Existing volumes retain accounts and data. Editing `.env` alone does not rotate existing passwords.

| Task | Command or link |
| --- | --- |
| Check service health | `docker compose ps` · [Actuator health](http://127.0.0.1:8187/actuator/health) |
| Explore the API | [Swagger UI](http://127.0.0.1:8187/swagger-ui/index.html) · [OpenAPI JSON](http://127.0.0.1:8187/v3/api-docs) |
| Stop and retain data | `docker compose down` |
| Restart | `docker compose up -d --wait` |

## Four-minute demo

Follow one order through a lost payment reply, two shipments and a failed refund. Use the administrator account so you can select simulated outcomes and replay failed work.

1. **Reserve two units.** Choose **New order**, select a customer, enter a fictional address and pick a product with at least two units available. Confirm and inspect **Warehouse allocations**.
2. **Lose the payment reply.** Choose **Pay**, set **Simulated gateway** to `TIMEOUT` and confirm. The provider records the charge before the first reply fails. Watch **Payment events** for a second attempt against the same reference. Confirm the captured amount equals the order total.
3. **Ship in stages.** Choose **Ship** for one unit. The order becomes **Partial** and the timeline records the tracking reference. Ship the remaining unit. Choose **Exception** on one package, then **Resume** and **Deliver**. Deliver the other package too.
4. **Receive a return.** Choose **Return** for one unit and provide a reason. **Approve** it, then choose **Receive** with `RESTOCK` and simulated refund `FAIL`. The physical unit returns to stock while the refund retries.
5. **Recover the refund.** After three failed attempts, open **More → Exceptions**, select the order and choose **Replay** under **Payment events**. Verify the refund equals one tax-inclusive unit price and stock reconciliation shows **Match**.

![Partially shipped order showing one of two units dispatched, a shipment tracking reference, payment attempts and the order timeline](docs/order.png)

## Architecture

Meridian uses a **Spring Boot modular monolith**. Checkout writes the order, price snapshots, stock holds, audit entries and idempotency result in one PostgreSQL transaction. A scheduled worker handles payment and refund requests after commit.

```mermaid
flowchart LR
  UI[React dispatch board] -->|REST| API[Spring Boot]
  API -->|Order, stock and outbox| DB[(PostgreSQL)]
  Worker[Scheduled worker] -->|Lease next event| DB
  Worker -->|Stable event ID| Gateway[Simulated gateway]
  Gateway -->|Separate receipt commit| DB
  Worker -->|Inbox and order transition| DB
```

| Failure mode | Design decision |
| --- | --- |
| Concurrent buyers oversell a SKU | A guarded update reserves stock at one site. Split orders lock rows in a consistent order. Insufficient stock rolls back the basket. |
| A client retries checkout | The actor and idempotency key identify the original command. Reusing a key with a different payload returns HTTP 409. |
| A worker stops after a charge | A durable outbox retains the request. A unique provider reference and transactional inbox protect against duplicate effects on redelivery. |
| A price changes after checkout | Each allocation retains its agreed price and tax-inclusive unit amount in INR paise. Returns use that snapshot. |
| An operator requests too many returns | Order-level locking and database checks bound claimed quantities, shipments and refunds. |

Delivery is **at least once** under worker recovery and retry assumptions. Unresolved payments retain their stock holds. A blocked event delays later refunds for that order. The [design records and diagrams](docs/architecture.md) explain the state machine, database schema, transaction boundaries and recovery limits.

**Stack** · Java 21, Spring Boot, Spring Security, Spring JDBC, Maven, Flyway, PostgreSQL 17, React, TypeScript, Vite and Docker Compose. The application uses revocable bearer sessions, role and ownership checks, structured logs, Actuator and Prometheus metrics.

## Test results

Local verification included **10 passing JUnit tests** against disposable PostgreSQL, HTTP contract and authorization checks, a Playwright browser workflow, a container restart and a fresh-clone Docker startup.

| Experiment | Observed result |
| --- | --- |
| 36 concurrent orders for 10 units | Exactly 10 succeeded. No free units remained. |
| 16 identical checkout requests | One order ID and one reservation of three units. |
| Restart after the provider recorded a charge | Two attempts, one charge and the correct captured total. |
| Partial return with failed refund | Replay completed the refund without receiving the same stock twice. |

### Local reservation benchmark

Each run used 12 concurrent clients submitting 120 single-unit orders against one SKU. The second run had lower tail latency and a higher median. Inventory distribution and database roles also changed between runs, so the results cannot isolate the effect of the code change.

| Reservation strategy | Requests/s | p50 | p95 | p99 |
| --- | ---: | ---: | ---: | ---: |
| Ordered locks on every basket | 506.1 | 9.81 ms | 95.98 ms | 153.35 ms |
| Guarded update with locked fallback | 536.0 | 17.03 ms | 62.47 ms | 74.93 ms |

These short local runs do not establish production capacity. See the [verification record](docs/verification.md) for the environment, scripts, query plans, failed experiments and reproduction steps.

## Project guide

| Resource | Contents |
| --- | --- |
| [Architecture and database design](docs/architecture.md) | System diagrams, domain invariants, pricing rules and decision records |
| [HTTP reference](docs/api.md) · [Executable API checks](tests/api.mjs) | Request bodies, permissions, idempotency and simulated outcomes |
| [Operations runbook](docs/operations.md) | Deployment, role management, monitoring, reconciliation and incident recovery |
| [Portfolio and interview guide](docs/portfolio.md) | Case study, timed walkthrough, résumé bullets and design questions |
| [Implementation journal](PROGRESS.md) | Changes, verification milestones and remaining work |

## Scope and limitations

This is a local demonstration with a single database, illustrative tax rules, one currency and address-only amendments. Detail views cap long event histories. The system has no live payment or carrier integration.

Before a production rollout, separate migration credentials from the running process, add SSO and TLS, rehearse backup restoration, test sustained peak demand and validate authenticated provider callbacks. Hosted CI, failover and production capacity remain unverified.
