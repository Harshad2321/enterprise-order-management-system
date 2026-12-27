import { useEffect, useState } from "react";
import { api, money, date, type Row } from "./api";
import { Badge, Table, pretty } from "./Workspace";
import { actionForm, type FormSpec } from "./Forms";
export function Detail({
  id,
  user,
  version,
  refresh,
  edit,
}: {
  id: number;
  user: Row;
  version: number;
  refresh: () => void;
  edit: (f: FormSpec) => void;
}) {
  const [order, set] = useState<Row>(),
    [error, fail] = useState("");
  useEffect(() => {
    let live = true;
    let timer: number;
    async function load() {
      try {
        const o = await api("orders/" + id);
        if (!live) return;
        set(o);
        fail("");
        if (o.payments.some((p: Row) => p.status === "READY"))
          timer = window.setTimeout(load, 1200);
      } catch (e: any) {
        if (live) fail(e.message);
      }
    }
    load();
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [id, version]);
  if (error) return <p role="alert">{error}</p>;
  if (!order) return <p>Loading order…</p>;
  const o = order,
    s = o.status,
    staff = user.role !== "CUSTOMER";
  const dispatched = o.lines.reduce((n: number, l: Row) => n + l.shipped, 0);
  const units = o.lines.reduce((n: number, l: Row) => n + l.qty, 0);
  const button = (a: string, ref?: number, label?: string) => (
    <button
      className={
        ["PAY", "SHIP", "RECEIVE", "DELIVER"].includes(a) ? "primary" : ""
      }
      onClick={() => edit(actionForm(o, staff, a, ref, refresh))}
    >
      {label || pretty(a)}
    </button>
  );
  return (
    <>
      <div className="dossier">
        <div className="sheets">
          <section className="panel pad manifest">
            <div className="row">
              <div>
                <div className="inline">
                  <h2>{o.name}</h2>
                  <Badge value={s} />
                </div>
                <p>
                  {o.address} · {o.channel} · {date(o.created)}
                </p>
                {s === "RESERVED" && (
                  <small>Hold until {date(o.expires)}</small>
                )}
              </div>
              <div className="inline">
                {s === "RESERVED" && button("AMEND")}
                {["RESERVED", "PAID"].includes(s) && button("CANCEL")}
                {s === "RESERVED" && button("PAY")}
              </div>
            </div>
            <div className="amounts">
              {[
                "subtotal",
                "discount",
                "tax",
                "total",
                "captured",
                "refunded",
              ].map((k) => (
                <div key={k}>
                  <small>{pretty(k)}</small>
                  <b>{money(o[k])}</b>
                </div>
              ))}
            </div>
          </section>
          <section className="panel">
            <div className="row pad">
              <h2>Warehouse allocations</h2>
              {["PAID", "PARTIAL", "SHIPPED", "DELIVERED"].includes(s) && (
                <div className="inline">
                  <small>
                    {dispatched} of {units} units shipped
                  </small>
                  <progress
                    aria-label="Units shipped"
                    max={units}
                    value={dispatched}
                  />
                </div>
              )}
            </div>
            <Table
              view="lines"
              rows={o.lines}
              actions={(r) => (
                <>
                  {staff &&
                    ["PAID", "PARTIAL"].includes(s) &&
                    r.qty > r.shipped &&
                    button("SHIP", r.id)}
                  {s === "DELIVERED" &&
                    r.qty > r.claimed &&
                    button("REQUEST", r.id, "Return")}
                </>
              )}
            />
          </section>
          {o.shipments.length > 0 && (
            <section className="panel">
              <h2 className="pad">Shipments</h2>
              <Table
                view="shipments"
                cols="tracking warehouse sku qty status"
                rows={o.shipments}
                actions={(r) =>
                  staff &&
                  (r.status === "TRANSIT" ? (
                    <>
                      {button("EXCEPTION", r.id)}
                      {button("DELIVER", r.id)}
                    </>
                  ) : (
                    r.status === "EXCEPTION" && button("RESUME", r.id)
                  ))
                }
              />
            </section>
          )}
          {o.returns.length > 0 && (
            <section className="panel">
              <h2 className="pad">Returns</h2>
              <Table
                view="returns"
                cols="id sku qty amount reason disposition status"
                rows={o.returns}
                actions={(r) =>
                  staff &&
                  (r.status === "REQUESTED" ? (
                    <>
                      {button("REJECT", r.id)}
                      {button("APPROVE", r.id)}
                    </>
                  ) : (
                    r.status === "APPROVED" && button("RECEIVE", r.id)
                  ))
                }
              />
            </section>
          )}
          {o.payments.length > 0 && (
            <section className="panel">
              <h2 className="pad">Payment events</h2>
              <Table
                view="payments"
                cols="id kind amount status outcome attempts created"
                rows={o.payments}
                actions={(r) =>
                  user.role === "ADMIN" &&
                  (r.status === "DEAD"
                    ? button("REPLAY", r.id)
                    : r.status === "WAITING" && button("RESOLVE", r.id))
                }
              />
            </section>
          )}
        </div>
        <section className="panel events">
          <h2 className="pad">Order timeline</h2>
          <ol>
            {o.history.map((event: Row, i: number) => (
              <li key={i}>
                <small>
                  <time dateTime={event.at}>{date(event.at)}</time> ·{" "}
                  {event.actor ? "User #" + event.actor : "System"}
                </small>
                <div>{event.action}</div>
              </li>
            ))}
          </ol>
        </section>
      </div>
    </>
  );
}
