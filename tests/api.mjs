import { api, login, key, list, act } from "./client.mjs";
import assert from "node:assert/strict";
const admin = await login();
const metrics = await fetch(
  "http://127.0.0.1:" + process.env.PORT + "/actuator/prometheus",
  { headers: { Authorization: "Bearer " + admin } },
);
assert.equal(metrics.status, 200);
assert.match(await metrics.text(), /oms_events_ready/);
const paths = (await api("/v3/api-docs")).paths;
assert(paths["/api/orders"] && paths["/api/orders/{id}/actions"]);
await api("/api/me", null, null, 401);
for (const view of "orders stock products warehouses accounts movements prices returns shipments payments audit addresses reconciliation exceptions fulfillment".split(
  " ",
)) {
  const p = await list(view, admin);
  assert(Array.isArray(p.rows) && p.rows.length <= 20);
}
await api("/api/overview", admin);
const email = key() + "@example.invalid",
  password = key();
const uid = await api(
  "/api/register",
  null,
  { name: "Demo", email, password },
  201,
);
const customer = await login(email, password);
await api(
  "/api/accounts/" + uid,
  customer,
  { active: true, role: "ADMIN" },
  403,
  "PUT",
);
await api("/actuator/prometheus", customer, null, 403);
await api(
  "/api/register",
  null,
  { name: "Demo", email, password, role: "ADMIN" },
  400,
);
await api("/api/list/accounts", customer, null, 403);
await api("/api/list/products?size=200", customer, null, 400);
await api(
  "/api/orders/" + (await list("orders", admin)).rows[0].id,
  customer,
  null,
  403,
);
const address = await api("/api/addresses", customer, {
  address: "Fictional site",
});
await api("/api/addresses/" + address, customer, null, 200, "DELETE");
const basket = {
  customer: uid,
  channel: "WEB",
  address: "Test",
  items: { "MR-100": 2, "MR-101": 1 },
};
const k = key();
const id = await api("/api/orders", customer, basket, 201, "POST", k);
assert.equal(await api("/api/orders", customer, basket, 201, "POST", k), id);
await api(
  "/api/orders",
  customer,
  { ...basket, items: { "MR-101": 1, "MR-100": 2 } },
  201,
  "POST",
  k,
);
await api(
  "/api/orders",
  customer,
  { ...basket, address: "Different" },
  409,
  "POST",
  k,
);
await act(id, customer, "AMEND", { note: "New address" });
await act(id, customer, "SHIP", { qty: 1, ref: 1 }, 403);
await act(id, customer, "PAY");
const detail = () => api("/api/orders/" + id, customer);
for (let i = 0; i < 40 && (await detail()).status !== "PAID"; i++)
  await new Promise((r) => setTimeout(r, 150));
assert.equal((await detail()).status, "PAID");
await act(id, customer, "CANCEL");
for (let i = 0; i < 40 && (await detail()).status !== "REFUNDED"; i++)
  await new Promise((r) => setTimeout(r, 150));
assert.equal((await detail()).status, "REFUNDED");
assert.equal((await list("orders", customer)).rows.length, 1);
await api(
  "/api/accounts/" + uid,
  admin,
  { active: false, role: "CUSTOMER" },
  200,
  "PUT",
);
await api("/api/me", customer, null, 401);
assert.equal((await list("reconciliation?status=DRIFT", admin)).rows.length, 0);
await api("/api/logout", admin, {});
await api("/api/me", admin, null, 401);
console.log(
  "API contract, all list views, roles, session revocation, ownership, address, multi-item retry, payment and cancellation refund passed",
);
