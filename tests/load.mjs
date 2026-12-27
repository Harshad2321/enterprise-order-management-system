import { api, login, key, list, act } from "./client.mjs";
import assert from "node:assert/strict";
if (process.env.PORT !== "8188") throw Error("Use the disposable lab on 8188");
const t = await login();
const sku = "BENCH-" + key().slice(0, 8).toUpperCase();
const customer = (await list("accounts?status=CUSTOMER", t)).rows.find(
  (x) => x.active,
).id;
await api(
  "/api/products",
  t,
  { sku, name: "Benchmark", category: "Lab", active: true, price: 2000 },
  200,
  "PUT",
);
await api("/api/stock", t, {
  sku,
  warehouse: "PUN",
  units: 10000,
  reason: "test",
});
async function measure(label, n, c, job) {
  let index = 0;
  const samples = [],
    results = [];
  const start = performance.now();
  await Promise.all(
    Array.from({ length: c }, async () => {
      while (index < n) {
        const i = index++,
          a = performance.now();
        results.push(await job(i));
        samples.push(performance.now() - a);
      }
    }),
  );
  const elapsed = performance.now() - start;
  samples.sort((a, b) => a - b);
  console.log(
    label,
    n,
    c,
    ((1000 * n) / elapsed).toFixed(1),
    ...[0.5, 0.95, 0.99].map((q) => samples[Math.ceil(q * n) - 1].toFixed(2)),
  );
  return results;
}
const read = () => list("orders", t);
const place = () =>
  api(
    "/api/orders",
    t,
    { customer, address: "Lab", channel: "WEB", items: { [sku]: 1 } },
    201,
  );
await measure("warmup", 40, 4, read);
await measure("warmup", 20, 4, place);
for (const c of [1, 12]) await measure("orders", 240, c, read);
for (const c of [1, 12]) {
  const ids = await measure("reserve", 120, c, place);
  if (c === 12) {
    const start = performance.now();
    await measure("enqueue", 120, c, (i) => act(ids[i], t, "PAY"));
    for (let n = 0; n < 300; n++) {
      const jobs = (await list("payments?size=100&status=READY", t)).rows;
      if (!jobs.length) break;
      await new Promise((r) => setTimeout(r, 100));
    }
    const end = performance.now();
    const payments = (
      await Promise.all(
        [0, 1].map((page) => list("payments?size=100&page=" + page, t)),
      )
    ).flatMap((p) => p.rows);
    assert.equal(
      payments.filter((j) => ids.includes(j.oid) && j.applied === "SUCCESS")
        .length,
      120,
    );
    console.log(
      "charge/s including enqueue and polling",
      (120000 / (end - start)).toFixed(2),
    );
  }
}
assert.equal((await list("reconciliation?status=DRIFT", t)).rows.length, 0);
