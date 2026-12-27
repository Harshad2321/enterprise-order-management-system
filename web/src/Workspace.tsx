import { useEffect, useState } from "react";
import {
  ArrowUpRight,
  ShoppingBag,
  IndianRupee,
  PackageCheck,
  TriangleAlert,
  ChevronRight,
  ArrowRight,
  Warehouse,
} from "lucide-react";
import { type Row, api, date, money } from "./api";
export const columns: Record<string, string> = {
  orders: "id name channel status total created",
  fulfillment: "id name channel status total created",
  products: "sku name category price available active",
  stock: "sku warehouse units reserved available status",
  warehouses: "code name skus units reserved",
  accounts: "id name email role active",
  prices: "sku price at",
  movements: "id sku warehouse oid units reserved reason actor at",
  payments:
    "id oid kind amount scenario status provider applied attempts created",
  shipments: "id oid sku warehouse qty tracking status",
  returns: "id oid sku qty amount reason disposition status",
  addresses: "address",
  audit: "id actor oid action correlation at",
  reconciliation: "sku warehouse units ledger reserved allocated status",
  exceptions: "oid kind status error created",
  lines: "sku title warehouse price net qty shipped claimed",
  history: "at actor action",
};
export const pretty = (s: string) =>
  s.charAt(0).toUpperCase() + s.slice(1).toLowerCase();
export function Badge({ value }: { value: string }) {
  return <span className={"badge " + value}>{pretty(value)}</span>;
}
function cell(row: Row, k: string) {
  const v = row[k];
  if (v == null) return "—";
  if (["amount", "price", "total", "net"].includes(k)) return money(v);
  if (["created", "at"].includes(k)) return date(v);
  if (k === "status") return <Badge value={v} />;
  if (k === "active") return v ? "Yes" : "No";
  if (["id", "oid"].includes(k)) return <strong>#{v}</strong>;
  return String(v);
}
export function Table({
  view,
  rows,
  open,
  actions,
  cols,
}: {
  view: string;
  rows: Row[];
  open?: (r: Row) => void;
  actions?: (r: Row) => React.ReactNode;
  cols?: string;
}) {
  if (!rows.length) return <div className="empty">No records to show</div>;
  const keys = (cols || columns[view]).split(" ");
  const names: Row = {
    oid: "Order",
    id: view === "orders" || view === "fulfillment" ? "Order" : "ID",
    sku: "SKU",
    at: "Time",
    qty: "Qty",
    units: "On hand",
    name: view === "orders" || view === "fulfillment" ? "Customer" : "Name",
    net: "Incl. tax",
  };
  return (
    <div className="scroll">
      <table>
        <thead>
          <tr>
            {keys.map((k) => (
              <th key={k}>{names[k] || pretty(k)}</th>
            ))}
            {(open || actions) && <th aria-label="Actions" />}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr
              key={i}
              onClick={() => open?.(r)}
              className={open ? "link" : ""}
            >
              {keys.map((k) => (
                <td key={k}>{cell(r, k)}</td>
              ))}
              {open ? (
                <td>
                  <button aria-label="Open record" className="icon">
                    <ChevronRight size={16} />
                  </button>
                </td>
              ) : actions ? (
                <td>
                  <div className="inline">{actions(r)}</div>
                </td>
              ) : null}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
export function Overview({
  go,
  open,
  version,
}: {
  go: (s: string, status?: string) => void;
  open: (id: number) => void;
  version: number;
}) {
  const [data, set] = useState<Row>();
  const [error, fail] = useState("");
  useEffect(() => {
    Promise.all([api("overview"), api("list/orders?size=6")])
      .then(([d, p]) => {
        set({ ...d, rows: p.rows });
        fail("");
      })
      .catch((e) => fail(e.message));
  }, [version]);
  if (error) return <p role="alert">{error}</p>;
  if (!data) return <p>Loading operations…</p>;
  const { totals: t, trend, sites, rows } = data;
  const max = Math.max(1, ...trend.map((x: Row) => x.volume));
  return (
    <>
      <section className="metrics panel">
        {[
          ["Total orders", t.orders, ShoppingBag, "orders"],
          ["Net captured", money(t.revenue), IndianRupee, "payments"],
          ["Awaiting dispatch", t.ready, PackageCheck, "fulfillment"],
          [
            "Open exceptions",
            t.exceptions + t.stalled,
            TriangleAlert,
            "exceptions",
          ],
        ].map(([title, value, Icon, target]) => (
          <button key={title} onClick={() => go(target)}>
            <span>
              <Icon size={17} />
              {title}
              <ArrowUpRight size={15} />
            </span>
            <b>{value}</b>
          </button>
        ))}
      </section>
      <div className="split">
        <section className="panel chart">
          <div className="row">
            <h2>Order volume</h2>
            <small>Last 14 days · UTC</small>
          </div>
          <div className="bars">
            {trend.map((d: Row, i: number) => (
              <div key={i} title={d.day + " · " + money(d.value)}>
                <small>{d.volume}</small>
                <div style={{ height: (100 * d.volume) / max + "%" }} />
                <small>{d.day.split(" ")[0]}</small>
              </div>
            ))}
          </div>
        </section>
        <section className="panel sites">
          <div className="row">
            <h2>Warehouse load</h2>
            <button
              className="icon"
              aria-label="View warehouses"
              onClick={() => go("warehouses")}
            >
              <ArrowRight size={18} />
            </button>
          </div>
          <small>Reserved / on hand · units</small>
          {sites.length ? (
            sites.map((s: Row) => (
              <div key={s.code}>
                <div className="row">
                  <span>
                    <Warehouse size={14} /> {s.name}
                  </span>
                  <small>
                    {s.reserved} / {s.units}
                  </small>
                </div>
                <progress max={s.units || 1} value={s.reserved} />
              </div>
            ))
          ) : (
            <p>No warehouses</p>
          )}
        </section>
      </div>
      <section className="panel">
        <div className="row pad">
          <h2>Recent orders</h2>
          <button className="text" onClick={() => go("orders")}>
            All orders <ArrowRight size={15} />
          </button>
        </div>
        <Table view="orders" rows={rows} open={(r) => open(r.id)} />
      </section>
      <div className="inline">
        <button onClick={() => go("stock", "LOW")}>
          {t.low} low stock positions
        </button>
        <button onClick={() => go("returns", "OPEN")}>
          {t.pending} open returns
        </button>
      </div>
    </>
  );
}
