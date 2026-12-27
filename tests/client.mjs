import assert from "node:assert/strict";
export const base = "http://127.0.0.1:" + process.env.PORT;
export const key = () => crypto.randomUUID();
export async function api(
  path,
  token,
  body,
  expected,
  method = body ? "POST" : "GET",
  k = key(),
) {
  const response = await fetch(base + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: "Bearer " + token } : {}),
      "Idempotency-Key": k,
    },
    body: body && JSON.stringify(body),
  });
  const text = await response.text();
  assert.equal(
    response.status,
    expected || 200,
    path +
      " " +
      response.status +
      " " +
      (response.ok ? "" : text.slice(0, 150)),
  );
  assert(response.headers.get("X-Correlation-ID"));
  return text ? JSON.parse(text) : null;
}
export const login = async (
  email = "admin@meridian.example",
  password = process.env.ADMIN_PASSWORD,
) => (await api("/api/login", null, { email, password })).token;
export const list = (name, token) => api("/api/list/" + name, token);
export const act = (id, token, action, extra = {}, status = 200, k) =>
  api(
    "/api/orders/" + id + "/actions",
    token,
    { action, ...extra },
    status,
    "POST",
    k,
  );
