# Verification record

Local runs on 27 December 2026. Independent demonstration on Windows, Node 26.13.1, Docker Desktop Linux engine, 16 reported logical CPUs and 1.915 GiB engine memory, Java 21 and PostgreSQL 17.12. Browser runs used Playwright 1.58.2 with installed Edge. Chromium download stalled locally. The workflow uses Chromium on Linux. No hosted run is claimed.

## Acceptance and traceability

|Risk / requirement|Acceptance condition|Observed evidence|
|---|---|---|
|R1 oversell|36 attempts on 10 units yield 10 winners and zero free units|oneWinnerPerUnit passed|
|R2 duplicate checkout|16 calls with one key yield one ID and three held units. Mismatch conflicts|duplicateRequestsAndMismatch passed|
|R3 partial commit|Unknown second SKU rolls back earlier conditional hold, movement and key|atomicFastPathRollsBackOnFailedSplit passed|
|R4 lost reply|One provider receipt, one applied event after retry and six duplicate callbacks|timeoutAndDuplicateCallback passed|
|R5 expiry|Expired reserved order releases. A pending, later paid order keeps stock|expirationAndPayment passed|
|R6 contention|Concurrent checkout requests and sweeps yield one payment job, concurrent consumers apply one PAID transition|competingCheckoutsAndExpiry passed|
|R7 decline and ownership|Foreign account denied, declined funds release hold|declineAndOwner and HTTP checks passed|
|R8 valuation|Per-unit half-up rounding, immutable order price after catalog edit|roundPerUnit and partialDeliveryReturnAndReplay passed|
|R9 fulfillment and recovery|Two sites, three shipments, blocked delivery, over-claim rejected, failed refund quarantined and replayed, refund ceiling enforced|partialDeliveryReturnAndReplay passed|
|R10 return contention|Eight claimants, one allowance. Rejection frees it. Scrap and timeout give full refund with no restock|returnsSerializeAndRejectFreesEligibility passed|
|R11 access, contracts and financial consistency|OpenAPI paths, 15 views, customer boundaries, unknown registration fields, revoked sessions, admin metrics, cancellation and no stock drift|tests/api.mjs passed|
|R12 operator usability|Login, intake, two shipments, exception, resume, delivery, partial return, receipt, refund, mobile navigation, logout|web/browser.mjs passed|
|R13 process recovery|Provider receipt visible with PENDING before restart. Same session sees PAID with one job, two attempts, exact capture|tests/restart.mjs passed|
|R14 installability|Fresh clone and new volume reach healthy state and pass browser and API checks|setup.ps1 and Docker health checks passed|

Final JUnit run on disposable PostgreSQL ran **10 tests, 0 failures, 0 errors, 0 skipped** in 4.007 seconds of suite time. Two additional independent program suites cover API and browser behavior. JUnit exercises Spring proxies and real migrations. Expiry is forced by moving a database deadline. The concurrency test runs sweeps with payment attempts and checks a past deadline after confirmation. It does not exhaust every scheduler interleaving. The restart was a controlled container restart, not a power failure. The production npm dependency audit reported zero findings in that run. No certification, backend CVE clearance, penetration test or uptime claim.

### Defects encountered

- A cancellation without a return ID was misclassified as a second charge. The unique index prevented the insert. Explicit operation kind fixed it.
- The dashboard initially used an invalid PostgreSQL date alias. Fixed and included overview in HTTP checks.
- The bind-mounted initialization script stalled in a temporary directory. Replaced with a small database image. Fresh checkout verification passed on port 8190.
- Hosted CI and cloud deployment are outside these local observations. All screenshots use the actual synthetic ledger.

## Reproduce

Use a fresh project checkout for lab work. Generate .env as in the README. The verification database lives on tmpfs. Lab data persists between runs. Use fresh volumes to match the initial dataset. Do not point load or restart scripts at the main demonstration.

```powershell
docker compose -f compose.test.yaml up --abort-on-container-exit --exit-code-from tests
docker compose -f compose.test.yaml down
$env:PORT="8188"
docker compose -p meridian-lab up --build -d --wait
npm.cmd ci --prefix web
$env:BROWSER_CHANNEL="msedge"
node --env-file=.env web/browser.mjs
node --env-file=.env tests/api.mjs
node --env-file=.env tests/restart.mjs
node --env-file=.env tests/load.mjs
docker compose -p meridian-lab cp tests/contention.sh db:/tmp/bench.sh
docker compose -p meridian-lab exec -T db sh /tmp/bench.sh
docker compose -p meridian-lab down
Remove-Item Env:PORT
```

For Linux use the [CI commands](../.github/workflows/verify.yml) with Chromium installed and BROWSER_CHANNEL unset. Set SCREENSHOTS=1 only to replace the three documentation images. Node 22+ can read the ignored .env with the commands above. PORT from the process overrides the file. Tests create synthetic records. The SQL comparison truncates only its dedicated bench_slot table inside the lab.

## Local load experiment

One process drove closed-loop requests over loopback with a shared operator session, consuming response bodies. A fresh seed contains 96 orders, 12 SKUs and three sites. Browser, API and restart checks added three orders. A dedicated product had 10,000 units at one site. After 40 reads and 20 reservations of warmup, first-page reads ran at 1 and 12 concurrent clients, followed by single-unit orders on the same SKU at both levels. Each operation used a new key. The last 120 orders then requested charges. Nearest-rank timings include JSON and HTTP. Zero failed measured requests. No application cache.

|Operation|Requests|Clients|req/s|p50 ms|p95 ms|p99 ms|
|---|---:|---:|---:|---:|---:|---:|
|Read first page|240|1|334.2|2.80|4.35|5.54|
|Read first page|240|12|1950.1|5.61|9.01|12.06|
|Reserve|120|1|172.0|5.47|9.43|11.23|
|Reserve|120|12|536.0|17.03|62.47|74.93|
|Submit payment|120|12|1225.7|7.39|27.01|27.49|

The same burst completed **54.14 charges/s** including submission and 100 ms queue polling. Receipts for all 120 were checked. The gap between submission and completion means sustained bursts will accumulate work. Drain is bounded to 32 jobs per 500 ms fixed-delay tick plus execution time. After the run Docker reported 253.2 MiB app and 106.3 MiB database memory. These are snapshots, not peaks.

**Earlier baseline** at commit bac5613 used ordered locks for every basket. At 12 clients reservation throughput was 506.1/s with p50 9.81, p95 95.98 and p99 153.35 ms. At one client it was 177.0/s. The second build had higher 12-client throughput and smaller tail times alongside worse median and single-client throughput. Synthetic inventory distribution and database roles also changed. These short runs are noisy and cannot isolate causality. Measurements precede final telemetry and access refinements. They do not establish production capacity.

### Database comparison

pgbench on one row, 12 clients, four threads, 200 transactions each. Each test begins at 2,400 units. Conditional UPDATE achieved 6,813 attempts/s with 2,400 applied. SELECT FOR UPDATE plus UPDATE reached 3,143 attempts/s with 2,400 applied. A version predicate without retries reached 7,233 attempts/s but only 317 applied. A predicate miss still counts as a completed SQL transaction. This isolated experiment motivated the conditional fast path with a locked split fallback. It says nothing about fairness or real warehouse demand.

EXPLAIN ANALYZE BUFFERS on customer 3 history ordered by descending ID with limit 21 chose sequential scan plus 28 kB quicksort over 359 orders, retained 12 rows, hit 15 shared buffers and took 0.117 ms excluding planning. No index forcing is warranted at this size. A composite owner/ID index supports larger histories. Deep offsets, text scans, whole-ledger reconciliation and dashboard sums need larger datasets and repeat plans before scale claims.
