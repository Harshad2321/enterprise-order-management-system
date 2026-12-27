create table accounts(
 id bigserial primary key, email varchar(160) unique not null, name varchar(80) not null,
 password text not null, role text not null check(role in ('ADMIN','OPS','CUSTOMER')),
 active boolean not null default true);
create table sessions(
 digest text primary key, account bigint not null references accounts, expires timestamptz not null);
create index session_expiry on sessions(expires);
create table addresses(id bigserial primary key, customer bigint not null references accounts,
 address varchar(250) not null, unique(customer,address));
create table products(
 sku varchar(32) primary key, name varchar(100) not null, category varchar(50) not null,
 price bigint not null check(price between 1 and 100000000), active boolean not null default true);
create table prices(id bigserial primary key, sku text not null references products,
 price bigint not null, at timestamptz not null default now());
create table warehouses(code varchar(32) primary key, name varchar(100) unique not null);
create table stock(
 sku text references products, warehouse text references warehouses,
 units int not null default 0, reserved int not null default 0,
 available int generated always as (units-reserved) stored,
 primary key(sku,warehouse), check(units>=reserved and reserved>=0));
create table orders(
 id bigserial primary key, customer bigint not null references accounts,
 address varchar(250) not null, channel text not null check(channel in ('WEB','STORE','PHONE')),
 status text not null check(status in ('RESERVED','PENDING','PAID','PARTIAL','SHIPPED','DELIVERED','CANCELLED','EXPIRED','DECLINED','REFUNDING','REFUNDED')),
 currency char(3) not null default 'INR' check(currency='INR'),
 subtotal bigint not null, discount bigint not null, tax bigint not null,
 total bigint generated always as (subtotal-discount+tax) stored,
 captured bigint not null default 0, refunded bigint not null default 0,
 check(subtotal>discount and discount>=0 and tax>=0),
 check(refunded between 0 and captured and captured<=total),
 created timestamptz not null default now(), expires timestamptz not null default now()+interval '15 minutes',
 delivered timestamptz);
alter sequence orders_id_seq restart with 10401;
create index orders_owner on orders(customer,id desc);
create index orders_stage on orders(status,id desc);
create index due on orders(expires) where status='RESERVED';
create table allocations(
 id bigserial primary key, oid bigint not null references orders, sku text not null,
 warehouse text not null, foreign key(sku,warehouse) references stock,
 title text not null, price bigint not null check(price>0), net bigint not null check(net>0),
 qty int not null check(qty>0), shipped int not null default 0, claimed int not null default 0,
 check(shipped between 0 and qty and claimed between 0 and shipped), unique(oid,sku,warehouse));
create table movements(
 id bigserial primary key, oid bigint references orders, sku text not null, warehouse text not null,
 foreign key(sku,warehouse) references stock, units int not null, reserved int not null,
 reason varchar(160) not null, actor bigint references accounts, at timestamptz not null default now());
create index ledger on movements(sku,warehouse,id desc);
create table shipments(
 id bigserial primary key, allocation bigint not null references allocations, tracking text unique not null,
 qty int not null check(qty>0), status text not null default 'TRANSIT' check(status in ('TRANSIT','EXCEPTION','DELIVERED')),
 created timestamptz not null default now());
create index packages on shipments(allocation);
create table returns(
 id bigserial primary key, allocation bigint not null references allocations, reason varchar(160) not null,
 qty int not null check(qty>0), status text not null default 'REQUESTED' check(status in ('REQUESTED','REJECTED','APPROVED','RECEIVED','REFUNDED')),
 disposition text check(disposition in ('RESTOCK','SCRAP')), created timestamptz not null default now());
create index claims on returns(allocation);
create table outbox(
 id bigserial primary key, oid bigint not null references orders, rid bigint unique references returns,
 kind text not null check(kind in ('CHARGE','REFUND')), amount bigint not null check(amount>0),
 scenario text not null check(scenario in ('SUCCESS','DECLINE','TIMEOUT','PENDING','FAIL')),
 status text not null default 'READY' check(status in ('READY','WAITING','DONE','DEAD')),
 attempts int not null default 0, due timestamptz not null default now(),
 correlation text not null, created timestamptz not null default now(), error text);
create unique index per_order on outbox(oid,kind) where rid is null;
create index jobs on outbox(due,id) where status='READY';
create index stream on outbox(oid,id);
-- Simulated external provider owns this table. No FK to application transactions.
create table provider(reference bigint primary key, amount bigint not null, outcome text not null,
 at timestamptz not null default now());
create table inbox(event bigint primary key references outbox, outcome text not null, at timestamptz not null default now());
create table audit(
 id bigserial primary key, actor bigint references accounts, oid bigint references orders, action text not null,
 correlation text not null, at timestamptz not null default clock_timestamp());
create index timeline on audit(oid,id);
create table commands(actor bigint references accounts, token varchar(100), fingerprint text not null,
 result bigint, primary key(actor,token));
