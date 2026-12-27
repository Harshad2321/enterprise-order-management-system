create table auth_window(
 source char(64) primary key, bucket timestamptz not null, calls int not null check(calls>0));
create index order_date on orders(created);
create index saved_addresses on addresses(customer,id desc);
create index exception_jobs on outbox(status,id) where status in ('WAITING','DEAD');
create index active_sessions on sessions(account);
do $$
begin
 if current_user <> 'oms' then
   revoke update,delete on audit,movements from oms;
   -- The fictional demo dates its ledger entries during initialization.
   grant update(at) on audit,movements to oms;
 end if;
end $$;
