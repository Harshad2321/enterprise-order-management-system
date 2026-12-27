-- In the isolated test database the owner runs the tests directly.
do $$
begin
 if current_user <> 'oms' then
   revoke all on table flyway_schema_history from oms;
   revoke update,delete on table prices,inbox,provider from oms;
   revoke delete on table orders,allocations,outbox,returns,shipments,accounts,stock,commands from oms;
 end if;
end $$;
