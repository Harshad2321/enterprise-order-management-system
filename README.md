# Enterprise Order Management System

**Meridian** is an operations application for a fictional retailer with web, phone and store orders competing for stock across three warehouses. Built by [Harshad Agrawal](https://github.com/Harshad2321) as an independent engineering case study.

The central question is what happens when two buyers want the last unit, a payment succeeds but the response disappears, or a warehouse ships only part of an order. Meridian keeps the order, stock ledger and workflow evidence together and makes stalled work visible to an operator.

![Meridian dispatch board showing the fulfillment queue, warehouse load and recent orders](docs/overview.png)

The dispatch board opens directly into fulfillment, exceptions, low stock or open returns. Use **More** for the catalog, payments, reconciliation and administration. On small screens, open the menu to reach every workspace.

[Sign-in screen](docs/login.png) · [Mobile dispatch board](docs/mobile.png)

## Launch locally

Requires Git, Docker with Linux containers, Compose v2 or later and network access to download dependencies. Windows PowerShell from the repository root:

```powershell
./setup.ps1
```

The script creates a local ignored .env only if absent, generates independent random secrets, enables synthetic demo data and starts the stack. If script execution is restricted, use the manual approach below. On macOS or Linux:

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

Manual alternative — copy .env.example to .env, set three distinct random passwords of 24–64 ASCII characters and set PORT=8187. Run the same Docker command. Existing volumes retain accounts. Changing .env alone does not rotate an existing database password or administrator password.

Open [Meridian](http://127.0.0.1:8187) and sign in as **admin@meridian.example** with ADMIN_PASSWORD from .env. Registration creates a customer. Synthetic buyers cannot sign in. No real card data or financial services are involved. The seed runs only on an empty accounts table. Use DEMO=false before first startup for an empty installation with one administrator.

Stop with `docker compose down`. The records volume persists. Restart with `docker compose up -d --wait`. See the [deployment and recovery runbook](docs/operations.md).

## Try a four-minute demonstration

1. Open **New order**, select a customer, enter a fictional address and choose two units of an available product. Confirm and inspect the warehouse split.
2. Choose **Pay → TIMEOUT**. Watch the event recover after a lost reply. Confirm the captured total and one payment reference.
3. Ship one unit at a time. Report an exception, resume and deliver each package. Request one unit back, approve and receive it. Select RESTOCK and FAIL.
4. After three failed attempts, find the refund in **Exceptions**, open it and choose **Replay**. Check payments, the order timeline and stock reconciliation.

## Engineering highlights

- Java 21, Spring Boot, Spring Security, Spring JDBC, Maven, Flyway and PostgreSQL 17. React, TypeScript and Vite ship inside the same non-root application container.
- A conditional stock update handles a single warehouse. Ordered row locks protect split planning. Snapshots preserve prices. Checks bound holds, shipment quantities, claims and refunded amounts.
- A PostgreSQL outbox, per-order ordering, leased delivery, provider references and an inbox make retries recoverable. Pending and dead work require explicit intervention. Delivery is at least once under retry and worker recovery assumptions.
- Three roles, owner checks, bcrypt passwords, revocable bearer sessions, audit history, structured logs, readiness and Prometheus metrics.
- One deployment and one database. No broker, cache, external carrier or live payment processor. [Architecture, data model, diagrams and decision records](docs/architecture.md) explain the boundaries.

```mermaid
flowchart LR
  React -->|REST| Spring
  Spring -->|Order and inventory transaction| PG[(PostgreSQL)]
  PG -->|Outbox| Worker[Spring scheduler]
  Worker --> Gateway[Payment simulator]
  Gateway -->|Receipt| PG
  Worker -->|Inbox and state transition| PG
```

## Evidence

**10 JUnit tests passed** against disposable PostgreSQL. Automated HTTP, Playwright and container restart checks passed locally. One contention test accepted exactly 10 of 36 competing orders for 10 units. A short local 12-client benchmark recorded 536 single-SKU reservations/s with 62.47 ms p95. These observations apply to the documented workload only. Read the [verification record, trade-offs and reproduction commands](docs/verification.md) before citing results.

|Resource|Use|
|---|---|
|[HTTP reference](docs/api.md) · [Swagger UI](http://127.0.0.1:8187/swagger-ui/index.html)|Explore endpoints, access rules, scenarios and keys|
|[Operations](docs/operations.md)|Roles, rollout, reconciliation, risks and incident response|
|[Case study and interview guide](docs/portfolio.md)|Demo script, tailored résumé bullets and design questions|
|[Progress](PROGRESS.md)|Implementation history and unresolved limits|

![Order with a partial shipment, tax, capture and timeline](docs/order.png)

![Multi-site inventory and available stock](docs/inventory.png)

## Scope and next steps

This project runs locally with simulated integrations. It has no production traffic, availability guarantee or real-client claims. Current limits include one currency, illustrative tax, address-only amendment, stock held during uncertain payments, capped detail views and single-database availability. Before a live rollout, separate migration credentials from the running process, add SSO and TLS, validate backup restoration and retention, exercise realistic peak datasets, and integrate authenticated provider and carrier adapters.
