import { useEffect, useRef, useState } from "react";
import { X, Plus, Trash2 } from "lucide-react";
import { api, choices, money, type Row } from "./api";
import { pretty } from "./Workspace";
type Field = [string, string, (string | [string, string])[]?, string?];
export type FormSpec = {
  title: string;
  fields: Field[];
  values?: Row;
  submit: (values: Row, key: string) => Promise<void>;
  danger?: boolean;
};
export function Form({ spec, close }: { spec: FormSpec; close: () => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const [error, fail] = useState(""),
    [busy, set] = useState(false);
  const [count, lines] = useState([0]);
  const [request] = useState(
    () => new Map<string, ReturnType<typeof crypto.randomUUID>>(),
  );
  useEffect(() => {
    ref.current?.showModal();
  }, []);
  return (
    <dialog
      ref={ref}
      onCancel={(e) => {
        e.preventDefault();
        if (!busy) close();
      }}
    >
      <div className="row">
        <h2>{spec.title}</h2>
        <button
          disabled={busy}
          aria-label="Close"
          className="icon"
          onClick={close}
        >
          <X size={18} />
        </button>
      </div>
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          const data: Row = Object.fromEntries(new FormData(e.currentTarget));
          const signature = JSON.stringify(data);
          if (!request.has(signature))
            request.set(signature, crypto.randomUUID());
          set(true);
          fail("");
          try {
            await spec.submit(data, request.get(signature)!);
            close();
          } catch (e: any) {
            fail(e.message);
          } finally {
            set(false);
          }
        }}
      >
        {spec.fields.map(([key, label, options, type]) =>
          key === "items" ? (
            <div key={key}>
              <h3>{label}</h3>
              {count.map((n) => (
                <div key={n} className="items">
                  <select aria-label="Product" required name={"sku" + n}>
                    {(options as [string, string][]).map(([v, k]) => (
                      <option key={v} value={v}>
                        {k}
                      </option>
                    ))}
                  </select>
                  <input
                    aria-label="Units"
                    type="number"
                    min={1}
                    max={1000}
                    required
                    name={"qty" + n}
                    defaultValue={1}
                  />
                  <button
                    type="button"
                    aria-label="Remove line"
                    disabled={count.length === 1}
                    onClick={() => lines(count.filter((x) => x !== n))}
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              ))}
              <button
                type="button"
                className="text"
                disabled={count.length >= 40}
                onClick={() => lines([...count, Math.max(...count) + 1])}
              >
                <Plus size={15} /> Add line
              </button>
            </div>
          ) : (
            <label key={key}>
              {label}
              {options ? (
                <select name={key} required defaultValue={spec.values?.[key]}>
                  {options.map((v) =>
                    Array.isArray(v) ? (
                      <option value={v[0]} key={v[0]}>
                        {v[1]}
                      </option>
                    ) : (
                      <option key={v}>{v}</option>
                    ),
                  )}
                </select>
              ) : (
                <input
                  type={type || "text"}
                  name={key}
                  required
                  defaultValue={spec.values?.[key]}
                  min={key === "units" ? -1000000 : 1}
                  maxLength={key === "note" ? 160 : 250}
                />
              )}
            </label>
          ),
        )}
        {error && <p role="alert">{error}</p>}
        <div className="row">
          <button type="button" disabled={busy} onClick={close}>
            Back
          </button>
          <button
            className={spec.danger ? "danger" : "primary"}
            disabled={busy}
          >
            {busy ? "Saving…" : "Confirm"}
          </button>
        </div>
      </form>
    </dialog>
  );
}
export async function editor(
  view: string,
  user: Row,
  r: Row,
  done: (id?: number) => void,
): Promise<FormSpec> {
  const send = (path: string, body: Row, key: string, method = "POST") =>
    api(path, body, method, key).then(() => done());
  switch (view) {
    case "orders": {
      const [products, accounts, addresses] = await Promise.all([
        choices("products"),
        user.role === "CUSTOMER" ? [] : choices("accounts"),
        choices("addresses"),
      ]);
      const items = products.filter((x) => x.active && x.available);
      if (!items.length) throw Error("No active products with stock");
      const fields: Field[] = [];
      if (user.role !== "CUSTOMER")
        fields.push([
          "customer",
          "Customer",
          accounts
            .filter((a) => a.active && a.role === "CUSTOMER")
            .map((a) => [a.id, a.name + " · " + a.email]),
        ]);
      fields.push([
        "channel",
        "Channel",
        user.role === "CUSTOMER" ? ["WEB"] : ["STORE", "PHONE", "WEB"],
      ]);
      if (addresses.length && user.role === "CUSTOMER")
        fields.push([
          "address",
          "Saved address",
          addresses.map((a) => [a.address, a.address]),
        ]);
      else fields.push(["address", "Delivery address"]);
      fields.push([
        "items",
        "Products · units",
        items.map((p) => [
          p.sku,
          p.name + " · " + money(p.price) + " (" + p.available + ")",
        ]),
      ]);
      return {
        title: "New order",
        fields,
        submit: async (d, k) => {
          const items: Row = {};
          for (const key of Object.keys(d).filter((k) => k.startsWith("sku")))
            items[d[key]] =
              (items[d[key]] || 0) + Number(d["qty" + key.slice(3)]);
          done(
            await api(
              "orders",
              {
                customer: Number(d.customer || user.id),
                channel: d.channel,
                address: d.address,
                items,
              },
              "POST",
              k,
            ),
          );
        },
      };
    }
    case "stock":
      return {
        title: "Adjust inventory",
        values: r,
        fields: [
          ["sku", "SKU", (await choices("products")).map((x) => x.sku)],
          [
            "warehouse",
            "Warehouse",
            (await choices("warehouses")).map((x) => x.code),
          ],
          ["units", "Change in units (+ / −)", undefined, "number"],
          ["reason", "Reason"],
        ],
        submit: (d, k) => send("stock", { ...d, units: Number(d.units) }, k),
      };
    case "products":
      return {
        title: r.sku ? "Edit product" : "Add product",
        fields: [
          ...(!r.sku ? [["sku", "SKU · uppercase"] as Field] : []),
          ["name", "Product name"],
          ["category", "Category"],
          ["price", "Price in paise", undefined, "number"],
          ["active", "Active", ["Yes", "No"]],
        ],
        values: { ...r, active: r.active === false ? "No" : "Yes" },
        submit: (d, k) =>
          send(
            "products",
            {
              ...d,
              sku: r.sku || d.sku,
              price: Number(d.price),
              active: d.active === "Yes",
            },
            k,
            "PUT",
          ),
      };
    case "accounts":
      return {
        title: "Access · " + r.name,
        values: { role: r.role, active: r.active ? "Yes" : "No" },
        fields: [
          ["role", "Role", ["CUSTOMER", "OPS", "ADMIN"]],
          ["active", "Active", ["Yes", "No"]],
        ],
        submit: (d, k) =>
          send(
            "accounts/" + r.id,
            { role: d.role, active: d.active === "Yes" },
            k,
            "PUT",
          ),
      };
    case "warehouses":
      return {
        title: "Open warehouse",
        fields: [
          ["code", "Site code · uppercase"],
          ["name", "Name"],
        ],
        submit: (d, k) => send(view, d, k),
      };
    default:
      return r.id
        ? {
            title: "Remove this address?",
            danger: true,
            fields: [],
            submit: (d, k) => send("addresses/" + r.id, d, k, "DELETE"),
          }
        : {
            title: "Save address",
            fields: [["address", "Full address"]],
            submit: (d, k) => send(view, d, k),
          };
  }
}
export function actionForm(
  order: Row,
  staff: boolean,
  action: string,
  ref: number | undefined,
  done: () => void,
): FormSpec {
  const fields: Field[] = [];
  if (["SHIP", "REQUEST"].includes(action))
    fields.push(["qty", "Units", undefined, "number"]);
  if (action === "REQUEST") fields.push(["note", "Reason"]);
  if (action === "AMEND") fields.push(["note", "New delivery address"]);
  if (action === "RECEIVE")
    fields.push(["disposition", "Disposition", ["RESTOCK", "SCRAP"]]);
  if (staff && action === "PAY")
    fields.push([
      "scenario",
      "Simulated gateway",
      ["SUCCESS", "DECLINE", "PENDING", "TIMEOUT", "FAIL"],
    ]);
  if (
    staff &&
    (action === "RECEIVE" || (action === "CANCEL" && order.status === "PAID"))
  )
    fields.push([
      "scenario",
      "Simulated refund",
      ["SUCCESS", "FAIL", "TIMEOUT"],
    ]);
  return {
    title: pretty(action) + " · order #" + order.id,
    fields,
    danger: ["CANCEL", "REJECT"].includes(action),
    submit: async (d, k) => {
      if (d.qty) d.qty = Number(d.qty);
      await api(
        "orders/" + order.id + "/actions",
        { action, ref, ...d },
        "POST",
        k,
      );
      done();
    },
  };
}
