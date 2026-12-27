# Architecture and decisions

## Context and business process

Meridian is a fictional omnichannel distributor. Web customers and store or phone operators compete for the same warehouse units. A finance operator needs evidence of a charge even when the gateway reply goes missing. Warehouse staff need an unambiguous dispatch allowance. The service records the price and physical allocation at checkout and assigns financial recovery to administrators.

```mermaid
flowchart LR
  C[Customer] -->|Order, address, return| M[Meridian OMS]
  O[Store and phone operations] -->|Intake and investigation| M
  W[Warehouse staff] -->|Count, dispatch, inspect| M
  A[Administrator] -->|Access, pricing, reconcile| M
  M -->|Tracking and order history| C
```

```mermaid
flowchart LR
  Intake --> Reserve --> Payment
  Payment -->|Decline| Release
  Payment -->|Uncertain| Investigate --> Payment
  Payment -->|Captured| Pick --> Dispatch --> Delivery
  Delivery --> Request --> Review
  Review -->|Approved| Inspect --> RestockOrScrap --> Refund
  Review -->|Rejected| Close
```

## Container and deployment views

```mermaid
flowchart LR
  UI[React application in browser] -->|Same-origin JSON and bearer token| JVM[Spring Boot API and scheduler]
  JVM -->|JDBC business transactions| DB[(PostgreSQL 17)]
  JVM -->|Separate simulated provider commit| DB
  JVM -->|Static UI bundle| UI
```

```mermaid
flowchart TB
  Host[Local browser and API clients] -->|127.0.0.1 published port| App
  subgraph Compose
    App[Non-root Java 21 runtime on 8080] -->|Internal network db port 5432| PG[postgres:17-alpine]
    PG --> Volume[(records)]
    App -->|Startup migrations| PG
  end
  Node[Node build] --> Maven[Maven package] --> App
```

## Components and ownership

```mermaid
flowchart LR
  Filter[Spring Security] --> Accounts
  Filter --> Commands
  Filter --> Views
  Commands --> Orders
  Orders --> Inventory
  Worker --> Payments
  Payments --> Orders
  Payments --> Provider[Simulated gateway method]
  Orders --> Db
  Inventory --> Db
  Views --> Db
  Provider --> Db
  Accounts --> Db
  Metrics[OperationsMetrics] --> Db
```

Accounts owns credentials, saved addresses and sessions. Commands is the transaction facade for order and stock mutations, catalog changes and access grants. Orders serializes changes to the order, allocations, returns and shipments. Inventory owns stock mutations and movement evidence. Payments owns the delivery lease, provider receipt and applied event. Views uses bounded SQL projections. Db wraps Spring JDBC. These are collaboration boundaries inside one Java package, with shared tables and no independent service isolation.

## Relational model

```mermaid
erDiagram
  ACCOUNTS ||--o{ SESSIONS : issues
  ACCOUNTS ||--o{ ADDRESSES : saves
  ACCOUNTS ||--o{ COMMANDS : submits
  ACCOUNTS ||--o{ ORDERS : places
  ACCOUNTS o|--o{ AUDIT : acts
  PRODUCTS ||--o{ PRICES : records
  PRODUCTS ||--o{ STOCK : stocked
  WAREHOUSES ||--o{ STOCK : holds
  STOCK ||--o{ MOVEMENTS : changes
  STOCK ||--o{ ALLOCATIONS : supplies
  ORDERS ||--|{ ALLOCATIONS : splits
  ORDERS o|--o{ MOVEMENTS : generates
  ORDERS o|--o{ AUDIT : concerns
  ALLOCATIONS ||--o{ SHIPMENTS : ships
  ALLOCATIONS ||--o{ RETURNS : claims
  ORDERS ||--o{ OUTBOX : requests
  RETURNS o|--o| OUTBOX : refunds
  OUTBOX ||--o| INBOX : applies
  OUTBOX ||..o| PROVIDER : correlates
```

See [migrations](../src/main/resources/db/migration) for types, indexes and constraints. Provider reference is a logical link by design. Auth window is a separate rate counter keyed by hashed source. Commands stores a polymorphic numeric result and request fingerprint indexed by actor and key. Timestamps use timestamptz. Demo order dates are shifted into synthetic history while provider and inbox receipts reflect actual initialization.

## Checkout sequence and allocation

```mermaid
sequenceDiagram
  participant U as Client
  participant F as Commands
  participant S as Orders and Inventory
  participant P as PostgreSQL
  U->>F: POST orders with stable key
  F->>P: Begin and insert unique actor/key
  alt Existing command
    F->>P: Read fingerprint and result
    F-->>U: Stored ID or 409 mismatch
  else New request
    F->>S: Authorize and price sorted SKUs
    S->>P: Share-lock product and guard stock
    alt Insufficient stock
      S-->>F: Conflict
      F->>P: Roll back all holds and key
    else Fully allocated
      S->>P: Save snapshots, movements and audit
      F->>P: Save result and commit
      F-->>U: Order ID
    end
  end
```

```mermaid
flowchart TB
  Start[Next SKU in lexical order] --> Guard{First available site covers quantity?}
  Guard -->|Conditional update succeeds| Held[Record pick as held]
  Guard -->|No row updated| Lock[Lock positive sites ordered by code]
  Lock --> Plan{Enough combined?}
  Plan -->|No| Rollback[Rollback entire basket]
  Plan -->|Yes| Picks[Plan split under locks]
  Picks --> Save[Create order and apply outstanding holds]
  Held --> Save
  Save --> Audit[Persist movement and allocation per pick]
```

All SKU plans complete before order insertion. The invariant is 0 ≤ reserved ≤ units. Available is generated. A hold adds reserved units. Payment confirmation retains the hold. Shipment subtracts the same number from both columns. Decline, expiry and pre-dispatch cancellation release reserved units only. Restock increases physical units. Scrap adds nothing. Claims include requested, approved, received and refunded quantities. Rejection releases that allowance. PostgreSQL checks claimed ≤ shipped ≤ purchased and refunded ≤ captured ≤ total. The reconciliation view compares balances with both the movement ledger and outstanding allocations. Cross-table equality depends on the transaction service.

## Order state

```mermaid
stateDiagram-v2
  [*] --> RESERVED
  RESERVED --> EXPIRED
  RESERVED --> CANCELLED
  RESERVED --> PENDING
  PENDING --> DECLINED
  PENDING --> PAID
  PAID --> REFUNDING: cancel
  REFUNDING --> REFUNDED
  PAID --> PARTIAL
  PAID --> SHIPPED
  PARTIAL --> PARTIAL
  PARTIAL --> SHIPPED
  SHIPPED --> DELIVERED: all packages delivered
  DELIVERED --> DELIVERED: partial refund
  DELIVERED --> REFUNDED: entire capture refunded
```

Address edits are limited to RESERVED. Dispatch requires PAID or PARTIAL. Each tracking record moves from TRANSIT to DELIVERED or EXCEPTION, with RESUME restoring TRANSIT. Earlier packages may arrive while other units await dispatch. Returns require the entire order delivered within the previous 30 days. An approved receipt chooses RESTOCK or SCRAP, then queues a refund. A partial refund leaves the order delivered. No cancellation after any dispatch.

## Payment and recovery

```mermaid
sequenceDiagram
  participant A as API
  participant D as Database
  participant W as Worker
  participant G as Simulated provider
  A->>D: Commit order change with outbox record
  W->>D: Lease earliest eligible event for order
  W->>G: Charge or refund with stable event ID
  G->>D: Autocommit unique provider receipt
  alt Reply lost
    W->>D: Reschedule same ID
    W->>G: Retry same operation
    G->>D: Keep existing receipt
  end
  W->>D: Lock order and insert inbox ID
  W->>D: Apply once, audit and mark DONE in same transaction
```

```mermaid
flowchart LR
  READY --> Lease
  Lease -->|Worker dies| Expire[30 second lease expires] --> READY
  Lease -->|Pending| WAITING -->|Admin resolve| READY
  Lease -->|Error| Retry{Three attempts?}
  Retry -->|No| Delay[2 then 4 seconds] --> READY
  Retry -->|Yes| DEAD -->|Admin replay| READY
  Lease -->|Receipt and application commit| DONE
```

A transaction can commit before a worker starts. Its job remains in PostgreSQL. Redelivery is possible. The provider reference prevents a second simulated debit and the transactional inbox prevents applying a receipt twice. This relies on durable provider idempotency, receipt amount matching and eventual worker availability. A crash before error handling can extend retries beyond three leases. A blocked head stalls subsequent refunds for that order. There is no distributed atomic commit or exactly-once delivery. Pending payments retain stock until resolved. Operators must not infer failure from silence.

## Architecture decision records

**ADR 01 · Keep the write boundary local.** Orders and inventory need synchronous agreement. A single database can roll back both, including the idempotency record. Independent services would introduce compensation on the hottest path. Explicit JDBC makes locking and query costs visible, at the expense of manual mapping. Scale reads separately only after measuring load. Multiple application instances can share row locks, session records and leases. The database remains a single availability boundary.

**ADR 02 · Combine guarded writes and deterministic locks.** PostgreSQL READ COMMITTED rechecks an update predicate after waiting for a concurrent writer. A guarded first-site update avoids a second statement when successful. Split allocation needs a stable set of balances. Lock by sorted SKU then site to limit deadlock risk. Detail uses REPEATABLE READ for a consistent multi-query view. SERIALIZABLE would require whole-command retries. Optimistic compare-and-set conflicts wasted most attempts in the [contention test](verification.md). The code never uses SKIP LOCKED to promise stock. It is appropriate for independent jobs and expiry scans.

**ADR 03 · Persist jobs locally.** One consumer needs strict ordering within an order. A durable SQL queue, bounded batches and expiring leases avoid a broker and dual writes. Do not cache rapidly changing stock or access decisions. Kafka becomes attractive for independent subscribers or long replay retention. A Redis cache would need measured repeatable read demand and an invalidation strategy. There is no measured cache benefit here.

**ADR 04 · Model money per unit.** Store INR paise as bigint. For a SKU quantity of at least ten, round 5% of each list price half up to a paise, subtract it, then round 12% illustrative tax half up per unit. Each return multiplies its units by the immutable tax-inclusive amount. Ten units at 1,314 paise each have 66 paise discount and 150 paise tax per unit, yielding 13,980 paise. This is illustrative pricing, with no tax compliance claim.

**ADR 05 · Keep identity revocable.** Random opaque tokens support immediate session deletion on role changes without JWT revocation infrastructure. The cost is a database lookup on each request. See [operations](operations.md) for the trust boundary.

### Design references

- [IBM order management](https://www.ibm.com/think/topics/order-management) informed the separation of inventory, delivery and after-sales responsibilities.
- [PostgreSQL isolation](https://www.postgresql.org/docs/17/transaction-iso.html) and [locking clauses](https://www.postgresql.org/docs/17/sql-select.html) inform stock and queue semantics.
- [AWS transactional outbox](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html) and [Stripe idempotent requests](https://docs.stripe.com/api/idempotent_requests) informed retry boundaries. This implementation persists successful local command results. Rolled-back failures can be retried.
- [OWASP object-level authorization](https://owasp.org/API-Security/editions/2023/en/0xa1-broken-object-level-authorization/) informed ownership checks on every order path and parent-scoped child lookups.
