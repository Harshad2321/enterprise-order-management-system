package oms;

import static oms.Db.*;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class Views {

  final Db db;

  Views(Db db) {
    this.db = db;
  }

  @GetMapping("/orders/{id}")
  @Transactional(isolation = Isolation.REPEATABLE_READ, readOnly = true)
  public Object detail(@AuthenticationPrincipal User u, @PathVariable long id) {
    var o = db.one(
      "select o.*,a.name from orders o join accounts a on a.id=o.customer where o.id=?",
      id
    );
    u.owner(num(o, "customer"));
    o.put(
      "lines",
      db.rows("select * from allocations where oid=? order by id", id)
    );
    o.put(
      "history",
      db.rows(
        "select action,at,actor from audit where oid=? order by id desc limit 200",
        id
      )
    );
    o.put(
      "shipments",
      db.rows(
        "select s.*,a.sku,a.warehouse from shipments s join allocations a on a.id=s.allocation where oid=? order by (s.status='DELIVERED'),s.id desc limit 200",
        id
      )
    );
    o.put(
      "returns",
      db.rows(
        "select r.*,a.sku,r.qty*a.net amount from returns r join allocations a on a.id=r.allocation where oid=? order by (r.status in ('REJECTED','REFUNDED')),r.id desc limit 200",
        id
      )
    );
    o.put(
      "payments",
      db.rows(
        "select j.id,j.kind,j.status,j.amount,j.created,i.outcome,j.attempts from outbox j left join inbox i on i.event=j.id where oid=? order by (j.status='DONE'),j.id limit 200",
        id
      )
    );
    return o;
  }

  @GetMapping("/overview")
  Object overview(@AuthenticationPrincipal User u) {
    allow(u.staff());
    return Map.of(
      "totals",
      db.one(
        """
        select count(*) orders,count(*) filter(where status in ('PARTIAL','PAID')) ready,
        coalesce(sum(captured-refunded),0) revenue,
        (select count(*) from stock where available<10) low,
        (select count(*) from outbox where status in ('WAITING','DEAD')) stalled,
        (select count(*) from shipments where status='EXCEPTION') exceptions,
        (select count(*) from returns where status in ('REQUESTED','APPROVED')) pending
        from orders
        """
      ),
      "trend",
      db.rows(
        """
        select to_char(d,'DD Mon') as day,count(o.id) volume,coalesce(sum(total),0) value
        from generate_series(current_date-13,current_date,interval '1 day') d
        left join orders o on o.created>=d and o.created<d+interval '1 day' group by d order by d
        """
      ),
      "sites",
      db.rows(
        """
        select w.code,w.name,coalesce(sum(units),0) units,coalesce(sum(reserved),0) reserved from warehouses w
        left join stock s on w.code=s.warehouse group by w.code order by units desc limit 10
        """
      )
    );
  }

  enum View {
    orders,
    stock,
    products,
    warehouses,
    accounts,
    movements,
    prices,
    returns,
    shipments,
    payments,
    audit,
    addresses,
    reconciliation,
    exceptions,
    fulfillment,
  }

  @GetMapping("/list/{view}")
  Object list(
    @AuthenticationPrincipal User u,
    @PathVariable View view,
    @RequestParam(defaultValue = "") String q,
    @RequestParam(defaultValue = "") String status,
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size,
    @RequestParam(defaultValue = "false") boolean ascending,
    @RequestParam(required = false) Long customer
  ) {
    if (
      page < 0 ||
      page > 100000 ||
      size < 1 ||
      size > 100 ||
      q.length() > 100 ||
      status.length() > 50
    ) throw new ResponseStatusException(
      HttpStatus.BAD_REQUEST,
      "Invalid search limits"
    );
    if (!u.staff()) allow(
      Set.of(View.orders, View.products, View.addresses).contains(view)
    );
    if (view == View.audit) allow(u.admin());
    List<Object> args = new ArrayList<>();
    String source = switch (view) {
      case
        orders,
        fulfillment -> "select o.id,o.customer,a.name,o.status,o.channel,o.total,o.created from orders o join accounts a on a.id=o.customer";
      case accounts -> "select id,name,email,role,active,role status from accounts";
      case addresses -> "select id,address,customer,'' status from addresses";
      case stock -> "select *,case when available<10 then 'LOW' else 'HEALTHY' end status from stock";
      case movements -> "select *,warehouse status from movements";
      case prices -> "select *,sku status from prices";
      case products -> "select p.*,coalesce(sum(s.available),0) available,category status from products p left join stock s using(sku) group by p.sku";
      case warehouses -> "select w.code,w.name,count(s.sku) skus,coalesce(sum(units),0) units,coalesce(sum(reserved),0) reserved,'' status from warehouses w left join stock s on warehouse=code group by w.code";
      case returns -> "select r.*,a.oid,a.sku,a.warehouse,r.qty*a.net amount from returns r join allocations a on a.id=r.allocation";
      case shipments -> "select s.*,a.oid,a.sku,a.warehouse from shipments s join allocations a on a.id=s.allocation";
      case payments -> "select j.*,p.outcome provider,i.outcome applied from outbox j left join provider p on reference=j.id left join inbox i on event=j.id";
      case audit -> "select *,'' status from audit";
      case exceptions -> """
      select id,oid,kind,status,error,created from outbox where status in ('WAITING','DEAD')
      union all select s.id,oid,'SHIPMENT',status,null,s.created from shipments s join allocations on allocations.id=allocation where status='EXCEPTION'
      """;
      case reconciliation -> """
      select s.*,coalesce(m.physical,0) ledger,coalesce(a.held,0) allocated,
      case when s.units=coalesce(m.physical,0) and s.reserved=coalesce(m.holds,0)
      and s.reserved=coalesce(a.held,0) then 'MATCH' else 'DRIFT' end status
      from stock s left join (select sku,warehouse,sum(units) physical,sum(reserved) holds from movements group by sku,warehouse) m using(sku,warehouse)
      left join (select sku,warehouse,sum(qty-shipped) held from allocations join orders on orders.id=oid
      where status in ('RESERVED','PENDING','PAID','PARTIAL') group by sku,warehouse) a using(sku,warehouse)
      """;
    };
    StringBuilder sql = new StringBuilder(
      "select * from (" + source + ") t where true"
    );
    if (view == View.addresses || (view == View.orders && !u.staff())) {
      sql.append(" and customer=?");
      args.add(u.id());
    } else if (view == View.orders && customer != null) {
      sql.append(" and customer=?");
      args.add(customer);
    }
    if (view == View.products && !u.staff()) sql.append(" and active");
    if (view == View.fulfillment) sql.append(
      " and status in ('PAID','PARTIAL')"
    );
    if (view == View.returns && status.equals("OPEN")) sql.append(
      " and status in ('REQUESTED','APPROVED')"
    );
    else if (!status.isEmpty()) {
      sql.append(" and status=?");
      args.add(status);
    }
    if (!q.isBlank()) {
      String search = switch (view) {
        case orders, fulfillment -> "concat_ws(' ',id,name,channel)";
        case products -> "concat_ws(' ',sku,name,category)";
        default -> "t::text";
      };
      sql.append(" and " + search + " ilike ?");
      args.add("%" + q.trim() + "%");
    }
    String sort = switch (view) {
      case products -> "sku";
      case stock, reconciliation -> "sku,warehouse";
      case warehouses -> "code";
      case exceptions -> "created,kind,id";
      default -> "id";
    };
    sql.append(
      " order by " +
        sort.replace(",", ascending ? " asc," : " desc,") +
        (ascending ? " asc" : " desc") +
        " limit ? offset ?"
    );
    args.add(size + 1);
    args.add(page * size);
    var rows = db.rows(sql.toString(), args.toArray());
    return Map.of(
      "rows",
      rows.subList(0, Math.min(size, rows.size())),
      "more",
      rows.size() > size
    );
  }
}
