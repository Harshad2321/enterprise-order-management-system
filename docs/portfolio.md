# Portfolio case study

**Harshad Agrawal** · B.Tech in Artificial Intelligence and Machine Learning, Symbiosis Institute of Technology, Pune · [GitHub](https://github.com/Harshad2321)

A fictional distributor needs to sell the same stock across channels and explain every financial adjustment. I designed Meridian around two questions. Can operations promise a unit now, and what evidence survives when the payment provider stops responding?

I kept reservations and orders in one PostgreSQL transaction. I separated provider execution from order updates through a durable work queue. The first regression run caught a cancellation trying to initiate another charge. A uniqueness constraint rejected it. I changed the command to specify its financial operation explicitly and retained the test. A separate restart experiment recovered a lost reply using the same provider reference. This is an independently built case study with synthetic data. No commercial results are implied.

## Four-minute interview walkthrough

|Time|Show|Explain|
|---|---|---|
|0:00–0:35|Overview, Inventory and a SKU with at least two free units at its first available site|Available equals on hand less holds. Point out the fictional locations|
|0:35–1:10|Create a two-unit order. Inspect net unit price, total and deadline|Explain the idempotency key, conditional write and split fallback|
|1:10–1:50|Pay with TIMEOUT. Watch attempts and captured amount|A committed receipt can exist before application acknowledgement. Retry reuses the reference|
|1:50–2:35|Ship one unit, then the other. Raise an exception, resume and deliver both|Partial fulfillment consumes only dispatched stock. Delivery waits for every package|
|2:35–3:20|Request one return, approve, receive as RESTOCK with FAIL|The physical return commits before the financial outcome. Explain the claim ceiling during retry delays|
|3:20–4:00|Open Exceptions, replay DEAD and confirm refund, timeline and stock reconciliation|Contrast observed correctness with the limited local benchmark. Mention single-database availability|

## Résumé options

- **Software Development Engineer** — Prevented overselling in a 36-request local race for 10 units by combining conditional PostgreSQL writes, ordered allocation locks and transaction rollback in Java.
- **Associate Software Engineer** — Delivered a React and Spring Boot order workflow from reservation through partial return, verified with 10 JUnit tests, HTTP checks and an automated Playwright journey.
- **Java Backend Engineer** — Recovered a simulated payment across a container restart with one charge across two attempts using Spring transactions, leased outbox delivery and a deduplicating inbox.
- **Technology Consultant** — Mapped 14 operational acceptance criteria to executable checks for a fictional three-warehouse retailer and documented exception handling, reconciliation and phased rollout decisions.

## Interview questions and answer cues

|Question|Answer cue|
|---|---|
|Where would you split the system first?|Separate read projections or provider adapters when independent load or ownership justifies it. Keep the stock/order commit intact|
|How would you scale a hot SKU?|Measure lock wait and skew by SKU, partition by allocation authority if necessary, and preserve a strict upper bound per partition. Extra API instances cannot remove a row bottleneck|
|Why Spring JDBC?|The conditional update, row locks, generated columns and queue lease are visible in SQL. The cost is manual mapping and runtime column-name errors|
|What happens on a Spring self-invocation?|Proxy advice can be skipped. Command entry points own transactions. Worker callbacks use TransactionTemplate explicitly|
|Why Java records and long values?|Records express command shapes and quote values. Integer paise avoid binary rounding. Validation bounds per-order arithmetic|
|What does READ COMMITTED guarantee here?|A waiting update rechecks the new row against its predicate. Separate reads can observe different snapshots. Order detail uses repeatable read|
|Why can two orders race without double allocation?|The guarded update or locked split owns each affected row until commit. The database also checks reserved against physical units|
|Why not rely on the optimistic test's high TPS?|Most transactions were predicate misses. Count applied units and include retry cost|
|What if a process dies after charging?|A lease expires. The provider recognizes the event ID. Inbox uniqueness and state application share one commit|
|What evidence would invalidate this guarantee?|Loss of provider idempotency records, restoring an inconsistent backup or bypassing the transaction service requires reconciliation|
|How would you detect silent regressions?|Repeat concurrency tests against PostgreSQL, compare stock to independent movements, alert on dead events and measure oldest ready age|
|Which result needs more work?|The 12-client reservation median worsened while p95 improved. Repeat longer randomized trials, collect lock waits and pool saturation, then isolate individual code changes|
