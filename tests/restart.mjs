import { login, api, act, list } from "./client.mjs";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
assert.equal(process.env.PORT, "8188");
const t = await login();
const customer = (await list("accounts?status=CUSTOMER", t)).rows.find(
  (x) => x.active,
).id;
const id = await api(
  "/api/orders",
  t,
  {
    customer,
    address: "Recovery fixture",
    channel: "WEB",
    items: { "MR-102": 1 },
  },
  201,
);
await act(id, t, "PAY", { scenario: "TIMEOUT" });
const detail = () => api("/api/orders/" + id, t);
for (let i = 0; i < 30 && (await detail()).payments[0].attempts === 0; i++)
  await new Promise((r) => setTimeout(r, 50));
assert.equal((await detail()).status, "PENDING");
assert.equal(
  (await list("payments", t)).rows.find((j) => j.oid === id).provider,
  "SUCCESS",
);
execFileSync("docker", ["compose", "-p", "meridian-lab", "restart", "app"], {
  stdio: "inherit",
});
for (let i = 0; i < 90; i++) {
  try {
    if ((await detail()).status === "PAID") break;
  } catch {}
  await new Promise((r) => setTimeout(r, 500));
}
const final = await detail();
assert.equal(final.status, "PAID");
assert.equal(final.payments.length, 1);
assert.equal(final.captured, final.total);
assert.equal(final.payments[0].attempts, 2);
console.log(
  "Lost provider reply survived restart with one charge and two attempts",
);
