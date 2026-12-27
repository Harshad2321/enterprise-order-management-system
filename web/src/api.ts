export type Row = Record<string, any>;
export const money = (n: number) =>
  new Intl.NumberFormat("en-IN", {
    style: "currency",
    currency: "INR",
    minimumFractionDigits: 2,
  }).format(n / 100);
export const date = (d: string) =>
  new Date(d).toLocaleString("en-GB", {
    day: "numeric",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });
let session = sessionStorage.getItem("session") || "";
export function authenticate(token: string) {
  session = token;
  sessionStorage.setItem("session", token);
}
export async function api(
  path: string,
  body?: Row,
  method = body ? "POST" : "GET",
  key: string = crypto.randomUUID(),
) {
  const response = await fetch("/api/" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": key,
      ...(session ? { Authorization: "Bearer " + session } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await response.text();
  if (response.status === 401 && path !== "login") {
    authenticate("");
    window.dispatchEvent(new Event("expired"));
  }
  const value = data ? JSON.parse(data) : null;
  if (!response.ok)
    throw Error(
      value?.message ||
        "Operation failed. Reference " +
          response.headers.get("X-Correlation-ID"),
    );
  return value;
}
export async function choices(view: string) {
  const all: Row[] = [];
  for (let i = 0; i < 10; i++) {
    const p = await api("list/" + view + "?size=100&page=" + i);
    all.push(...p.rows);
    if (!p.more) break;
  }
  return all;
}
