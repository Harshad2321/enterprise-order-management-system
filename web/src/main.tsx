import { createRoot } from "react-dom/client";
import { useState, useEffect } from "react";
import {
  ChevronDown,
  LayoutGrid,
  ShoppingBag,
  PackageCheck,
  Truck,
  Undo2,
  Wallet,
  Boxes,
  Warehouse,
  Tags,
  History,
  Users,
  ScrollText,
  AlertTriangle,
  ShieldCheck,
  MapPin,
  LogOut,
  Search,
  RefreshCw,
  Plus,
  Menu,
  ChevronRight,
  ArrowLeft,
  ArrowDownUp,
  ChartNoAxesColumn,
} from "lucide-react";
import { api, authenticate, type Row } from "./api";
import { Overview, Table, pretty } from "./Workspace";
import { editor, Form, type FormSpec } from "./Forms";
import { Detail } from "./Detail";
import { Mark, Freight } from "./Freight";
import "./style.css";

const links: Row = {
  overview: LayoutGrid,
  orders: ShoppingBag,
  fulfillment: PackageCheck,
  shipments: Truck,
  returns: Undo2,
  payments: Wallet,
  products: Tags,
  prices: ChartNoAxesColumn,
  stock: Boxes,
  warehouses: Warehouse,
  movements: History,
  reconciliation: ShieldCheck,
  exceptions: AlertTriangle,
  accounts: Users,
  audit: ScrollText,
  addresses: MapPin,
};
const labels: Row = {
  products: "Catalog",
  stock: "Inventory",
  prices: "Price history",
  audit: "Audit log",
  accounts: "Accounts",
  movements: "Stock movements",
  reconciliation: "Stock reconciliation",
};
const title = (s: string) => labels[s] || pretty(s);
const filters: Row = {
  orders:
    "RESERVED PENDING PAID PARTIAL SHIPPED DELIVERED DECLINED REFUNDING REFUNDED CANCELLED EXPIRED",
  returns: "OPEN REQUESTED APPROVED REJECTED RECEIVED REFUNDED",
  shipments: "TRANSIT EXCEPTION DELIVERED",
  payments: "READY WAITING DEAD DONE",
  stock: "LOW HEALTHY",
  accounts: "ADMIN OPS CUSTOMER",
  reconciliation: "MATCH DRIFT",
  exceptions: "WAITING DEAD EXCEPTION",
};
function Brand() {
  return (
    <div className="brand">
      <Mark /> Meridian
    </div>
  );
}
function Login({ enter }: { enter: (u: Row) => void }) {
  const [signup, mode] = useState(false),
    [error, fail] = useState(""),
    [busy, wait] = useState(false);
  return (
    <main className="login">
      <div className="poster">
        <Brand />
        <div>
          <small>ORDER MANAGEMENT SYSTEM</small>
          <h1>
            From shelf
            <br />
            to shipment<span>.</span>
          </h1>
        </div>
        <Freight />
        <div className="ticket">
          <i />
          MERIDIAN &nbsp; / &nbsp; OPERATIONS
        </div>
      </div>
      <section>
        <Brand />
        <h1>{signup ? "Customer registration" : "Sign in"}</h1>
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            wait(true);
            fail("");
            const data = Object.fromEntries(new FormData(e.currentTarget));
            try {
              if (signup) await api("register", data);
              const u = await api("login", {
                email: data.email,
                password: data.password,
              });
              authenticate(u.token);
              enter(u);
            } catch (e: any) {
              fail(e.message);
            } finally {
              wait(false);
            }
          }}
        >
          {signup && (
            <label>
              Full name
              <input name="name" required maxLength={80} />
            </label>
          )}
          <label>
            Email
            <input name="email" type="email" required autoComplete="username" />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              minLength={12}
              maxLength={72}
              required
              autoComplete={signup ? "new-password" : "current-password"}
            />
          </label>
          {error && <p role="alert">{error}</p>}
          <button className="primary" disabled={busy}>
            {busy ? "Please wait…" : signup ? "Create account" : "Sign in"}
          </button>
          <button
            type="button"
            className="text"
            onClick={() => {
              mode(!signup);
              fail("");
            }}
          >
            {signup ? "Back to sign in" : "Register as a customer"}
          </button>
        </form>
      </section>
    </main>
  );
}
function App() {
  const [user, setUser] = useState<Row | null>(),
    [view, setView] = useState("orders"),
    [id, open] = useState<number>(),
    [version, bump] = useState(0),
    [q, search] = useState(""),
    [status, filter] = useState(""),
    [page, jump] = useState(0),
    [asc, sort] = useState(false),
    [data, set] = useState<Row>(),
    [error, fail] = useState(""),
    [form, edit] = useState<FormSpec>(),
    [mobile, toggle] = useState(false),
    [more, expand] = useState(false),
    [customer, scope] = useState<Row>();
  useEffect(() => {
    const escape = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        toggle(false);
        expand(false);
      }
    };
    window.addEventListener("keydown", escape);
    return () => window.removeEventListener("keydown", escape);
  }, []);
  function refresh() {
    bump((v) => v + 1);
    fail("");
  }
  function go(v: string, preset = "") {
    setView(v);
    open(undefined);
    search("");
    filter(preset);
    jump(0);
    sort(false);
    set(undefined);
    scope(undefined);
    toggle(false);
    expand(false);
    refresh();
    window.scrollTo(0, 0);
  }
  function enter(u: Row | null) {
    setUser(u);
    edit(undefined);
    go(u && u.role !== "CUSTOMER" ? "overview" : "orders");
  }
  useEffect(() => {
    if (sessionStorage.getItem("session"))
      api("me")
        .then(enter)
        .catch(() => enter(null));
    else enter(null);
    const expire = () => enter(null);
    window.addEventListener("expired", expire);
    return () => window.removeEventListener("expired", expire);
  }, []);
  useEffect(() => {
    if (!user || view === "overview" || id) return;
    let active = true;
    set(undefined);
    const t = setTimeout(
      () =>
        api(
          "list/" +
            view +
            "?" +
            new URLSearchParams({
              q,
              status,
              page: String(page),
              ascending: String(asc),
              ...(customer ? { customer: String(customer.id) } : {}),
            }),
        )
          .then((d) => {
            if (active) {
              set(d);
              fail("");
            }
          })
          .catch((e) => {
            if (active) fail(e.message);
          }),
      180,
    );
    return () => {
      clearTimeout(t);
      active = false;
    };
  }, [version, view, id, q, status, page, asc, user, customer]);
  if (user === undefined) return <p>Opening workspace…</p>;
  if (!user) return <Login enter={enter} />;
  const admin = user.role === "ADMIN",
    staff = user.role !== "CUSTOMER";
  function detail(n: number) {
    open(n);
    window.scrollTo(0, 0);
  }
  function modify(v: string, r: Row = {}) {
    editor(v, user!, r, (newId) => {
      if (newId) detail(newId);
      refresh();
    })
      .then(edit)
      .catch((e) => fail(e.message));
  }
  const add: Row = {
    overview: "New order",
    orders: "New order",
    addresses: "Save address",
    stock: "Adjust stock",
    ...(admin ? { products: "Add product", warehouses: "Add warehouse" } : {}),
  };
  const clickable = [
    "orders",
    "fulfillment",
    "returns",
    "shipments",
    "payments",
    "exceptions",
  ].includes(view);
  const main = staff
    ? ["overview", "orders", "stock", "fulfillment", "shipments", "returns"]
    : ["orders", "products", "addresses"];
  const other = Object.keys(links).filter(
    (v) => !main.includes(v) && v !== "addresses" && (admin || v !== "audit"),
  );
  function tab(v: string) {
    const Icon = links[v];
    return (
      <button
        key={v}
        aria-current={view === v ? "page" : undefined}
        onClick={() => go(v)}
      >
        <Icon size={16} />
        {title(v)}
      </button>
    );
  }
  return (
    <div className="app">
      <header>
        <button
          aria-label="Menu"
          className="hamburger icon"
          onClick={() => toggle(!mobile)}
          aria-expanded={mobile}
        >
          <Menu size={22} />
        </button>
        <Brand />
        <nav className={mobile ? "shown" : ""}>
          {main.map(tab)}
          {staff && (
            <div className="more">
              <button
                aria-expanded={more}
                className={other.includes(view) ? "selected" : ""}
                onClick={() => expand(!more)}
              >
                More <ChevronDown size={14} />
              </button>
              {(more || mobile) && (
                <div className="dropdown">{other.map(tab)}</div>
              )}
            </div>
          )}
          <div className="profile">
            <div
              className="avatar"
              title={user.name + " · " + pretty(user.role)}
            >
              {user.name.slice(0, 2).toUpperCase()}
            </div>
            <span>{user.name}</span>
            <button
              aria-label="Log out"
              title="Log out"
              className="icon"
              onClick={async () => {
                try {
                  await api("logout", {});
                } finally {
                  authenticate("");
                  enter(null);
                }
              }}
            >
              <LogOut size={17} />
            </button>
          </div>
        </nav>
        <button
          className="icon reload"
          aria-label="Refresh"
          title="Refresh"
          onClick={() => {
            refresh();
            expand(false);
          }}
        >
          <RefreshCw size={17} />
        </button>
      </header>
      {(mobile || more) && (
        <button
          className="cover"
          aria-label="Close menu"
          onClick={() => {
            toggle(false);
            expand(false);
          }}
        />
      )}
      <main className="work">
        <article>
          <div className="row heading">
            {id ? (
              <div className="inline">
                <button aria-label="Back" onClick={() => open(undefined)}>
                  <ArrowLeft size={17} />
                </button>
                <h1>Order #{id}</h1>
              </div>
            ) : (
              <div>
                <div className="eyebrow">
                  <span className="stamp" />{" "}
                  {view === "overview"
                    ? new Date().toLocaleDateString("en-GB", {
                        weekday: "long",
                        day: "numeric",
                        month: "short",
                        year: "numeric",
                      })
                    : "Meridian / " + (staff ? "Operations" : "My account")}
                </div>
                <h1>{view === "overview" ? "Dispatch board" : title(view)}</h1>
              </div>
            )}
            {!id && add[view] && (
              <button
                className="primary"
                onClick={() => modify(view === "overview" ? "orders" : view)}
              >
                <Plus size={17} />
                {add[view]}
              </button>
            )}
          </div>
          {error && <p role="alert">{error}</p>}
          {id ? (
            <Detail
              key={id}
              id={id}
              user={user}
              version={version}
              refresh={refresh}
              edit={edit}
            />
          ) : view === "overview" ? (
            <Overview version={version} go={go} open={detail} />
          ) : (
            <section className="panel">
              <div className="pad row">
                <div className="inline">
                  <label className="search">
                    <Search size={16} />
                    <input
                      aria-label="Search"
                      placeholder={"Search " + title(view).toLowerCase()}
                      value={q}
                      onChange={(e) => {
                        search(e.target.value);
                        jump(0);
                      }}
                    />
                  </label>
                  {filters[view] && (
                    <select
                      aria-label="Status"
                      value={status}
                      onChange={(e) => {
                        filter(e.target.value);
                        jump(0);
                      }}
                    >
                      <option value="">
                        All {view === "accounts" ? "roles" : "statuses"}
                      </option>
                      {filters[view].split(" ").map((s: string) => (
                        <option key={s} value={s}>
                          {pretty(s)}
                        </option>
                      ))}
                    </select>
                  )}
                  {customer && (
                    <button onClick={() => go("orders")}>
                      {customer.name} ×
                    </button>
                  )}
                </div>
                <button
                  onClick={() => {
                    sort(!asc);
                    jump(0);
                  }}
                >
                  <ArrowDownUp size={15} />
                  {asc ? "Ascending" : "Descending"}
                </button>
              </div>
              {data ? (
                <>
                  <Table
                    view={view}
                    rows={data.rows}
                    open={clickable ? (r) => detail(r.oid || r.id) : undefined}
                    actions={
                      view === "accounts"
                        ? (r) => (
                            <>
                              <button
                                onClick={() => {
                                  go("orders");
                                  scope(r);
                                }}
                              >
                                Orders
                              </button>
                              {admin && r.id !== user.id && (
                                <button onClick={() => modify(view, r)}>
                                  Access
                                </button>
                              )}
                            </>
                          )
                        : view === "stock" ||
                            view === "addresses" ||
                            (view === "products" && admin)
                          ? (r) => (
                              <button
                                onClick={() =>
                                  modify(
                                    view,
                                    view === "stock"
                                      ? { sku: r.sku, warehouse: r.warehouse }
                                      : r,
                                  )
                                }
                              >
                                {view === "addresses"
                                  ? "Remove"
                                  : view === "stock"
                                    ? "Adjust"
                                    : "Edit"}
                              </button>
                            )
                          : undefined
                    }
                  />
                  <footer className="row">
                    <small>
                      Page {page + 1} · {data.rows.length} rows
                    </small>
                    <div className="inline">
                      <button disabled={!page} onClick={() => jump(page - 1)}>
                        Previous
                      </button>
                      <button
                        disabled={!data.more}
                        onClick={() => jump(page + 1)}
                      >
                        Next
                      </button>
                    </div>
                  </footer>
                </>
              ) : (
                !error && <p className="empty">Loading…</p>
              )}
            </section>
          )}
          <div className="endnote">
            Meridian &nbsp; / &nbsp; Order management{" "}
            <span>Simulated payments</span>
          </div>
        </article>
      </main>
      {form && <Form spec={form} close={() => edit(undefined)} />}
    </div>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
