# Implementation journal
- Greenfield local repository. Selected Java 21, Spring JDBC, PostgreSQL and a same-origin React client. Docker engine available. No publication until verification.
- Planned gates include transactional tests against real PostgreSQL, browser workflows, contention measurements, restart recovery and clean Compose boot.
- First Compose launch healthy. Initial PostgreSQL integration run caught a full cancellation incorrectly routed as CHARGE. Explicit REFUND kind fixed it. Rerun passed 7 scenarios, including 36 contenders for 10 units and timeout redelivery.
- Next gates: React acceptance, API access, replay across restart, performance comparison, deployment review.
