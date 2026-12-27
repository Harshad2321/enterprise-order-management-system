#!/bin/sh
set -eu
# Run only inside the disposable lab database container.
psql -U postgres -d oms -v ON_ERROR_STOP=1 -c 'create table if not exists bench_slot(id int primary key, free int check(free>=0), version int);'
cat >/tmp/conditional.sql <<'SQL'
update bench_slot set free=free-1 where id=1 and free>0;
SQL
cat >/tmp/locked.sql <<'SQL'
begin;
select free from bench_slot where id=1 for update;
update bench_slot set free=free-1 where id=1 and free>0;
commit;
SQL
cat >/tmp/optimistic.sql <<'SQL'
select version from bench_slot where id=1 \gset
update bench_slot set free=free-1,version=version+1 where id=1 and version=:version and free>0;
SQL
for plan in conditional locked optimistic; do
 psql -U postgres -d oms -c 'truncate bench_slot; insert into bench_slot values(1,2400,0);'
 pgbench -U postgres -n -f /tmp/$plan.sql -c 12 -j 4 -t 200 oms
 psql -U postgres -d oms -c "select '$plan',2400-free as successes from bench_slot;"
done
psql -U postgres -d oms -c 'explain (analyze,buffers) select * from orders where customer=3 order by id desc limit 21;'
