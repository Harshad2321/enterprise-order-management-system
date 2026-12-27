# Operating Meridian

## Scope and rollout

The fictional retailer needs a single view across channels, stock and finance. Acceptance requires defensible stock and money balances, traceable actions, safe retries, recoverable handoffs and usable investigation queues. [Requirements and test evidence](verification.md) map these goals to checks. The boundary starts at priced intake and ends after delivery, exception recovery or refund. Supplier procurement, stock transfers, tax filing, carrier routing and accounting settlement are outside scope.

For a real implementation, first reconcile a snapshot of catalog, customer IDs and opening counts with warehouse leads. Run synthetic acceptance in isolation. Pilot one site with a single intake authority and shadow reports. Compare physical versus reserved units and captured versus refunded paise daily. Expand site by site only after unexplained differences reach zero. Stop intake on drift. Preserve the ledger and replay verified pending work before switching systems. No live rollout has occurred.

## Who does what

- **Customer** registers, saves or removes addresses and creates WEB orders under their own identity. Use Orders for history, address amendment before payment, cancellation before dispatch and return requests after delivery.
- **OPS** can inspect customers, enter orders for customers, adjust stock with a reason, investigate provider receipts, ship allocated units, update tracking and inspect returns. Accounts → Orders scopes history. Only grant this broad cross-customer role to trusted staff.
- **ADMIN** also maintains products and warehouses, manages role and status, investigates audit entries and resolves or replays events. An administrator cannot edit their own access. To add staff, register a separate customer account, verify its identity outside the demo, then change its role under Accounts → Access. This revokes existing sessions.

On an empty installation create a warehouse, add a SKU with price in paise and post a positive opening count under Inventory. Register a buyer separately. A negative count adjustment cannot consume held stock. Catalog deactivation blocks future allocation. The price history records product saves. Availability under ten is flagged. The dispatch board under Overview aggregates all-time net captured less refunds, counts paid and partially shipped orders, shows 14 UTC dates and up to ten sites by physical count. Displayed event times use browser local time. Refresh after another operator changes a record. Order details poll while a payment event is ready.

## Startup and health

Follow the [README](../README.md). Compose builds the PostgreSQL image with an initialization script and a Node/Maven multi-stage application. PostgreSQL creates a restricted oms login only on first database initialization. Flyway runs the versioned migrations on startup with a separate database owner. The application pool uses oms. Health checks gate startup. Never edit a migration already applied. Test additions on a restored copy and prefer additive changes compatible with the previous binary.

```bash
docker compose ps
docker compose logs --tail 100 app
curl -fsS http://127.0.0.1:8187/actuator/health
curl -fsS http://127.0.0.1:8187/actuator/health/readiness
```

Overall health includes the database. Readiness alone is insufficient for financial decisions. For metrics send an admin bearer to /actuator/prometheus. Observe HTTP duration buckets and status labels, Hikari active versus maximum connections and oms_events_dead, oms_events_waiting, oms_events_ready, oms_events_retrying and oms_oldest_ready_seconds sampled every 15 seconds. Initial alert suggestions are any dead event, nonzero stock drift, or a ready age exceeding two lease periods. Tune from real baselines. Correlate the HTTP response header with Audit log and structured worker warnings. The application does not ship a Prometheus server or Grafana installation.

## Incident playbook

|Symptom|Confirm|Recovery and proof|
|---|---|---|
|Unknown checkout result|Inspect order history and original client key|Resend identical body with same key. Verify one ID and one hold per allocation|
|Provider has SUCCESS while applied is blank|Payments shows the two columns side by side. Check attempts and age|Wait for redelivery. Restart app if worker unavailable. Verify one capture and DONE. Never issue a fresh charge|
|WAITING or DEAD|Inspect order, amount, original reference, outcome and error|Admin RESOLVE ends simulated pending. REPLAY retries a dead event with the same reference. Verify applied amount and timeline. Later work for this order waits|
|Reservation appears stale|Check status and expiry|Only RESERVED is sweepable. Sweeper wakes every five seconds for up to ten orders. Pending money requires provider resolution|
|Shipment exception|Find tracking ID in Exceptions or Shipments|Investigate physically, Resume, then Deliver. Counts were consumed at dispatch|
|Return failed to refund|Compare RECEIVED disposition, payment and original capture|Replay the existing refund after reviewing the cause. Never receive twice. Verify aggregate refund and movements|
|Stock mismatch|Stock reconciliation compares movements, allocations and counters|Pause intake for the SKU. Inspect adjustments and dispatch. Adjust only verified physical differences. Escalate ledger drift for controlled correction and review|
|Database unavailable|Check health, pool and DB logs|Restore connectivity, then check outstanding leases and repeat keyed requests. Do not discard the volume or assume an ambiguous commit failed|

For deployment changes, back up the database and configuration separately. A local logical snapshot can be created with `docker compose exec -T db pg_dump -U postgres -Fc -d oms -f /tmp/oms.dump` then copied to a protected directory outside the repository with docker compose cp. Restrict access because the dump contains personal fields and credential hashes. Confirm pg_restore can read the archive and rehearse restoration into an isolated database with roles provisioned. Reconcile external receipts before enabling any worker on a restored copy. Restore drills and recovery objectives remain unverified. Roll back an application image only when its schema remains compatible.

## Security and residual risks

The demo binds only to loopback. Same-origin requests use explicit bearer headers and no ambient authentication cookies. CSRF middleware is disabled for this model. CORS is not opened. Spring Security supplies response headers and an application CSP. Registration accepts no role. Passwords use bcrypt cost 11. Only a digest of a 256-bit random session token is stored server-side. The browser uses sessionStorage, which remains exposed to same-origin script compromise. Tokens expire in eight hours and are revoked on logout or role/status change. Login and registration share 30 attempts per source per database minute. NAT can group users. Explicit DTO fields, bound SQL and allowlisted projections constrain input. Never send real payment information or place secrets in command logs.

Production work remains. Add TLS termination, trusted proxy handling, MFA or enterprise SSO, account recovery and a secret manager. Move owner credentials into a dedicated migration job. Restrict public docs, define privacy retention and redact transport traces. The application can adjust demo audit timestamps and the database owner retains full access. Logs are investigatory evidence without tamper-proof guarantees. Use external immutable storage if required. Add service-level backup, failover, dependency and container review before any real deployment.

Free hosting was considered against [Render's free service constraints](https://render.com/docs/free). Sleeping workers and expiring data are a poor match for reliable reservation expiry and an interview ledger. Local Compose keeps the demonstration controlled and incurs no cloud spend. Kubernetes and separate services would require workload and failover evidence first.
