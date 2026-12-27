import { useEffect, useState } from "react";
import {
  ArrowUpRight,
  ArrowRight,
  ChevronRight,
  TriangleAlert,
  PackageMinus,
  Undo2,
} from "lucide-react";
import { Freight } from "./Freight";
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
  if (k === "warehouse" || k === "code")
    return <span className="sitecode">{v}</span>;
  if (k === "available" && row.units != null)
    return (
      <span className="balance">
        {v}
        <meter
          aria-label="Available stock"
          min={0}
          max={row.units || 1}
          value={v}
        />
      </span>
    );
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
              <th key={k} data-field={k}>
                {names[k] || pretty(k)}
              </th>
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
                <td key={k} data-field={k} data-label={names[k] || pretty(k)}>
                  {cell(r, k)}
                </td>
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
  const queue = [
    {
      title: "Exceptions",
      count: t.exceptions + t.stalled,
      icon: TriangleAlert,
      view: "exceptions",
    },
    {
      title: "Low stock",
      count: t.low,
      icon: PackageMinus,
      view: "stock",
      status: "LOW",
    },
    {
      title: "Open returns",
      count: t.pending,
      icon: Undo2,
      view: "returns",
      status: "OPEN",
    },
  ];
  return (
    <div className="board">
      <section className="dispatch">
        <Freight />
        <div className="dispatchCopy">
          <small>
            <span className="stamp" /> Fulfillment
          </small>
          <b>{t.ready}</b>
          <h2>Awaiting dispatch</h2>
          <button onClick={() => go("fulfillment")}>
            Open queue <ArrowRight size={16} />
          </button>
        </div>
      </section>
      <section className="queues">
        <h2>Needs attention</h2>
        {queue.map(({ title, count, icon: Icon, view, status }) => (
          <button key={view} onClick={() => go(view, status)}>
            <Icon size={19} />
            {title}
            <b>{count}</b>
            <ArrowUpRight size={16} />
          </button>
        ))}
      </section>
      <section className="register">
        <div className="row sectiontitle">
          <h2>Latest orders</h2>
          <button className="text" onClick={() => go("orders")}>
            View all <ArrowRight size={16} />
          </button>
        </div>
        <Table view="orders" rows={rows} open={(r) => open(r.id)} />
        <div className="ledger">
          <button onClick={() => go("orders")}>
            Total orders <b>{t.orders}</b>
          </button>
          <button onClick={() => go("payments")}>
            Net captured <b>{money(t.revenue)}</b>
          </button>
        </div>
      </section>
      <div className="rail">
        <section className="sites">
          <div className="row sectiontitle">
            <h2>Warehouses</h2>
            <button
              className="icon"
              aria-label="View warehouses"
              onClick={() => go("warehouses")}
            >
              <ArrowUpRight size={18} />
            </button>
          </div>
          <div className="row">
            <small>Location</small>
            <small>Reserved / on hand</small>
          </div>
          {sites.map((s: Row) => (
            <div key={s.code} className="site">
              <div className="row">
                <span>
                  <span className="sitecode">{s.code}</span> {s.name}
                </span>
                <b>
                  {s.reserved} / {s.units}
                </b>
              </div>
              <progress
                aria-label={s.name + " reserved"}
                max={s.units || 1}
                value={s.reserved}
              />
            </div>
          ))}
          {!sites.length && <p>No warehouses</p>}
        </section>
        <section className="chart">
          <div className="row sectiontitle">
            <h2>Order volume</h2>
            <small>14 days · UTC</small>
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
      </div>
    </div>
  );
}
