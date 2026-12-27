# Implementation journal
- Greenfield local repository. Selected Java 21, Spring JDBC, PostgreSQL and a same-origin React client. Docker engine available. No publication until verification.
- Planned gates include transactional tests against real PostgreSQL, browser workflows, contention measurements, restart recovery and clean Compose boot.
- First Compose launch healthy. Initial PostgreSQL integration run caught a full cancellation incorrectly routed as CHARGE. Explicit REFUND kind fixed it. Rerun passed 7 scenarios, including 36 contenders for 10 units and timeout redelivery.
- Next gates: React acceptance, API access, replay across restart, performance comparison, deployment review.
- Verified TypeScript build, browser checkout through partial refund on Edge, JSON endpoints and restart after simulated provider timeout. Captured synthetic-data screenshots.
- Compared row locks, conditional and version-based updates. Added one-site atomic fast path. Expanded suite to 10 passing tests, including rollback and concurrent returns. At 12 clients measured reservation p95 of 95.98 ms initially and 62.47 ms on second run. Median worsened. See verification notes.
- Separated database runtime grants from Flyway, added queue gauges, authentication rate limiting and pull-request verification. Final clean-build checks and handoff pending.
