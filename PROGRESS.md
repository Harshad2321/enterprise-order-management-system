# Implementation journal
- Greenfield local repository. Selected Java 21, Spring JDBC, PostgreSQL and a same-origin React client. Docker engine available. No publication until verification.
- Planned gates include transactional tests against real PostgreSQL, browser workflows, contention measurements, restart recovery and clean Compose boot.
- First Compose launch healthy. Initial PostgreSQL integration run caught a full cancellation incorrectly routed as CHARGE. Explicit REFUND kind fixed it. Rerun passed 7 scenarios, including 36 contenders for 10 units and timeout redelivery.
- Next gates: React acceptance, API access, replay across restart, performance comparison, deployment review.
- Verified TypeScript build, browser checkout through partial refund on Edge, JSON endpoints and restart after simulated provider timeout. Captured synthetic-data screenshots.
- Compared row locks, conditional and version-based updates. Added one-site atomic fast path. Expanded suite to 10 passing tests, including rollback and concurrent returns. At 12 clients measured reservation p95 of 95.98 ms initially and 62.47 ms on second run. Median worsened. See verification notes.
- Separated database runtime grants from Flyway, added queue gauges, authentication rate limiting and pull-request verification. Final clean-build checks and handoff pending.
- Final integration run passed 10/10 with migrations V1–V3 in 4.007 s. Fresh clone succeeded after replacing the host init bind mount with a database image. On port 8190 startup, Playwright on Edge, metrics, HTTP contract and role tests passed. Primary Compose deployment on port 8187 returned 96 orders and two exceptions.
- Completed README, architecture decisions, diagrams, operations runbook, API guide, interview walkthrough, résumé bullets and reproducible measurements. See docs/verification.md for limitations and observed failures.
- Created the private Harshad2321/enterprise-order-management-system repository and verified origin/main matched local commit a6ae29b after the first push. Hosted workflow, production capacity, real integrations, HA and restore drills are unverified.


## Dispatch board redesign
- Replaced sidebar and KPI tiles with a horizontal navigation bar, actionable dispatch and exception queues, an original illustrated truck, inventory meters and a vertical order timeline. Kept existing API contracts and transaction rules.
- Rebuilt Compose and verified healthy app and database. Playwright passed on a fresh isolated demo, including queue navigation, order creation, split shipment, carrier recovery, partial refund and mobile logout. Overview width checks passed at 390, 768, 1024 and 1280 pixels. Updated all five screenshots.
